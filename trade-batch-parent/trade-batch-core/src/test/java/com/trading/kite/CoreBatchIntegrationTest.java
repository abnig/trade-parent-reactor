package com.trading.kite;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.configuration.annotation.EnableBatchProcessing;
import org.springframework.batch.core.configuration.annotation.EnableJdbcJobRepository;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.jdbc.support.JdbcTransactionManager;

import com.trading.kite.batch.config.BatchConfiguration;
import com.trading.kite.batch.config.LedgerBalancesBatchConfiguration;
import com.trading.kite.service.BatchJobService;
import com.trading.kite.service.LedgerBalancesBatchJobService;
import com.trading.model.LedgerRecord;
import com.trading.model.TradeRecord;
import com.trading.repository.impl.LedgerRecordRepository;
import com.trading.repository.impl.TradeRecordRepository;

class CoreBatchIntegrationTest {
    @TempDir Path directory;

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void hostCanImportBothPipelinesAndLaunchFilesWithoutBootOrCliProperties() throws Exception {
        try (AnnotationConfigApplicationContext context = context()) {
            TradeRecordRepository trades = context.getBean(TradeRecordRepository.class);
            LedgerRecordRepository ledgers = context.getBean(LedgerRecordRepository.class);
            JobRepository repository = context.getBean(JobRepository.class);
            assertThat(repository.getJobNames()).isEmpty();
            verifyNoInteractions(trades, ledgers);
            assertThatThrownBy(() -> Class.forName("com.trading.kite.TradeBatchApplication"))
                    .isInstanceOf(ClassNotFoundException.class);

            Path trade = Files.writeString(directory.resolve("trade.csv"),
                    "TEST,INE000000001,2026-11-01,NSE,EQ,EQ,buy,false,2,100.50,123,ORDER1,2026-11-01T10:00:00\n");
            Path ledger = Files.writeString(directory.resolve("ledger.csv"),
                    "Deposit,2026-11-01,TEST,Receipt,0,200,200\n");
            JobExecution tradeExecution = context.getBean(BatchJobService.class).runFile(trade, false);
            JobExecution ledgerExecution = context.getBean(LedgerBalancesBatchJobService.class).runFile(ledger, false);
            assertThat(await(repository, tradeExecution).getStatus()).isEqualTo(BatchStatus.COMPLETED);
            assertThat(await(repository, ledgerExecution).getStatus()).isEqualTo(BatchStatus.COMPLETED);
            assertThat(tradeExecution.getId()).isNotEqualTo(ledgerExecution.getId());
            assertThat(repository.getJobNames()).containsExactlyInAnyOrder("csvProcessingJob", "ledgerCsvProcessingJob");

            ArgumentCaptor<Iterable<TradeRecord>> tradeRows = ArgumentCaptor.forClass((Class) Iterable.class);
            verify(trades).saveAll(tradeRows.capture());
            assertThat(tradeRows.getValue()).singleElement().satisfies(row -> {
                assertThat(row.getSymbol()).isEqualTo("TEST");
                assertThat(row.getQuantity()).isEqualTo(2);
                assertThat(row.getPrice()).isEqualByComparingTo("100.50");
            });
            ArgumentCaptor<Iterable<LedgerRecord>> ledgerRows = ArgumentCaptor.forClass((Class) Iterable.class);
            verify(ledgers).saveAll(ledgerRows.capture());
            assertThat(ledgerRows.getValue()).singleElement().satisfies(row -> {
                assertThat(row.getParticulars()).isEqualTo("Deposit");
                assertThat(row.getFileName()).isEqualTo(ledger.toAbsolutePath().toString());
                assertThat(row.getCreateDateTime()).isNotNull();
            });
        }
    }

    @Test
    void rejectsMissingInputWithoutStartingAJob() {
        try (AnnotationConfigApplicationContext context = context()) {
            assertThatThrownBy(() -> context.getBean(BatchJobService.class)
                    .runFile(directory.resolve("missing.csv"), false)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> context.getBean(LedgerBalancesBatchJobService.class)
                    .runFile(directory, false)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> context.getBean(BatchJobService.class).runCsvProcessingJob())
                    .isInstanceOf(IllegalArgumentException.class);
            assertThat(context.getBean(JobRepository.class).getJobNames()).isEmpty();
        }
    }

    private AnnotationConfigApplicationContext context() {
        return new AnnotationConfigApplicationContext(HostInfrastructure.class,
                BatchConfiguration.class, LedgerBalancesBatchConfiguration.class);
    }

    private JobExecution await(JobRepository repository, JobExecution submitted) throws InterruptedException {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(15));
        JobExecution execution;
        do {
            execution = repository.getJobExecution(submitted.getId());
            if (!execution.getStatus().isRunning()) return execution;
            Thread.sleep(25);
        } while (Instant.now().isBefore(deadline));
        throw new AssertionError("Batch execution did not finish");
    }

    @Configuration(proxyBeanMethods = false)
    @EnableBatchProcessing
    @EnableJdbcJobRepository
    static class HostInfrastructure {
        @Bean(destroyMethod = "shutdown")
        DataSource dataSource() {
            return new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2)
                    .setName("core-" + UUID.randomUUID())
                    .addScript("classpath:org/springframework/batch/core/schema-h2.sql").build();
        }
        @Bean JdbcTransactionManager transactionManager(DataSource dataSource) {
            return new JdbcTransactionManager(dataSource);
        }
        @Bean TradeRecordRepository tradeRecordRepository() { return mock(TradeRecordRepository.class); }
        @Bean LedgerRecordRepository ledgerRecordRepository() { return mock(LedgerRecordRepository.class); }
    }
}
