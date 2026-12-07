package com.trading.repository.market;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import com.squareup.okhttp.MediaType;
import com.squareup.okhttp.Protocol;
import com.squareup.okhttp.Response;
import com.squareup.okhttp.ResponseBody;
import com.trading.support.PostgresTestDatabase;
import com.upstox.api.GetHistoricalCandleResponse;

import io.swagger.client.api.HistoryV3Api;

/** Real SDK decoding, service, transactional repository and V17/V18 on disposable PostgreSQL. */
class PostgresUpstoxHistoricalCandleTest {
    private static final String SAMPLE = """
            {"status":"success","data":{"candles":[
              ["2026-12-02T00:00:00+05:30",84075.98,84122.1,83215.06,83630.69,0,0],
              ["2026-12-01T00:00:00+05:30",84897.32,84982.23,84231.87,84483.08,0,0]
            ]}}
            """;

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement
    static class TransactionConfiguration { }

    private final AtomicReference<String> responseJson = new AtomicReference<>(SAMPLE);
    private AnnotationConfigApplicationContext context;
    private JdbcTemplate jdbc;
    private Flyway flyway;
    private String schema;

    @BeforeEach
    void setup() {
        DriverManagerDataSource source = PostgresTestDatabase.dataSource("market_test");
        schema = "candles_" + UUID.randomUUID().toString().replace("-", "");
        new JdbcTemplate(source).execute("CREATE SCHEMA " + schema);
        Properties properties = new Properties();
        properties.setProperty("currentSchema", schema);
        source.setConnectionProperties(properties);
        jdbc = new JdbcTemplate(source);
        // Isolate V17: shared candles require no user/account tables or historical extensions.
        flyway = Flyway.configure().dataSource(source).defaultSchema(schema)
                .locations("classpath:db/migration").baselineVersion("16").target("17").load();
        flyway.baseline();
        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(1);

        context = new AnnotationConfigApplicationContext();
        context.registerBean(DataSource.class, () -> source);
        context.registerBean(JdbcTemplate.class, () -> jdbc);
        context.registerBean(PlatformTransactionManager.class, () -> new JdbcTransactionManager(source));
        context.register(TransactionConfiguration.class, JdbcUpstoxHistoricalCandleRepository.class);
        context.refresh();
        // Seed the previous schema to exercise identity backfill on every upgrade.
        service().fetchHistoricalCandles();
        migrateTo18();
        jdbc.execute("DELETE FROM upstox_historical_candle");
    }

    private void migrateTo18() {
        flyway = Flyway.configure().dataSource(jdbc.getDataSource()).defaultSchema(schema)
                .locations("classpath:db/migration").target("18").load();
        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT candle_id FROM upstox_historical_candle ORDER BY candle_id", Long.class))
                .containsExactly(1L, 2L);
        assertThat(rowCount()).isEqualTo(2);
    }

    @Test
    void resolvesOnlyTheExactIndianMarketDateAndDailySeries() {
        Long id = service().fetchDailyCandleId(LocalDate.of(2026, 12, 1));
        assertThat(id).isNotNull();
        assertThat(jdbc.queryForObject("SELECT (candle_time AT TIME ZONE 'Asia/Kolkata')::date FROM upstox_historical_candle WHERE candle_id = ?",
                LocalDate.class, id)).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(service().fetchDailyCandleId(LocalDate.of(2026, 11, 30))).isNull();
        assertThat(service("NSE_INDEX|Nifty 50", "minutes", 5)
                .fetchDailyCandleId(LocalDate.of(2026, 12, 1))).isNotEqualTo(id);
    }

    @Test
    void optionalCandleSqlFailureDoesNotPoisonEnclosingTransaction() {
        jdbc.execute("CREATE TABLE outer_work (value INTEGER)");
        jdbc.execute("ALTER TABLE upstox_historical_candle ADD CONSTRAINT synthetic_failure CHECK (close_price <> 84483.08)");
        org.springframework.transaction.support.TransactionTemplate outer =
                new org.springframework.transaction.support.TransactionTemplate(context.getBean(PlatformTransactionManager.class));
        MutualFundCandleService resolver = new MutualFundCandleService(service(), jdbc.getDataSource());
        outer.executeWithoutResult(status -> {
            jdbc.update("INSERT INTO outer_work VALUES (1)");
            assertThat(resolver.resolveCandleIds(LocalDate.of(2026, 12, 1)).getSensexCandleId()).isNull();
            jdbc.update("INSERT INTO outer_work VALUES (2)");
        });
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM outer_work", Integer.class)).isEqualTo(2);
        assertThat(rowCount()).isZero();
    }

    @Test
    void optionalHttpFailureSavesNoCandleAndReturnsNull() {
        responseJson.set("{\"status\":\"error\"}");
        MutualFundCandleService resolver = new MutualFundCandleService(service(), jdbc.getDataSource());
        assertThat(resolver.resolveCandleIds(LocalDate.of(2026, 12, 1)).getSensexCandleId()).isNull();
        assertThat(rowCount()).isZero();
    }

    @Test
    void generatedCandleIdIsPrimaryKeyAndOriginalKeyRemainsUnique() {
        service().fetchHistoricalCandles();
        List<Long> ids = jdbc.queryForList("SELECT candle_id FROM upstox_historical_candle ORDER BY candle_id", Long.class);
        assertThat(ids).containsExactly(3L, 4L);
        service().fetchHistoricalCandles();
        assertThat(jdbc.queryForList("SELECT candle_id FROM upstox_historical_candle ORDER BY candle_id", Long.class))
                .isEqualTo(ids);
        assertThat(jdbc.queryForList("""
                SELECT k.column_name FROM information_schema.table_constraints t
                JOIN information_schema.key_column_usage k
                  ON k.constraint_schema = t.constraint_schema AND k.constraint_name = t.constraint_name
                WHERE t.table_schema = ? AND t.table_name = 'upstox_historical_candle'
                  AND t.constraint_type = 'PRIMARY KEY'
                ORDER BY k.ordinal_position
                """, String.class, schema)).containsExactly("candle_id");
        assertThatThrownBy(() -> jdbc.execute("""
                INSERT INTO upstox_historical_candle
                    (instrument_key, candle_unit, candle_interval, candle_time,
                     open_price, high_price, low_price, close_price, volume, open_interest)
                SELECT instrument_key, candle_unit, candle_interval, candle_time,
                       open_price, high_price, low_price, close_price, volume, open_interest
                FROM upstox_historical_candle LIMIT 1
                """)).isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uq_upstox_historical_candle_series_time");
    }

    @AfterEach
    void cleanup() {
        if (context != null) context.close();
        if (jdbc != null) jdbc.execute("DROP SCHEMA " + schema + " CASCADE");
    }

    private UpstoxHistoricalCandleService service(String instrument, String unit, int interval) {
        HistoryV3Api api = UpstoxHistoricalCandleService.createApi("synthetic-test-token");
        api.getApiClient().getHttpClient().interceptors().add(chain -> new Response.Builder()
                .request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("Synthetic response")
                .body(ResponseBody.create(MediaType.parse("application/json"), responseJson.get())).build());
        return new UpstoxHistoricalCandleService("synthetic-test-token", instrument, unit, interval,
                Clock.fixed(Instant.parse("2026-12-02T10:00:00Z"), ZoneOffset.UTC), api,
                context.getBean(UpstoxHistoricalCandleRepository.class));
    }

    private UpstoxHistoricalCandleService service() {
        return service("BSE_INDEX|SENSEX", "days", 1);
    }

    private int rowCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM upstox_historical_candle", Integer.class);
    }

    @Test
    void migratesAndStoresBothSampleCandlesWithoutAnyUserOrAccountTables() {
        flyway.validate();
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        GetHistoricalCandleResponse response = service().fetchHistoricalCandles();
        assertThat(response.getData().getCandles()).hasSize(2);
        assertThat(rowCount()).isEqualTo(2);
        List<LocalDate> dates = jdbc.query("""
                SELECT (candle_time AT TIME ZONE 'Asia/Kolkata')::date AS market_date
                FROM upstox_historical_candle ORDER BY candle_time DESC
                """, (row, index) -> row.getObject("market_date", LocalDate.class));
        assertThat(dates).containsExactly(LocalDate.of(2026, 12, 2), LocalDate.of(2026, 12, 1));
        jdbc.query("SELECT * FROM upstox_historical_candle ORDER BY candle_time DESC", (row, index) -> {
            List<Object> candle = response.getData().getCandles().get(index);
            assertThat(row.getString("instrument_key")).isEqualTo("BSE_INDEX|SENSEX");
            assertThat(row.getString("candle_unit")).isEqualTo("days");
            assertThat(row.getInt("candle_interval")).isEqualTo(1);
            assertThat(row.getObject("candle_time", OffsetDateTime.class).toInstant())
                    .isEqualTo(OffsetDateTime.parse((String) candle.get(0)).toInstant());
            assertThat(row.getBigDecimal("open_price")).isEqualByComparingTo((BigDecimal) candle.get(1));
            assertThat(row.getBigDecimal("high_price")).isEqualByComparingTo((BigDecimal) candle.get(2));
            assertThat(row.getBigDecimal("low_price")).isEqualByComparingTo((BigDecimal) candle.get(3));
            assertThat(row.getBigDecimal("close_price")).isEqualByComparingTo((BigDecimal) candle.get(4));
            assertThat(row.getLong("volume")).isZero();
            assertThat(row.getLong("open_interest")).isZero();
            assertThat(row.getObject("updated_at")).isNotNull();
            return row.getString("instrument_key");
        });
        assertThat(jdbc.queryForObject("SELECT to_regclass('users') IS NULL", Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.table_constraints
                WHERE table_schema = ? AND table_name = 'upstox_historical_candle'
                    AND constraint_type = 'FOREIGN KEY'
                """, Integer.class, schema)).isZero();
    }

    @Test
    void repeatedFetchRefreshesExistingCandlesInsteadOfDuplicatingThem() {
        service().fetchHistoricalCandles();
        responseJson.set(SAMPLE.replace("83630.69", "83631.25"));
        service().fetchHistoricalCandles();
        assertThat(rowCount()).isEqualTo(2);
        assertThat(jdbc.queryForObject("""
                SELECT close_price FROM upstox_historical_candle ORDER BY candle_time DESC LIMIT 1
                """, BigDecimal.class)).isEqualByComparingTo("83631.25");
    }

    @Test
    void rawAndEncodedPerCallKeysShareCandleRowsAndResolveTheSameDailyId() {
        UpstoxHistoricalCandleService service = service();
        service.fetchHistoricalCandles("NSE_INDEX%7CNifty%2050");
        List<Long> ids = jdbc.queryForList("SELECT candle_id FROM upstox_historical_candle ORDER BY candle_id", Long.class);
        service.fetchHistoricalCandles("NSE_INDEX|Nifty 50");
        assertThat(rowCount()).isEqualTo(2);
        assertThat(jdbc.queryForList("SELECT candle_id FROM upstox_historical_candle ORDER BY candle_id", Long.class))
                .isEqualTo(ids);
        assertThat(jdbc.queryForList("SELECT DISTINCT instrument_key FROM upstox_historical_candle", String.class))
                .containsExactly("NSE_INDEX|Nifty 50");

        LocalDate date = LocalDate.of(2026, 12, 1);
        Long id = service.fetchDailyCandleId("NSE_INDEX%7CNifty%2050", date);
        assertThat(id).isNotNull().isIn(ids);
        assertThat(service.fetchDailyCandleId("NSE_INDEX|Nifty 50", date)).isEqualTo(id);
        assertThat(service.fetchDailyCandleId(date)).isNotEqualTo(id);
        assertThat(rowCount()).isEqualTo(4);
    }

    @Test
    void instrumentsUnitsAndIntervalsHaveIndependentCandles() {
        service().fetchHistoricalCandles();
        service("NSE_INDEX|Nifty 50", "days", 1).fetchHistoricalCandles();
        service("BSE_INDEX|SENSEX", "minutes", 1).fetchHistoricalCandles();
        service("BSE_INDEX|SENSEX", "minutes", 5).fetchHistoricalCandles();
        service("BSE_INDEX|SENSEX", "hours", 1).fetchHistoricalCandles();
        assertThat(rowCount()).isEqualTo(10);
    }

    @Test
    void preservesDecimalPrecisionLargeIntegerCountsAndIntradayTimestamps() {
        responseJson.set("""
                {"status":"success","data":{"candles":[
                  ["2026-12-02T09:15:00+05:30",84897.123456789012345,85000,84000,84500,9007199254740993,25],
                  ["2026-12-02T09:16:00+05:30",84500,85000,84000,84600,1,26]
                ]}}
                """);
        service("BSE_INDEX|SENSEX", "minutes", 1).fetchHistoricalCandles();
        assertThat(rowCount()).isEqualTo(2);
        jdbc.query("SELECT * FROM upstox_historical_candle ORDER BY candle_time LIMIT 1", (row, index) -> {
            assertThat(row.getBigDecimal("open_price")).isEqualByComparingTo("84897.123456789012345");
            assertThat(row.getLong("volume")).isEqualTo(9007199254740993L);
            assertThat(row.getLong("open_interest")).isEqualTo(25L);
            assertThat(row.getObject("candle_time", OffsetDateTime.class).toInstant())
                    .isEqualTo(Instant.parse("2026-12-02T03:45:00Z"));
            return row.getLong("volume");
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "[\"invalid timestamp\",84897.32,84982.23,84231.87,84483.08,0,0]",
            "[\"2026-12-01T00:00:00+05:30\",null,84982.23,84231.87,84483.08,0,0]",
            "[\"2026-12-01T00:00:00+05:30\",\"84897.32\",84982.23,84231.87,84483.08,0,0]",
            "[\"2026-12-01T00:00:00+05:30\",84897.32,84982.23,84231.87,84483.08,1.5,0]",
            "[\"2026-12-01T00:00:00+05:30\",84897.32,84982.23,84231.87,84483.08,0,-1]",
            "[\"2026-12-01T00:00:00+05:30\",84897.32,84982.23,84231.87,84483.08,0,9223372036854775808]",
            "[\"2026-12-01T00:00:00+05:30\",84897.32,84982.23,84231.87,84483.08]"
    })
    void malformedSecondCandleCannotLeaveTheFirstCandlePersisted(String malformed) {
        responseJson.set(SAMPLE.replace(
                "[\"2026-12-01T00:00:00+05:30\",84897.32,84982.23,84231.87,84483.08,0,0]", malformed));
        assertThatThrownBy(service()::fetchHistoricalCandles).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Invalid Upstox candle at index 1").hasNoCause();
        assertThat(rowCount()).isZero();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void databaseFailureRollsBackAllInsertsOrUpdatesAndAllowsRetry(boolean seeded) {
        if (seeded) service().fetchHistoricalCandles();
        jdbc.execute("""
                ALTER TABLE upstox_historical_candle ADD CONSTRAINT synthetic_failure
                CHECK (close_price <> 84483.99)
                """);
        responseJson.set(SAMPLE.replace("83630.69", "83631.25").replace("84483.08", "84483.99"));
        assertThatThrownBy(service()::fetchHistoricalCandles).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(rowCount()).isEqualTo(seeded ? 2 : 0);
        if (seeded) {
            assertThat(jdbc.queryForObject("""
                    SELECT close_price FROM upstox_historical_candle ORDER BY candle_time DESC LIMIT 1
                    """, BigDecimal.class)).isEqualByComparingTo("83630.69");
        }
        jdbc.execute("ALTER TABLE upstox_historical_candle DROP CONSTRAINT synthetic_failure");
        service().fetchHistoricalCandles();
        assertThat(rowCount()).isEqualTo(2);
    }

    @Test
    void emptySuccessfulResponseDoesNotDeletePreviouslyStoredCandles() {
        service().fetchHistoricalCandles();
        responseJson.set("{\"status\":\"success\",\"data\":{\"candles\":[]}}");
        assertThat(service().fetchHistoricalCandles().getData().getCandles()).isEmpty();
        assertThat(rowCount()).isEqualTo(2);
    }
}
