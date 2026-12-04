package com.trading.repository.market;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import com.trading.support.PostgresTestDatabase;
import com.upstox.api.GetHistoricalCandleResponse;
import io.swagger.client.api.HistoryV3Api;

class PostgresCandleIdBackfillTest {
    private JdbcTemplate jdbc;
    private DriverManagerDataSource source;
    private String schema;
    private final List<LocalDate> requested = new ArrayList<>();
    private String missingInstrument;

    @BeforeEach
    void setup() {
        source = PostgresTestDatabase.dataSource("market_test");
        schema = "backfill_" + UUID.randomUUID().toString().replace("-", "");
        new JdbcTemplate(source).execute("CREATE SCHEMA " + schema);
        Properties properties = new Properties();
        properties.setProperty("currentSchema", schema);
        source.setConnectionProperties(properties);
        jdbc = new JdbcTemplate(source);
        ResourceDatabasePopulator scripts = new ResourceDatabasePopulator();
        for (String name : List.of("V3__application_schema.sql", "V17__upstox_historical_candles.sql",
                "V18__upstox_historical_candle_id.sql", "V19__mutual_fund_candle_references.sql")) {
            scripts.addScript(new ClassPathResource("db/migration/" + name));
        }
        scripts.execute(source);
        org.flywaydb.core.Flyway.configure().dataSource(source).locations("classpath:db/migration")
                .baselineOnMigrate(true).baselineVersion("19").target("20").load().migrate();
        jdbc.update("INSERT INTO mutual_fund_broker_account(broker_name, account_id) VALUES ('Test', '001')");
        jdbc.update("INSERT INTO mutual_fund(broker_account_id, mutual_fund_name) VALUES (1, 'Fund')");
        for (int day = 2; day <= 4; day++) {
            LocalDate date = LocalDate.of(2020, 1, day);
            jdbc.update("INSERT INTO mutual_fund_txn(mutual_fund_id, amount, txn_date) VALUES (1, 123, ?)", date.atStartOfDay());
            jdbc.update("INSERT INTO mutual_fund_value(mutual_fund_id, total_value, value_as_of_date) VALUES (1, 456, ?)", date.atTime(23, 59));
        }
        jdbc.update("INSERT INTO mutual_fund_txn(mutual_fund_id, amount, txn_date) VALUES (1, 123, '2020-01-02 12:00:00')");
    }

    @AfterEach
    void cleanup() {
        if (jdbc != null) jdbc.execute("DROP SCHEMA " + schema + " CASCADE");
    }

    private CandleIdBackfill backfill() {
        HistoryV3Api api = new HistoryV3Api() {
            @Override
            public GetHistoricalCandleResponse getHistoricalCandleData1(String instrument, String unit,
                    Integer interval, String toDate, String fromDate) {
                assertThat(instrument).isIn("BSE_INDEX|SENSEX", "NSE_INDEX|Nifty 50");
                assertThat(unit).isEqualTo("days");
                assertThat(interval).isEqualTo(1);
                assertThat(toDate).isEqualTo(fromDate);
                requested.add(LocalDate.parse(fromDate));
                String candle = fromDate.equals("2020-01-04") || instrument.equals(missingInstrument) ? "" :
                        "[\"" + fromDate + "T00:00:00+05:30\",100,101,99,100,0,0]";
                return getApiClient().getJSON().deserialize(
                        "{\"status\":\"success\",\"data\":{\"candles\":[" + candle + "]}}", GetHistoricalCandleResponse.class);
            }
        };
        UpstoxHistoricalCandleService service = new UpstoxHistoricalCandleService("synthetic-token",
                "BSE_INDEX|SENSEX", "days", 1, Clock.systemUTC(), api,
                new JdbcUpstoxHistoricalCandleRepository(jdbc));
        return new CandleIdBackfill(source, new MutualFundCandleService(service, source));
    }

    @Test
    void previewDoesNotFetchOrWriteAndHonorsInclusiveDateBounds() throws Exception {
        CandleIdBackfill.Result result = backfill().run(LocalDate.of(2020, 1, 2), LocalDate.of(2020, 1, 3), true, 0);
        assertThat(result).isEqualTo(new CandleIdBackfill.Result(2, 0, 0, 0));
        assertThat(requested).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM upstox_historical_candle", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM mutual_fund_txn WHERE sensex_candle_id IS NOT NULL", Integer.class)).isZero();
    }

    @Test
    void fetchesDistinctDatesStampsBothTablesPreservesLinksAndResumes() throws Exception {
        CandleIdBackfill runner = backfill();
        CandleIdBackfill.Result result = runner.run(null, null, false, 0);
        assertThat(result).isEqualTo(new CandleIdBackfill.Result(3, 1, 3, 2));
        assertThat(requested).containsExactly(LocalDate.of(2020, 1, 2), LocalDate.of(2020, 1, 2),
                LocalDate.of(2020, 1, 3), LocalDate.of(2020, 1, 3), LocalDate.of(2020, 1, 4), LocalDate.of(2020, 1, 4));
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM mutual_fund_txn t JOIN upstox_historical_candle c ON c.candle_id = t.sensex_candle_id
                WHERE t.txn_date::date = (c.candle_time AT TIME ZONE 'Asia/Kolkata')::date AND t.amount = 123
                """, Integer.class)).isEqualTo(3);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM mutual_fund_value v JOIN upstox_historical_candle c ON c.candle_id = v.sensex_candle_id
                WHERE v.value_as_of_date::date = (c.candle_time AT TIME ZONE 'Asia/Kolkata')::date AND v.total_value = 456
                """, Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM mutual_fund_txn WHERE nifty50_candle_id IS NOT NULL", Integer.class)).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM mutual_fund_value WHERE nifty50_candle_id IS NOT NULL", Integer.class)).isEqualTo(2);
        List<Long> ids = jdbc.queryForList("SELECT sensex_candle_id FROM mutual_fund_txn WHERE sensex_candle_id IS NOT NULL ORDER BY mutual_fund_txn_id", Long.class);
        requested.clear();
        assertThat(runner.run(null, LocalDate.of(2020, 1, 3), false, 0)).isEqualTo(new CandleIdBackfill.Result(0, 0, 0, 0));
        assertThat(requested).isEmpty();
        assertThat(jdbc.queryForList("SELECT sensex_candle_id FROM mutual_fund_txn WHERE sensex_candle_id IS NOT NULL ORDER BY mutual_fund_txn_id", Long.class)).isEqualTo(ids);
    }

    @Test
    void secondTableFailureRollsBackBothLinksAndRetryUsesSavedCandle() throws Exception {
        jdbc.execute("ALTER TABLE mutual_fund_value ADD CONSTRAINT reject_link CHECK (sensex_candle_id IS NULL)");
        CandleIdBackfill runner = backfill();
        assertThatThrownBy(() -> runner.run(null, LocalDate.of(2020, 1, 2), false, 0))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM mutual_fund_txn WHERE sensex_candle_id IS NOT NULL", Integer.class)).isZero();
        Long id = jdbc.queryForObject("SELECT candle_id FROM upstox_historical_candle WHERE instrument_key = 'BSE_INDEX|SENSEX'", Long.class);
        jdbc.execute("ALTER TABLE mutual_fund_value DROP CONSTRAINT reject_link");
        assertThat(runner.run(null, LocalDate.of(2020, 1, 2), false, 0)).isEqualTo(new CandleIdBackfill.Result(1, 0, 2, 1));
        assertThat(jdbc.queryForObject("SELECT candle_id FROM upstox_historical_candle WHERE instrument_key = 'BSE_INDEX|SENSEX'", Long.class)).isEqualTo(id);
    }

    @Test
    void rejectsInvalidRangeBeforeAnyFetch() {
        assertThatThrownBy(() -> backfill().run(LocalDate.of(2020, 1, 3), LocalDate.of(2020, 1, 2), false, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(requested).isEmpty();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"BSE_INDEX|SENSEX", "NSE_INDEX|Nifty 50"})
    void fillsPartialReferencesOnRetryWithoutReplacingTheAvailableBenchmark(String instrument) throws Exception {
        missingInstrument = instrument;
        CandleIdBackfill runner = backfill();
        LocalDate from = LocalDate.of(2020, 1, 2);
        LocalDate to = LocalDate.of(2020, 1, 3);
        assertThat(runner.run(from, to, false, 0)).isEqualTo(new CandleIdBackfill.Result(2, 2, 3, 2));
        String available = instrument.equals("BSE_INDEX|SENSEX") ? "nifty50_candle_id" : "sensex_candle_id";
        List<Long> saved = jdbc.queryForList("SELECT " + available + " FROM mutual_fund_txn WHERE "
                + available + " IS NOT NULL ORDER BY mutual_fund_txn_id", Long.class);
        assertThat(saved).hasSize(3);

        missingInstrument = null;
        assertThat(runner.run(from, to, false, 0)).isEqualTo(new CandleIdBackfill.Result(2, 0, 3, 2));
        assertThat(jdbc.queryForList("SELECT " + available + " FROM mutual_fund_txn WHERE "
                + available + " IS NOT NULL ORDER BY mutual_fund_txn_id", Long.class)).isEqualTo(saved);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM mutual_fund_txn WHERE sensex_candle_id IS NOT NULL AND nifty50_candle_id IS NOT NULL",
                Integer.class)).isEqualTo(3);
        assertThat(runner.run(from, to, false, 0)).isEqualTo(new CandleIdBackfill.Result(0, 0, 0, 0));
    }
}
