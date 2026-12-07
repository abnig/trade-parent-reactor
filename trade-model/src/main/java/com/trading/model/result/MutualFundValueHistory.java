package com.trading.model.result;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Analytics projection retaining the valuation fields and its optional daily benchmarks. */
public record MutualFundValueHistory(
        Long valId, Long mutualFundId, BigDecimal totalValue, LocalDateTime valueAsOfDate,
        Long sensexCandleId, Long nifty50CandleId, BenchmarkPrices sensex, BenchmarkPrices nifty50) {

    public record BenchmarkPrices(LocalDate date, BigDecimal open, BigDecimal high,
            BigDecimal low, BigDecimal close) {}
}
