package com.trading.coin.batch.writer;

import org.springframework.batch.infrastructure.item.Chunk;
import org.springframework.batch.infrastructure.item.ItemWriter;

import com.trading.coin.batch.model.outbound.MutualFundTxnOutbound;
import com.trading.coin.service.CoinBatchFailure;
import com.trading.repository.MutualFundTxnRepository;
import com.trading.repository.market.MutualFundCandleService;
import com.trading.model.result.BenchmarkCandleIds;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

/** Saves through the owner's repository in the enclosing file transaction. */
public class CoinRecordMutualFundTxnWriter implements ItemWriter<MutualFundTxnOutbound> {

	private final MutualFundTxnRepository transactions;
    private final MutualFundCandleService candles;
    private final Map<LocalDate, BenchmarkCandleIds> candleIds = new HashMap<>();

	public CoinRecordMutualFundTxnWriter(MutualFundTxnRepository transactions, MutualFundCandleService candles) {
		this.transactions = transactions;
        this.candles = candles;
	}

	@Override
	public void write(Chunk<? extends MutualFundTxnOutbound> chunk) {
		try {
			for (MutualFundTxnOutbound item : chunk) {
                LocalDate date = item.getTxnDate().toLocalDate();
                // This writer belongs to one isolated job execution; cache nulls too.
                BenchmarkCandleIds references = candleIds.computeIfAbsent(date, candles::resolveCandleIds);
                item.setSensexCandleId(references.getSensexCandleId());
                item.setNifty50CandleId(references.getNifty50CandleId());
                item.setMutualFundTxnId(transactions.save(item).getMutualFundTxnId());
            }
		} catch (RuntimeException failure) {
			// Batch logs and persists failures; database exceptions can contain private rows.
			throw CoinBatchFailure.sanitized("WRITE", failure);
		}
	}
}
