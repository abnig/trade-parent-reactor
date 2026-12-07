package com.trading.kite;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

class BatchCliIntegrationTest {
    @TempDir Path directory;

    @Test
    void defaultTradeSelectionPersistsRowsAndDoesNotDiscoverLedgerOrCoin() throws Exception {
        Files.writeString(directory.resolve("trade.csv"),
                "TEST,INE000000001,2026-11-01,NSE,EQ,EQ,buy,false,2,100.50,123,ORDER1,2026-11-01T10:00:00\n");
        Files.copy(directory.resolve("trade.csv"), directory.resolve("second-trade.csv"));
        try (ConfigurableApplicationContext context = start()) {
            assertThat(context.containsBean("csvProcessingJob")).isTrue();
            assertThat(context.containsBean("ledgerCsvProcessingJob")).isFalse();
            assertThat(context.containsBean("coinBatchConfiguration")).isFalse();
            JdbcTemplate jdbc = new JdbcTemplate(context.getBean(javax.sql.DataSource.class));
            assertThat(jdbc.queryForObject("select count(*) from trade_records", Long.class)).isEqualTo(2);
            assertThat(jdbc.queryForObject("select count(*) from ledger_records", Long.class)).isZero();
            assertThat(jdbc.queryForObject(
                    "select count(*) from batch_job_execution where status='COMPLETED'", Long.class)).isEqualTo(2);
        }
    }

    @Test
    void ledgerSelectionPersistsRowsAndDoesNotDiscoverTrade() throws Exception {
        Files.writeString(directory.resolve("ledger.csv"), "Deposit,2026-11-01,TEST,Receipt,0,200,200\n");
        try (ConfigurableApplicationContext context = start("--batch.job=ledger")) {
            assertThat(context.containsBean("ledgerCsvProcessingJob")).isTrue();
            assertThat(context.containsBean("csvProcessingJob")).isFalse();
            JdbcTemplate jdbc = new JdbcTemplate(context.getBean(javax.sql.DataSource.class));
            assertThat(jdbc.queryForObject("select count(*) from ledger_records", Long.class)).isEqualTo(1);
            assertThat(jdbc.queryForObject("select count(*) from trade_records", Long.class)).isZero();
            assertThat(jdbc.queryForObject("select status from batch_job_execution", String.class)).isEqualTo("COMPLETED");
        }
    }

    @Test
    void invalidSelectionFailsInsteadOfSilentlyRunningNothing() {
        assertThatThrownBy(() -> start("--batch.job=coin"))
                .hasRootCauseMessage("batch.job must be trade or ledger");
    }

    @Test
    void asynchronousJobFailureFailsCliStartup() throws Exception {
        Files.writeString(directory.resolve("invalid.csv"), "not a trade row\nnot a trade row\n");
        assertThatThrownBy(() -> start("--batch.skip-limit=1"))
                .hasStackTraceContaining("One or more batch jobs did not complete successfully");
    }

    private ConfigurableApplicationContext start(String... additional) {
        SpringApplication application = new SpringApplication(TradeBatchApplication.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        List<String> args = new ArrayList<>(List.of(
                "--spring.profiles.active=test",
                "--spring.datasource.url=jdbc:h2:mem:cli-" + UUID.randomUUID(),
                "--spring.datasource.driver-class-name=org.h2.Driver",
                "--spring.datasource.username=sa", "--spring.datasource.password=",
                "--spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect",
                "--spring.jpa.hibernate.ddl-auto=create-drop",
                "--spring.sql.init.mode=always",
                "--spring.sql.init.schema-locations=classpath:org/springframework/batch/core/schema-h2.sql",
                "--batch.csv.input-file-path=" + directory,
                "--batch.csv.ledger-input-file-path=" + directory,
                "--logging.level.org.springframework.jdbc=INFO"));
        args.addAll(List.of(additional));
        return application.run(args.toArray(String[]::new));
    }
}
