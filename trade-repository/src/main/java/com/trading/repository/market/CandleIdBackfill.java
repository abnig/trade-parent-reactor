package com.trading.repository.market;

import java.sql.Types;
import java.time.LocalDate;
import java.util.List;
import javax.sql.DataSource;
import com.trading.model.result.BenchmarkCandleIds;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Explicit administrative entry point; never registered with application startup. */
public final class CandleIdBackfill {
    private final NamedParameterJdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final MutualFundCandleService candles;

    public CandleIdBackfill(DataSource source, MutualFundCandleService candles) {
        this.jdbc = new NamedParameterJdbcTemplate(source);
        this.transaction = new TransactionTemplate(new JdbcTransactionManager(source));
        this.candles = candles;
    }

    public record Result(int dates, int unresolvedDates, int transactionsUpdated, int valuesUpdated) { }

    public Result run(LocalDate from, LocalDate to, boolean dryRun, long pauseMillis) throws InterruptedException {
        if (from != null && to != null && from.isAfter(to)) {
            throw new IllegalArgumentException("--from must not be after --to");
        }
        if (pauseMillis < 0 || pauseMillis > 60_000) {
            throw new IllegalArgumentException("--pause-ms must be between 0 and 60000");
        }
        // Fail before HTTP/writes when the required migration columns are absent.
        jdbc.queryForList("SELECT candle_id FROM upstox_historical_candle WHERE FALSE", new MapSqlParameterSource());
        MapSqlParameterSource parameters = new MapSqlParameterSource()
                .addValue("fromDate", from, Types.DATE).addValue("toDate", to, Types.DATE);
        List<LocalDate> dates = jdbc.queryForList("""
                SELECT record_date FROM (
                    SELECT CAST(txn_date AS DATE) AS record_date FROM mutual_fund_txn
                    WHERE sensex_candle_id IS NULL OR nifty50_candle_id IS NULL
                    UNION
                    SELECT CAST(value_as_of_date AS DATE) FROM mutual_fund_value
                    WHERE sensex_candle_id IS NULL OR nifty50_candle_id IS NULL
                ) pending
                WHERE (:fromDate IS NULL OR record_date >= :fromDate)
                  AND (:toDate IS NULL OR record_date <= :toDate)
                ORDER BY record_date
                """, parameters, LocalDate.class);
        System.out.printf("%s: %d distinct dates with missing candle links.%n", dryRun ? "Preview" : "Backfill", dates.size());
        if (dryRun) return new Result(dates.size(), 0, 0, 0);

        int unresolved = 0;
        int transactionsUpdated = 0;
        int valuesUpdated = 0;
        for (int index = 0; index < dates.size(); index++) {
            if (index > 0 && pauseMillis > 0) Thread.sleep(pauseMillis);
            LocalDate date = dates.get(index);
            BenchmarkCandleIds candleIds = candles.resolveCandleIds(date);
            if (candleIds.getSensexCandleId() != null || candleIds.getNifty50CandleId() != null) {
                int[] updated = transaction.execute(status -> {
                    MapSqlParameterSource bounds = new MapSqlParameterSource()
                            .addValue("sensex", candleIds.getSensexCandleId(), Types.BIGINT)
                            .addValue("nifty50", candleIds.getNifty50CandleId(), Types.BIGINT)
                            .addValue("start", date.atStartOfDay()).addValue("end", date.plusDays(1).atStartOfDay());
                    int txns = jdbc.update("""
                            UPDATE mutual_fund_txn
                            SET sensex_candle_id = COALESCE(sensex_candle_id, :sensex),
                                nifty50_candle_id = COALESCE(nifty50_candle_id, :nifty50)
                            WHERE ((sensex_candle_id IS NULL AND :sensex IS NOT NULL)
                                OR (nifty50_candle_id IS NULL AND :nifty50 IS NOT NULL))
                              AND txn_date >= :start AND txn_date < :end
                            """, bounds);
                    int values = jdbc.update("""
                            UPDATE mutual_fund_value
                            SET sensex_candle_id = COALESCE(sensex_candle_id, :sensex),
                                nifty50_candle_id = COALESCE(nifty50_candle_id, :nifty50)
                            WHERE ((sensex_candle_id IS NULL AND :sensex IS NOT NULL)
                                OR (nifty50_candle_id IS NULL AND :nifty50 IS NOT NULL))
                              AND value_as_of_date >= :start AND value_as_of_date < :end
                            """, bounds);
                    return new int[]{txns, values};
                });
                transactionsUpdated += updated[0];
                valuesUpdated += updated[1];
            }
            MapSqlParameterSource remainingBounds = new MapSqlParameterSource()
                    .addValue("start", date.atStartOfDay()).addValue("end", date.plusDays(1).atStartOfDay());
            Boolean remaining = jdbc.queryForObject("""
                    SELECT EXISTS (
                        SELECT 1 FROM mutual_fund_txn
                        WHERE (sensex_candle_id IS NULL OR nifty50_candle_id IS NULL)
                          AND txn_date >= :start AND txn_date < :end
                        UNION ALL
                        SELECT 1 FROM mutual_fund_value
                        WHERE (sensex_candle_id IS NULL OR nifty50_candle_id IS NULL)
                          AND value_as_of_date >= :start AND value_as_of_date < :end
                    )
                    """, remainingBounds, Boolean.class);
            if (Boolean.TRUE.equals(remaining)) unresolved++;
            System.out.printf("Processed %d/%d dates; updated transactions=%d, values=%d; unresolved=%d%n",
                    index + 1, dates.size(), transactionsUpdated, valuesUpdated, unresolved);
        }
        return new Result(dates.size(), unresolved, transactionsUpdated, valuesUpdated);
    }

    public static void main(String[] args) {
        try {
            LocalDate from = null;
            LocalDate to = null;
            boolean dryRun = false;
            long pauseMillis = 350;
            for (int index = 0; index < args.length; index++) {
                switch (args[index]) {
                    case "--dry-run" -> dryRun = true;
                    case "--from" -> from = LocalDate.parse(args[++index]);
                    case "--to" -> to = LocalDate.parse(args[++index]);
                    case "--pause-ms" -> pauseMillis = Long.parseLong(args[++index]);
                    default -> throw new IllegalArgumentException("Unknown argument");
                }
            }
            String url = requiredEnvironment("BACKFILL_JDBC_URL");
            if (!url.startsWith("jdbc:postgresql:")) throw new IllegalArgumentException("PostgreSQL JDBC URL required");
            DriverManagerDataSource source = new DriverManagerDataSource(url,
                    requiredEnvironment("BACKFILL_DB_USER"), requiredEnvironment("BACKFILL_DB_PASSWORD"));
            String token = dryRun ? "" : requiredEnvironment("UPSTOX_ACCESS_TOKEN");
            JdbcUpstoxHistoricalCandleRepository repository = new JdbcUpstoxHistoricalCandleRepository(new JdbcTemplate(source));
            UpstoxHistoricalCandleService service = new UpstoxHistoricalCandleService(token, UpstoxHistoricalCandleService.DEFAULT_INSTRUMENT_KEY, "days", 1, repository);
            Result result = new CandleIdBackfill(source, new MutualFundCandleService(service, source))
                    .run(from, to, dryRun, pauseMillis);
            if (result.unresolvedDates() > 0) System.exit(2);
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            System.err.println("Backfill interrupted; completed dates remain committed. Rerun to resume.");
            System.exit(1);
        } catch (RuntimeException failure) {
            // Do not echo JDBC URLs, credentials, provider responses or private SQL data.
            System.err.println("Backfill failed. Check arguments, required environment, database access and V17-V20 schema. Completed dates remain committed.");
            System.exit(1);
        }
    }

    private static String requiredEnvironment(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Required environment is missing");
        return value;
    }
}
