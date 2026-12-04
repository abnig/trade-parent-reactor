package com.trading.repository.market;

import java.time.LocalDate;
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

    public Long resolveCandleId(LocalDate date) {
        if (date == null) return null;
        try {
            // Suspend any Coin transaction. A candle SQL failure rolls back only this independent unit.
            return transaction.execute(status -> candles.fetchDailyCandleId(date));
        } catch (RuntimeException failure) {
            // Provider/SQL exception messages may contain credentials or private data.
            LOG.warn("Optional mutual-fund candle enrichment failed; saving without a candle reference");
            return null;
        }
    }
}
