package com.trading.repository.market;

import java.util.List;

/** Shared market data, independent of any authenticated user or broker account. */
public interface UpstoxHistoricalCandleRepository {
    /** Atomically inserts or refreshes the SDK candle arrays for one instrument and interval. */
    void saveCandles(String instrumentKey, String unit, int interval, List<List<Object>> candles);
}
