package com.trading.repository.market;

import java.time.LocalDate;
import com.trading.model.result.BenchmarkCandleIds;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import javax.sql.DataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Optional market enrichment; failures must not abort the enclosing Coin file transaction. */
@Service
public class MutualFundCandleService {
    private static final Logger LOG = LoggerFactory.getLogger(MutualFundCandleService.class);
    private final UpstoxHistoricalCandleService candles;
    private final TransactionTemplate transaction;

    public MutualFundCandleService(UpstoxHistoricalCandleService candles, DataSource dataSource) {
        this.candles = candles;
        this.transaction = new TransactionTemplate(new JdbcTransactionManager(dataSource));
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public BenchmarkCandleIds resolveCandleIds(LocalDate date) {
        if (date == null) return BenchmarkCandleIds.EMPTY;
        Long sensex = resolveCandleId(UpstoxHistoricalCandleService.SENSEX_INSTRUMENT_KEY, date);
        Long nifty50 = resolveCandleId(UpstoxHistoricalCandleService.NIFTY_50_INSTRUMENT_KEY, date);
        return new BenchmarkCandleIds(sensex, nifty50);
    }

    private Long resolveCandleId(String instrument, LocalDate date) {
        try {
            // Suspend Coin's transaction; one failed benchmark must not roll back another's candles.
            return transaction.execute(status -> candles.fetchDailyCandleId(instrument, date));
        } catch (RuntimeException failure) {
            // Provider/SQL exception messages may contain credentials or private data.
            LOG.warn("Optional mutual-fund candle enrichment failed for one instrument; continuing enrichment");
            return null;
        }
    }
}
