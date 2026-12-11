package com.trading.upload;

import java.util.List;
import com.trading.repository.CoinUploadStateException;
import com.trading.repository.PageRequest;
import com.trading.repository.impl.JdbcCoinUploadRepository;
import com.trading.support.PostgresTestDatabase;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import static org.assertj.core.api.Assertions.*;

class PostgresCoinUploadMigrationTest {
    @Test
    void upgradeRetainsLegacyFilenameProtectionWithoutInventingProvenance() {
        DriverManagerDataSource source = PostgresTestDatabase.dataSource("coin_upload_test");
        JdbcTemplate jdbc = new JdbcTemplate(source);
        jdbc.execute("DROP SCHEMA public CASCADE");
        jdbc.execute("CREATE SCHEMA public");
        ResourceDatabasePopulator scripts = new ResourceDatabasePopulator();
        for (String name : List.of("V2__spring_batch_schema.sql", "V3__application_schema.sql", "V5__create_app_user.sql",
                "V6__portfolio_ownership.sql", "V9__mutual_fund_orders.sql", "V10__move_folio_to_mutual_fund.sql",
                "V11__move_order_metadata_to_transactions.sql", "V12__unique_broker_account_per_owner.sql",
                "V13__relax_mutual_fund_isin_length.sql", "V17__upstox_historical_candles.sql",
                "V18__upstox_historical_candle_id.sql", "V19__mutual_fund_candle_references.sql")) {
            scripts.addScript(new ClassPathResource("db/migration/" + name));
        }
        scripts.execute(source);
        Flyway.configure().dataSource(source).locations("classpath:db/migration")
                .baselineOnMigrate(true).baselineVersion("19").target("20").load().migrate();
        jdbc.update("INSERT INTO users(id, username, email, password) VALUES (42,'synthetic','synthetic@example.invalid','unused')");
        int id = 0;
        for (String state : List.of("COMPLETED", "STARTED", "UNKNOWN", "FAILED", "STOPPED")) {
            id++;
            jdbc.update("INSERT INTO batch_job_instance(job_instance_id, version, job_name, job_key) VALUES (?,0,'coin-transaction-upload-job',?)", id, "key" + id);
            jdbc.update("INSERT INTO batch_job_execution(job_execution_id, version, job_instance_id, create_time, status) VALUES (?,0,?,CURRENT_TIMESTAMP,?)", id, id, state);
            jdbc.update("INSERT INTO batch_job_execution_params VALUES (?,'filename','java.lang.String',?,'Y')", id, state + ".csv");
            jdbc.update("INSERT INTO batch_job_execution_params VALUES (?,'LOGGED_IN_USER','java.lang.Long','42','Y')", id);
        }
        Flyway.configure().dataSource(source).locations("classpath:db/migration").target("21").load().migrate();
        JdbcCoinUploadRepository uploads = new JdbcCoinUploadRepository(source);
        assertThat(uploads.count(42)).isEqualTo(3);
        assertThat(uploads.findAll(42, PageRequest.of(0, 20))).allSatisfy(file -> {
            assertThat(file.isDetailsAvailable()).isFalse();
            assertThat(file.isUndoAllowed()).isFalse();
            assertThat(file.postedRows()).isNull();
            assertThatThrownBy(() -> uploads.reserve(42, file.originalFilename(), "hash")).isInstanceOf(CoinUploadStateException.class);
            assertThatThrownBy(() -> uploads.undo(42, file.uploadId())).isInstanceOf(CoinUploadStateException.class);
        });
        assertThat(jdbc.queryForObject("SELECT status FROM coin_upload_file_dtls WHERE original_filename='COMPLETED.csv'", String.class)).isEqualTo("LEGACY");
        assertThat(uploads.reserve(42, "FAILED.csv", "hash").uploadId()).isPositive();
        assertThat(uploads.reserve(42, "STOPPED.csv", "hash").uploadId()).isPositive();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='public' AND table_name='coin_upload_row'", Integer.class)).isZero();
    }
}
