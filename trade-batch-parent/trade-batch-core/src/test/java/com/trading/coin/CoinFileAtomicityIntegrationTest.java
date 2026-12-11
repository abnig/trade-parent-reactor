package com.trading.coin;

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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.batch.core.scope.context.StepSynchronizationManager;
import org.springframework.batch.infrastructure.item.support.ClassifierCompositeItemWriter;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.trading.coin.batch.classifier.CoinRecordOutboundClassifier;
import com.trading.coin.batch.config.CoinBatchConfiguration;
import com.trading.coin.batch.model.outbound.BaseOutbound;
import com.trading.coin.batch.model.outbound.MutualFundTxnOutbound;
import com.trading.model.MutualFund;
import com.trading.model.MutualFundBrokerAccount;
import com.trading.repository.MutualFundBrokerAccountRepository;
import com.trading.repository.MutualFundRepository;

/** Real reader, processor, classifier and step; only persistence is a JDBC probe writer. */
class CoinFileAtomicityIntegrationTest {
    private static final String HEADER = "client_id,isin,scheme_name,plan,transaction_mode,settlement_id,trade_date,ordered_at,"
            + "folio_number,amount,units,nav,status,exchange_order_id,remarks,tag\n";
    @TempDir Path directory;

    @Test
    void commitsAll251RowsOnceAndKeepsEarlierBatchesInvisibleUntilCompletion() throws Exception {
        run("success", BatchStatus.COMPLETED, 252, List.of(100, 100, 51));
    }

    @Test
    void unpersistedFundOnRow151RollsBackTheFirstWrittenBatch() throws Exception {
        run("unpersisted", BatchStatus.FAILED, 1, List.of(100));
    }

    @Test
    void malformedRow151RollsBackTheFirstWrittenBatch() throws Exception {
        run("malformed", BatchStatus.FAILED, 1, List.of(100));
    }

    @Test
    void checkedWriterFailureAfter151InsertsRollsBackAllOfThem() throws Exception {
        run("writer", BatchStatus.FAILED, 1, List.of(100, 100));
    }

    @Test
    void stoppingAfterFirstWriteRollsBackTheFile() throws Exception {
        run("stop", BatchStatus.STOPPED, 1, List.of(100));
    }

    private void run(String scenario, BatchStatus expectedStatus, int expectedRows, List<Integer> batches) throws Exception {
        EmbeddedDatabase source = new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2)
                .setName("coin-atomic-" + UUID.randomUUID() + ";MODE=PostgreSQL")
                .addScript("classpath:db/migration/V2__spring_batch_schema.sql").build();
        JdbcTemplate jdbc = new JdbcTemplate(source);
        jdbc.execute("CREATE TABLE atomic_probe (id VARCHAR(20) PRIMARY KEY, fund_id BIGINT NOT NULL)");
        jdbc.update("INSERT INTO atomic_probe VALUES ('existing', 99)");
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
            beans.registerSingleton("brokers", brokers);
            beans.registerSingleton("funds", funds);
            beans.registerSingleton("transactions", mock(com.trading.repository.MutualFundTxnRepository.class));
            beans.registerSingleton("coinImportSession", mock(com.trading.coin.batch.CoinImportSession.class));
            context.register(CoinBatchConfiguration.class, JdbcWriters.class);
            context.refresh();
            String csv = HEADER + IntStream.rangeClosed(1, 251).mapToObj(i -> row(i, scenario)).collect(Collectors.joining());
            Path input = Files.writeString(directory.resolve(scenario + ".csv"), csv);
            JobExecution execution = context.getBean(JobOperator.class).start(
                    context.getBean(CoinBatchConfiguration.JOB_NAME, Job.class), new JobParametersBuilder()
                            .addString("inputFile", input.toString()).addLong("LOGGED_IN_USER", 42L).toJobParameters());
            assertThat(execution.getStatus()).isEqualTo(expectedStatus);
            assertThat(probe.batches).containsExactlyElementsOf(batches);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM atomic_probe", Integer.class)).isEqualTo(expectedRows);
            assertThat(jdbc.queryForObject("SELECT fund_id FROM atomic_probe WHERE id='existing'", Long.class)).isEqualTo(99L);
            assertThat(jdbc.queryForObject("SELECT status FROM batch_job_execution", String.class))
                    .isEqualTo(expectedStatus.name());
            assertThat(execution.getStepExecutions()).singleElement().satisfies(step -> {
                assertThat(step.getCommitCount()).isEqualTo(expectedStatus == BatchStatus.COMPLETED ? 1 : 0);
                assertThat(step.getRollbackCount()).isEqualTo(expectedStatus == BatchStatus.COMPLETED ? 0 : 1);
                if (expectedStatus == BatchStatus.COMPLETED) {
                    assertThat(step.getReadCount()).isEqualTo(251);
                    assertThat(step.getWriteCount()).isEqualTo(251);
                }
            });
            if (scenario.equals("writer")) assertThat(probe.inserted).isEqualTo(151);
            if (scenario.equals("unpersisted")) assertThat(execution.getAllFailureExceptions())
                    .anySatisfy(failure -> assertThat(failure).hasMessage("UNPERSISTED_FUND"));
        } finally {
            source.shutdown();
        }
    }

    private static String row(int i, String scenario) {
        String isin = i == 151 && scenario.equals("unpersisted") ? "MISSING" : "TESTISIN";
        String date = i == 151 && scenario.equals("malformed") ? "bad-date" : "30/11/2026";
        return "SYNTHETIC," + isin + ",Example,Direct,BUY,001," + date
                + ",10:00 AM,0001,10,1,10,COMPLETE," + i + ",example,tag\n";
    }

    private static class Probe {
        final DataSource source;
        final String scenario;
        final List<Integer> batches = new ArrayList<>();
        int inserted;
        Probe(DataSource source, String scenario) { this.source = source; this.scenario = scenario; }
    }

    @Configuration(proxyBeanMethods = false)
    static class JdbcWriters {
        @Bean
        ClassifierCompositeItemWriter<BaseOutbound> coinOutboundWriter(Probe probe) {
            ClassifierCompositeItemWriter<BaseOutbound> composite = new ClassifierCompositeItemWriter<BaseOutbound>();
            composite.setClassifier(new CoinRecordOutboundClassifier(chunk -> {
                throw new AssertionError("No fund output is expected");
            }, chunk -> {
                assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
                probe.batches.add(chunk.size());
                JdbcTemplate jdbc = new JdbcTemplate(probe.source);
                for (MutualFundTxnOutbound txn : chunk) {
                    jdbc.update("INSERT INTO atomic_probe VALUES (?, ?)", txn.getExchangeOrderId(), txn.getMutualFundId());
                    probe.inserted++;
                    if (probe.scenario.equals("writer") && probe.inserted == 151) throw new IOException("Synthetic write failure");
                }
                // A separate connection cannot see any of this file's uncommitted writes.
                try (Connection connection = probe.source.getConnection(); Statement statement = connection.createStatement();
                        ResultSet rows = statement.executeQuery("SELECT COUNT(*) FROM atomic_probe")) {
                    rows.next();
                    assertThat(rows.getInt(1)).isEqualTo(1);
                }
                if (probe.scenario.equals("stop")) StepSynchronizationManager.getContext().getStepExecution().setTerminateOnly();
            }));
            return composite;
        }
    }
}
