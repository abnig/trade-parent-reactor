package com.trading.coin;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.batch.infrastructure.item.Chunk;
import org.springframework.dao.DataIntegrityViolationException;

import com.trading.coin.batch.model.outbound.MutualFundTxnOutbound;
import com.trading.coin.batch.writer.CoinRecordMutualFundTxnWriter;
import com.trading.repository.MutualFundTxnRepository;

class CoinRecordMutualFundTxnWriterTest {
    private final MutualFundTxnRepository transactions = mock(MutualFundTxnRepository.class);
    private final CoinRecordMutualFundTxnWriter writer = new CoinRecordMutualFundTxnWriter(transactions);

    @Test
    void savesEveryTransactionThroughTheProvidedRepositoryInOrder() {
        var first = new MutualFundTxnOutbound();
        var second = new MutualFundTxnOutbound();
        writer.write(new Chunk<>(first, second));
        var order = inOrder(transactions);
        order.verify(transactions).save(first);
        order.verify(transactions).save(second);
        order.verifyNoMoreInteractions();
    }

    @Test
    void stopsOnRepositoryFailureAndRethrowsWithoutPrivateDatabaseDetails() {
        var first = new MutualFundTxnOutbound();
        var second = new MutualFundTxnOutbound();
        var third = new MutualFundTxnOutbound();
        when(transactions.save(second)).thenThrow(new DataIntegrityViolationException("PRIVATE_DATABASE_ROW"));
        assertThatThrownBy(() -> writer.write(new Chunk<>(first, second, third)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("COIN_WRITE_FAILED: DATABASE_OR_INPUT_FAILURE").hasNoCause();
        var order = inOrder(transactions);
        order.verify(transactions).save(first);
        order.verify(transactions).save(second);
        order.verifyNoMoreInteractions();
    }
}
