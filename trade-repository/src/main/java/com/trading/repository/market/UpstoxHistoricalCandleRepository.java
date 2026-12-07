package com.trading.repository.market;

import java.util.List;
import java.time.LocalDate;

/** Shared market data, independent of any authenticated user or broker account. */
public interface UpstoxHistoricalCandleRepository {
    /** Atomically inserts or refreshes the SDK candle arrays for one instrument and interval. */
    void saveCandles(String instrumentKey, String unit, int interval, List<List<Object>> candles);
    Long findDailyCandleId(String instrumentKey, LocalDate date);
}
