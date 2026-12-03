package com.trading.repository.market;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class JdbcUpstoxHistoricalCandleRepository implements UpstoxHistoricalCandleRepository {
    private static final String UPSERT = """
            INSERT INTO upstox_historical_candle (
                instrument_key, candle_unit, candle_interval, candle_time,
                open_price, high_price, low_price, close_price, volume, open_interest
            ) VALUES (
                :instrumentKey, :unit, :interval, :time,
                :open, :high, :low, :close, :volume, :openInterest
            )
            ON CONFLICT (instrument_key, candle_unit, candle_interval, candle_time)
            DO UPDATE SET open_price = EXCLUDED.open_price,
                high_price = EXCLUDED.high_price, low_price = EXCLUDED.low_price,
                close_price = EXCLUDED.close_price, volume = EXCLUDED.volume,
                open_interest = EXCLUDED.open_interest, updated_at = CURRENT_TIMESTAMP
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public JdbcUpstoxHistoricalCandleRepository(JdbcTemplate jdbc) {
        this.jdbc = new NamedParameterJdbcTemplate(jdbc);
    }

    @Override
    @Transactional
    public void saveCandles(String instrumentKey, String unit, int interval, List<List<Object>> candles) {
        if (candles == null) throw new IllegalArgumentException("Upstox candles are required");
        if (candles.isEmpty()) return;

        // Validate the complete response before submitting any writes. Keep the SDK array shape.
        List<SqlParameterSource> rows = new ArrayList<>(candles.size());
        for (int index = 0; index < candles.size(); index++) {
            try {
                List<Object> candle = candles.get(index);
                if (candle == null || candle.size() != 7 || !(candle.get(0) instanceof String timestamp)) {
                    throw new IllegalArgumentException();
                }
                rows.add(new MapSqlParameterSource("instrumentKey", instrumentKey)
                        .addValue("unit", unit).addValue("interval", interval)
                        .addValue("time", OffsetDateTime.parse(timestamp))
                        .addValue("open", decimal(candle.get(1)))
                        .addValue("high", decimal(candle.get(2)))
                        .addValue("low", decimal(candle.get(3)))
                        .addValue("close", decimal(candle.get(4)))
                        .addValue("volume", count(candle.get(5)))
                        .addValue("openInterest", count(candle.get(6))));
            } catch (RuntimeException failure) {
                // Do not include raw provider values or parser exception messages.
                throw new IllegalArgumentException("Invalid Upstox candle at index " + index);
            }
        }
        jdbc.batchUpdate(UPSERT, rows.toArray(SqlParameterSource[]::new));
    }

    private static BigDecimal decimal(Object value) {
        if (!(value instanceof Number number)) throw new IllegalArgumentException();
        return number instanceof BigDecimal decimal ? decimal : new BigDecimal(number.toString());
    }

    private static long count(Object value) {
        long count = decimal(value).longValueExact();
        if (count < 0) throw new IllegalArgumentException();
        return count;
    }
}
