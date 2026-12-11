package com.trading.upload;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import javax.sql.DataSource;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.batch.infrastructure.item.support.ClassifierCompositeItemWriter;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import com.trading.coin.batch.classifier.CoinRecordOutboundClassifier;
import com.trading.coin.batch.config.CoinBatchConfiguration;
import com.trading.coin.batch.model.outbound.BaseOutbound;
import com.trading.coin.batch.model.outbound.MutualFundTxnOutbound;
import com.trading.model.MutualFund;
import com.trading.model.MutualFundBrokerAccount;
import com.trading.repository.MutualFundBrokerAccountRepository;
import com.trading.repository.MutualFundRepository;
import com.trading.support.PostgresTestDatabase;

/** Verifies the production transaction boundary against PostgreSQL using a JDBC test writer. */
class PostgresCoinAtomicityIntegrationTest {
    @TempDir Path directory;

    @ParameterizedTest
    @ValueSource(strings = {"success", "unpersisted-fund", "write-failure"})
    void wholeFileCommitsOrRollsBackAcrossWriterBatches(String scenario) throws Exception {
        DriverManagerDataSource source = PostgresTestDatabase.dataSource("coin_upload_test");
        JdbcTemplate jdbc = new JdbcTemplate(source);
        jdbc.execute("DROP SCHEMA public CASCADE");
        jdbc.execute("CREATE SCHEMA public");
        new ResourceDatabasePopulator(new ClassPathResource("db/migration/V2__spring_batch_schema.sql")).execute(source);
        jdbc.execute("CREATE TABLE atomic_probe (id INTEGER PRIMARY KEY, fund_id BIGINT NOT NULL)");
        jdbc.update("INSERT INTO atomic_probe VALUES (0, 99)");
        Probe probe = new Probe(source, scenario);
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            ConfigurableListableBeanFactory beans = context.getBeanFactory();
            beans.registerSingleton("dataSource", source);
            beans.registerSingleton("probe", probe);
            MutualFundBrokerAccountRepository brokers = mock(MutualFundBrokerAccountRepository.class);
            MutualFundBrokerAccount account = new MutualFundBrokerAccount();
            account.setId(10L);
            account.setAccountId("SYNTHETIC");
            when(brokers.findbyOwnerUserId(42L)).thenReturn(List.of(account));
            beans.registerSingleton("brokers", brokers);
            MutualFundRepository funds = mock(MutualFundRepository.class);
            MutualFund fund = new MutualFund();
            fund.setMutualFundId(99L);
            fund.setBrokerAccountId(10L);
            fund.setIsin("TESTISIN");
            fund.setFolioNumber("0001");
            fund.setPlan("Direct");
            MutualFund unpersisted = new MutualFund();
            unpersisted.setBrokerAccountId(10L);
            unpersisted.setIsin("MISSING");
            unpersisted.setFolioNumber("0001");
            when(funds.findByBrokerAccountIdAndIsin(eq(10L), anyString())).thenAnswer(call ->
                    "MISSING".equals(call.getArgument(1)) ? List.of(unpersisted) : List.of(fund));
            beans.registerSingleton("funds", funds);
            beans.registerSingleton("transactions", mock(com.trading.repository.MutualFundTxnRepository.class));
            beans.registerSingleton("coinImportSession", mock(com.trading.coin.batch.CoinImportSession.class));
            context.register(CoinBatchConfiguration.class, JdbcWriters.class);
            context.refresh();
            String header = "client_id,isin,scheme_name,plan,transaction_mode,settlement_id,trade_date,ordered_at,"
                    + "folio_number,amount,units,nav,status,exchange_order_id,remarks,tag\n";
            String csv = header + IntStream.rangeClosed(1, 251).mapToObj(i -> "SYNTHETIC,"
                    + (scenario.equals("unpersisted-fund") && i == 151 ? "MISSING" : "TESTISIN")
                    + ",Example,Direct,BUY,001,30/11/2026,10:00 AM,0001,10,1,10,COMPLETE," + i + ",example,tag\n")
                    .collect(Collectors.joining());
            Path input = Files.writeString(directory.resolve("input.csv"), csv);
            JobExecution execution = context.getBean(JobOperator.class).start(
                    context.getBean(CoinBatchConfiguration.JOB_NAME, Job.class), new JobParametersBuilder()
                            .addString("inputFile", input.toString()).addLong("LOGGED_IN_USER", 42L).toJobParameters());
            boolean success = scenario.equals("success");
            assertThat(execution.getStatus()).isEqualTo(success ? BatchStatus.COMPLETED : BatchStatus.FAILED);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM atomic_probe", Integer.class)).isEqualTo(success ? 252 : 1);
            assertThat(jdbc.queryForObject("SELECT fund_id FROM atomic_probe WHERE id=0", Long.class)).isEqualTo(99L);
            assertThat(jdbc.queryForObject("SELECT status FROM batch_job_execution", String.class))
                    .isEqualTo(success ? "COMPLETED" : "FAILED");
            assertThat(probe.inserted).isEqualTo(success ? 251 : scenario.equals("unpersisted-fund") ? 100 : 151);
            assertThat(execution.getStepExecutions()).singleElement().satisfies(step -> {
                assertThat(step.getCommitCount()).isEqualTo(success ? 1 : 0);
                assertThat(step.getRollbackCount()).isEqualTo(success ? 0 : 1);
            });
        }
    }

    private static class Probe {
        final DataSource source;
        final String scenario;
        int inserted;
        Probe(DataSource source, String scenario) { this.source = source; this.scenario = scenario; }
    }

    @Configuration(proxyBeanMethods = false)
    static class JdbcWriters {
        @Bean
        ClassifierCompositeItemWriter<BaseOutbound> coinOutboundWriter(Probe probe) {
            ClassifierCompositeItemWriter<BaseOutbound> composite = new ClassifierCompositeItemWriter<BaseOutbound>();
            composite.setClassifier(new CoinRecordOutboundClassifier(chunk -> {
                throw new AssertionError("No fund creation expected");
            }, chunk -> {
                JdbcTemplate jdbc = new JdbcTemplate(probe.source);
                for (MutualFundTxnOutbound txn : chunk) {
                    jdbc.update("INSERT INTO atomic_probe VALUES (?, ?)",
                            Integer.parseInt(txn.getExchangeOrderId()), txn.getMutualFundId());
                    probe.inserted++;
                    if (probe.scenario.equals("write-failure") && probe.inserted == 151) {
                        throw new IOException("Synthetic write failure");
                    }
                }
                try (Connection connection = probe.source.getConnection(); Statement statement = connection.createStatement();
                        ResultSet rows = statement.executeQuery("SELECT COUNT(*) FROM atomic_probe")) {
                    rows.next();
                    assertThat(rows.getInt(1)).isEqualTo(1);
                }
            }));
            return composite;
        }
    }
}
