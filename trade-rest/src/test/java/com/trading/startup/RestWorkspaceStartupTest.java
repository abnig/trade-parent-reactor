package com.trading.startup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.ConfigurationClassPostProcessor;

import com.trading.TradeRestApplication;

class RestWorkspaceStartupTest {
    @Test
    void workspaceScanExcludesStandaloneLaunchersAndBatchInfrastructure() throws Exception {
        // The actual dependency is the plain core JAR/workspace module, never the CLI.
        assertThatThrownBy(() -> Class.forName("com.trading.kite.TradeBatchApplication"))
                .isInstanceOf(ClassNotFoundException.class);
        assertThatThrownBy(() -> Class.forName("org.springframework.boot.batch.autoconfigure.BatchAutoConfiguration"))
                .isInstanceOf(ClassNotFoundException.class);
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.register(TradeRestApplication.class);
            ConfigurationClassPostProcessor processor = new ConfigurationClassPostProcessor();
            processor.setEnvironment(context.getEnvironment());
            processor.setResourceLoader(context);
            processor.setBeanClassLoader(context.getClassLoader());
            // Parse the real configuration graph without instantiating any runner or datasource.
            processor.postProcessBeanDefinitionRegistry(context.getDefaultListableBeanFactory());

            assertThat(Arrays.asList(context.getBeanDefinitionNames()))
                    .contains("tradeRestApplication", "registrationService", "securityConfiguration",
                            "ownedPortfolioConfiguration", "ownedBrokers", "ownedFunds",
                            "ownedTransactions", "ownedValues", "zerodhaTransactionUploadService")
                    .doesNotContain("tradeBatchApplication", "ledgerBalancesBatchApplication",
                            "coinOrderHistoryBatchApplication", "batchConfiguration",
                            "ledgerBalancesBatchConfiguration", "batchJobService",
                            "ledgerBalancesBatchJobService", "csvProcessingJob", "ledgerCsvProcessingJob",
                            "coinBatchConfiguration", "coinOrderHistoryImportJob", "coinTransactionManager",
                            "coinTaskExecutor", "ledgerFileItemReader", "jobRepository", "jobOperator");
        }
    }
}
