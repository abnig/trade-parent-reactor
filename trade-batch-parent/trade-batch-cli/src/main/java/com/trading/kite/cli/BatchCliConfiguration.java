package com.trading.kite.cli;

import org.springframework.batch.core.configuration.annotation.EnableBatchProcessing;
import org.springframework.batch.core.configuration.annotation.EnableJdbcJobRepository;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import com.trading.kite.batch.config.BatchConfiguration;
import com.trading.kite.batch.config.LedgerBalancesBatchConfiguration;
import com.trading.kite.service.BatchJobService;
import com.trading.kite.service.LedgerBalancesBatchJobService;

@Configuration(proxyBeanMethods = false)
@EnableBatchProcessing
@EnableJdbcJobRepository
@Import({BatchCliConfiguration.Trade.class, BatchCliConfiguration.Ledger.class})
public class BatchCliConfiguration {
    public BatchCliConfiguration(@Value("${batch.job:trade}") String job) {
        if (!job.equals("trade") && !job.equals("ledger")) {
            throw new IllegalArgumentException("batch.job must be trade or ledger");
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(name = "batch.job", havingValue = "trade", matchIfMissing = true)
    @Import(BatchConfiguration.class)
    static class Trade {
        @Bean
        BatchCommandLineRunner batchCommandLineRunner(BatchJobService jobs, JobRepository repository) {
            return new BatchCommandLineRunner(jobs::runCsvProcessingJob, repository);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(name = "batch.job", havingValue = "ledger")
    @Import(LedgerBalancesBatchConfiguration.class)
    static class Ledger {
        @Bean
        BatchCommandLineRunner batchCommandLineRunner(LedgerBalancesBatchJobService jobs, JobRepository repository) {
            return new BatchCommandLineRunner(jobs::runCsvProcessingJob, repository);
        }
    }

}
