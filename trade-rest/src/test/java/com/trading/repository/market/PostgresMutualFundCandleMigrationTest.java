package com.trading.repository.market;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Properties;
import java.util.List;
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

    private Long candle(String instrument) {
        return jdbc.queryForObject("""
                INSERT INTO upstox_historical_candle
                    (instrument_key, candle_unit, candle_interval, candle_time,
                     open_price, high_price, low_price, close_price, volume, open_interest)
                VALUES (?, 'days', 1, CURRENT_TIMESTAMP, 100, 101, 99, 100, 0, 0)
                RETURNING candle_id
                """, Long.class, instrument);
    }

    private Flyway version20() {
        return Flyway.configure().dataSource(jdbc.getDataSource()).defaultSchema(schema)
                .locations("classpath:db/migration").target("20").load();
    }

    @org.junit.jupiter.api.Test
    void splitsExistingReferencesByInstrumentAndRetainsBothForeignKeys() {
        Long sensex = candle("BSE_INDEX|SENSEX");
        Long nifty50 = candle("NSE_INDEX|Nifty 50");
        insertUnlinkedRows();
        insertUnlinkedRows();
        for (String table : List.of("mutual_fund_txn", "mutual_fund_value")) {
            String id = table.equals("mutual_fund_txn") ? "mutual_fund_txn_id" : "val_id";
            jdbc.update("UPDATE " + table + " SET candle_id = ? WHERE " + id + " = 1", sensex);
            jdbc.update("UPDATE " + table + " SET candle_id = ? WHERE " + id + " = 2", nifty50);
        }

        Flyway upgrade = version20();
        assertThat(upgrade.migrate().migrationsExecuted).isEqualTo(1);
        upgrade.validate();
        assertThat(upgrade.migrate().migrationsExecuted).isZero();
        for (String table : List.of("mutual_fund_txn", "mutual_fund_value")) {
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE sensex_candle_id = ? AND nifty50_candle_id IS NULL",
                    Integer.class, sensex)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE nifty50_candle_id = ? AND sensex_candle_id IS NULL",
                    Integer.class, nifty50)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE sensex_candle_id IS NULL AND nifty50_candle_id IS NULL",
                    Integer.class)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = ? AND table_name = ? AND column_name = 'candle_id'",
                    Integer.class, schema, table)).isZero();
            for (String column : List.of("sensex_candle_id", "nifty50_candle_id")) {
                assertThatThrownBy(() -> jdbc.update("UPDATE " + table + " SET " + column + " = ?", 999999L))
                        .isInstanceOf(DataIntegrityViolationException.class);
            }
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM pg_indexes WHERE schemaname = ? AND tablename = ? AND indexname IN (?, ?)",
                    Integer.class, schema, table, "idx_" + table + "_sensex_candle", "idx_" + table + "_nifty50_candle")).isEqualTo(2);
        }
        for (Long id : List.of(sensex, nifty50)) {
            assertThatThrownBy(() -> jdbc.update("DELETE FROM upstox_historical_candle WHERE candle_id = ?", id))
                    .isInstanceOf(DataIntegrityViolationException.class);
        }
        for (String table : List.of("mutual_fund_txn", "mutual_fund_value")) {
            jdbc.update("UPDATE " + table + " SET sensex_candle_id = ?, nifty50_candle_id = ?", sensex, nifty50);
            jdbc.update("UPDATE " + table + " SET sensex_candle_id = NULL, nifty50_candle_id = NULL");
        }
        assertThat(jdbc.update("DELETE FROM upstox_historical_candle")).isEqualTo(2);
    }

    @ParameterizedTest
    @ValueSource(strings = {"mutual_fund_txn", "mutual_fund_value"})
    void refusesUnsupportedExistingBenchmarkWithoutChangingEitherTable(String table) {
        Long id = candle("NSE_INDEX|Nifty Bank");
        jdbc.update("UPDATE " + table + " SET candle_id = ?", id);
        assertThatThrownBy(() -> version20().migrate()).hasMessageContaining("unsupported benchmark");
        assertThat(jdbc.queryForObject("SELECT candle_id FROM " + table, Long.class)).isEqualTo(id);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = ? AND column_name IN ('sensex_candle_id', 'nifty50_candle_id')",
                Integer.class, schema)).isZero();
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
