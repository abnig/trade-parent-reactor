package com.trading.coin.batch.writer;

import org.springframework.batch.infrastructure.item.Chunk;
import org.springframework.batch.infrastructure.item.ItemWriter;

import com.trading.coin.batch.model.outbound.MutualFundTxnOutbound;
import com.trading.coin.service.CoinBatchFailure;
import com.trading.repository.MutualFundTxnRepository;

/** Saves through the owner's repository in the enclosing file transaction. */
public class CoinRecordMutualFundTxnWriter implements ItemWriter<MutualFundTxnOutbound> {

	private final MutualFundTxnRepository transactions;

	public CoinRecordMutualFundTxnWriter(MutualFundTxnRepository transactions) {
		this.transactions = transactions;
	}

	@Override
	public void write(Chunk<? extends MutualFundTxnOutbound> chunk) {
		try {
			for (MutualFundTxnOutbound item : chunk) transactions.save(item);
		} catch (RuntimeException failure) {
			// Batch logs and persists failures; database exceptions can contain private rows.
			throw CoinBatchFailure.sanitized("WRITE", failure);
		}
	}
}
