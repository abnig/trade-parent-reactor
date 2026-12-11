package com.trading.coin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.batch.infrastructure.item.Chunk;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

import com.trading.coin.batch.config.CoinBatchConfiguration;
import com.trading.coin.batch.model.outbound.MutualFundTxnOutbound;
import com.trading.coin.batch.processor.CoinRecordProcessor;
import com.trading.coin.batch.writer.CoinRecordWriter;
import com.trading.coin.service.CoinTransactionUploadJobService;
import com.trading.repository.MutualFundBrokerAccountRepository;
import com.trading.repository.MutualFundRepository;
import com.trading.repository.MutualFundTxnRepository;
import com.trading.repository.UserPortfolioRepositoryFactory;

class CoinUploadJobIntegrationTest {
    @TempDir Path directory;
    private static final String CSV = "client_id,isin,scheme_name,plan,transaction_mode,settlement_id,trade_date,ordered_at,"
            + "folio_number,amount,units,nav,status,exchange_order_id,remarks,tag\n"
            + "SYNTHETIC,TESTISIN,Example,Direct,BUY,001,30/11/2026,10:00 AM,0001,10,1,10,COMPLETE,0002,example,tag\n";

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void realReaderStepAndJobRunSynchronouslyWithProcessingAndPersistenceTestDoubles() throws Exception {
        EmbeddedDatabase source = database();
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.getBeanFactory().registerSingleton("dataSource", source);
            context.getBeanFactory().registerSingleton("coinImportSession", mock(com.trading.coin.batch.CoinImportSession.class));
            context.register(CoinBatchConfiguration.class, ProcessingDoubles.class);
            context.refresh();
            JobRepository repository = context.getBean(JobRepository.class);
            assertThat(repository.getJobNames()).isEmpty();
            assertThat(context.getBeansOfType(Job.class)).containsOnlyKeys(CoinBatchConfiguration.JOB_NAME);
            assertThat(context.getBean(CoinBatchConfiguration.JOB_NAME, Job.class).isRestartable()).isTrue();

            Path file = Files.writeString(directory.resolve("input.csv"), CSV);
            JobParameters parameters = new JobParametersBuilder().addString("inputFile", file.toString())
                    .addLong("LOGGED_IN_USER", 42L).toJobParameters();
            JobExecution execution = context.getBean(JobOperator.class)
                    .start(context.getBean(CoinBatchConfiguration.JOB_NAME, Job.class), parameters);
            assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
            assertThat(execution.getStepExecutions()).singleElement().satisfies(step -> {
                assertThat(step.getStepName()).isEqualTo("coin-transaction-upload-step");
                assertThat(step.getReadCount()).isEqualTo(1);
                assertThat(step.getWriteCount()).isEqualTo(1);
            });
            CoinRecordProcessor processor = context.getBean(CoinRecordProcessor.class);
            ArgumentCaptor<StepExecution> step = ArgumentCaptor.forClass(StepExecution.class);
            verify(processor).beforeStep(step.capture());
            assertThat(step.getValue().getJobParameters().getLong("LOGGED_IN_USER")).isEqualTo(42L);
            verify(processor).process(any());
            ArgumentCaptor<Chunk> outputs = ArgumentCaptor.forClass(Chunk.class);
            verify(context.getBean(CoinRecordWriter.class)).write(outputs.capture());
            assertThat(((Chunk<?>) outputs.getValue()).getItems()).hasSize(1);
        } finally {
            source.shutdown();
        }
    }

    @Test
    void hostLauncherUsesOwnerRepositoriesUniqueExecutionsAndDoesNotCloseHostDataSource() throws Exception {
        EmbeddedDatabase source = database();
        try {
            UserPortfolioRepositoryFactory factory = mock(UserPortfolioRepositoryFactory.class);
            MutualFundBrokerAccountRepository brokers = mock(MutualFundBrokerAccountRepository.class);
            MutualFundRepository funds = mock(MutualFundRepository.class);
            MutualFundTxnRepository transactions = mock(MutualFundTxnRepository.class);
            when(factory.brokers(42L)).thenReturn(brokers);
            when(factory.funds(42L)).thenReturn(funds);
            when(factory.transactions(42L)).thenReturn(transactions);
            com.trading.repository.CoinUploadRepository uploads = mock(com.trading.repository.CoinUploadRepository.class);
        when(uploads.reserve(org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString()))
                .thenReturn(new com.trading.model.coin.CoinUploadAttempt(1L, 1L));
        CoinTransactionUploadJobService launcher = new CoinTransactionUploadJobService(source, factory, org.mockito.Mockito.mock(com.trading.repository.market.MutualFundCandleService.class, invocation -> com.trading.model.result.BenchmarkCandleIds.EMPTY), uploads);
            Path file = Files.writeString(directory.resolve("input.csv"), CSV);
            JobExecution first = launcher.runFile(file, 42L);
            Path retry = Files.writeString(directory.resolve("new-staged.csv"), CSV);
            JobExecution second = launcher.runFile(retry, "input.csv", 42L);

            // A missing account is rejected; launching must not imply an import succeeded.
            assertThat(first.getStatus()).isEqualTo(BatchStatus.FAILED);
            assertThat(second.getStatus()).isEqualTo(BatchStatus.FAILED);
            assertThat(first.getId()).isNotEqualTo(second.getId());
            assertThat(first.getJobParameters().getLong("LOGGED_IN_USER")).isEqualTo(42L);
            assertThat(first.getJobParameters().getString("inputFile")).isEqualTo(file.toString());
            assertThat(first.getJobInstance().getId()).isEqualTo(second.getJobInstance().getId());
            assertThat(first.getJobParameters().getString("filename")).isEqualTo("input.csv");
            assertThat(second.getJobParameters().getString("inputFile")).isEqualTo(retry.toString());
            assertThat(first.getJobParameters().getIdentifyingParameters())
                    .extracting(parameter -> parameter.name()).containsExactlyInAnyOrder("filename", "LOGGED_IN_USER", "uploadId");
            assertThat(first.getJobParameters().getLong("uploadId")).isEqualTo(1L);
            assertThat(new JdbcTemplate(source).queryForObject("SELECT COUNT(*) FROM batch_job_execution", Long.class))
                    .isEqualTo(2L);
            verify(brokers, org.mockito.Mockito.times(2)).findbyOwnerUserId(42L);
            verify(factory, org.mockito.Mockito.times(2)).transactions(42L);
            verifyNoInteractions(funds, transactions);
        } finally {
            source.shutdown();
        }
    }

    @Test
    void rejectsInvalidOwnerOrMissingFileBeforeOpeningAnImportContext() {
        DataSource source = mock(DataSource.class);
        UserPortfolioRepositoryFactory factory = mock(UserPortfolioRepositoryFactory.class);
        com.trading.repository.CoinUploadRepository uploads = mock(com.trading.repository.CoinUploadRepository.class);
        when(uploads.reserve(org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString()))
                .thenReturn(new com.trading.model.coin.CoinUploadAttempt(1L, 1L));
        CoinTransactionUploadJobService launcher = new CoinTransactionUploadJobService(source, factory, org.mockito.Mockito.mock(com.trading.repository.market.MutualFundCandleService.class, invocation -> com.trading.model.result.BenchmarkCandleIds.EMPTY), uploads);
        assertThatThrownBy(() -> launcher.runFile(directory, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> launcher.runFile(directory.resolve("missing.csv"), 42))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(source, factory);
    }

    private EmbeddedDatabase database() {
        return new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2)
                .setName("coin-upload-" + UUID.randomUUID() + ";MODE=PostgreSQL")
                .addScript("classpath:db/migration/V2__spring_batch_schema.sql").build();
    }

    @Configuration(proxyBeanMethods = false)
    static class ProcessingDoubles {
        @Bean com.trading.repository.market.MutualFundCandleService candles() {
            return mock(com.trading.repository.market.MutualFundCandleService.class, invocation -> com.trading.model.result.BenchmarkCandleIds.EMPTY);
        }
        @Bean MutualFundTxnRepository transactions() { return mock(MutualFundTxnRepository.class); }
        @Bean CoinRecordProcessor coinRecordProcessor() throws Exception {
            CoinRecordProcessor processor = mock(CoinRecordProcessor.class);
            when(processor.process(any())).thenReturn(List.of(new MutualFundTxnOutbound()));
            return processor;
        }
        @Bean CoinRecordWriter coinRecordWriter() { return mock(CoinRecordWriter.class); }
    }
}
