package com.trading.model.result;

/** Independent optional references to the two daily benchmark candles. */
public final class BenchmarkCandleIds {
    public static final BenchmarkCandleIds EMPTY = new BenchmarkCandleIds(null, null);

    private final Long sensexCandleId;
    private final Long nifty50CandleId;

    public BenchmarkCandleIds(Long sensexCandleId, Long nifty50CandleId) {
        this.sensexCandleId = sensexCandleId;
        this.nifty50CandleId = nifty50CandleId;
    }

    public Long getSensexCandleId() { return sensexCandleId; }
    public Long getNifty50CandleId() { return nifty50CandleId; }
}
