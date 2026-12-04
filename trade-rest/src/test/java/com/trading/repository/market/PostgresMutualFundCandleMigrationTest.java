package com.trading.repository.market;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Properties;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import com.trading.support.PostgresTestDatabase;

class PostgresMutualFundCandleMigrationTest {
    private JdbcTemplate jdbc;
    private String schema;
    private Flyway flyway;

    @BeforeEach
    void setup() {
        DriverManagerDataSource source = PostgresTestDatabase.dataSource("market_test");
        schema = "fund_candle_" + UUID.randomUUID().toString().replace("-", "");
        new JdbcTemplate(source).execute("CREATE SCHEMA " + schema);
        Properties properties = new Properties();
        properties.setProperty("currentSchema", schema);
        source.setConnectionProperties(properties);
        jdbc = new JdbcTemplate(source);
        // Isolate V19 using the actual prerequisite table definitions.
        new ResourceDatabasePopulator(
                new ClassPathResource("db/migration/V3__application_schema.sql"),
                new ClassPathResource("db/migration/V17__upstox_historical_candles.sql"),
                new ClassPathResource("db/migration/V18__upstox_historical_candle_id.sql"))
                .execute(source);
        jdbc.update("INSERT INTO mutual_fund_broker_account(broker_name, account_id) VALUES ('Test', '001')");
        jdbc.update("INSERT INTO mutual_fund(broker_account_id, mutual_fund_name) VALUES (1, 'Test fund')");
        insertUnlinkedRows();
        flyway = Flyway.configure().dataSource(source).defaultSchema(schema)
                .locations("classpath:db/migration").baselineOnMigrate(true)
                .baselineVersion("18").target("19").load();
        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(1);
    }

    private void insertUnlinkedRows() {
        jdbc.update("INSERT INTO mutual_fund_txn(mutual_fund_id, amount, txn_date) VALUES (1, 100, CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO mutual_fund_value(mutual_fund_id, total_value, value_as_of_date) VALUES (1, 100, CURRENT_TIMESTAMP)");
    }

    @AfterEach
    void cleanup() {
        if (jdbc != null) jdbc.execute("DROP SCHEMA " + schema + " CASCADE");
    }

    @ParameterizedTest
    @ValueSource(strings = {"mutual_fund_txn", "mutual_fund_value"})
    void preservesRowsAllowsNullAndEnforcesCandleReference(String table) {
        flyway.validate();
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        insertUnlinkedRows();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE candle_id IS NULL", Integer.class))
                .isEqualTo(2);
        Long candleId = jdbc.queryForObject("""
                INSERT INTO upstox_historical_candle
                    (instrument_key, candle_unit, candle_interval, candle_time,
                     open_price, high_price, low_price, close_price, volume, open_interest)
                VALUES ('BSE_INDEX|SENSEX', 'days', 1, CURRENT_TIMESTAMP, 100, 101, 99, 100, 0, 0)
                RETURNING candle_id
                """, Long.class);
        assertThat(jdbc.update("UPDATE " + table + " SET candle_id = ?", candleId)).isEqualTo(2);
        assertThatThrownBy(() -> jdbc.update("UPDATE " + table + " SET candle_id = ?", candleId + 1))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("DELETE FROM upstox_historical_candle WHERE candle_id = ?", candleId))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(jdbc.update("UPDATE " + table + " SET candle_id = NULL")).isEqualTo(2);
        assertThat(jdbc.update("DELETE FROM upstox_historical_candle WHERE candle_id = ?", candleId)).isEqualTo(1);
    }
}
