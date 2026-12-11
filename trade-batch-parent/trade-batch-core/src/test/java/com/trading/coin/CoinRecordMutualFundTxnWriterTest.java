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
    private final com.trading.repository.market.MutualFundCandleService candles =
            mock(com.trading.repository.market.MutualFundCandleService.class, invocation -> com.trading.model.result.BenchmarkCandleIds.EMPTY);
    private final CoinRecordMutualFundTxnWriter writer = new CoinRecordMutualFundTxnWriter(transactions, candles);

    @org.junit.jupiter.api.BeforeEach
    void savesReturnAssignedTransaction() {
        when(transactions.save(org.mockito.ArgumentMatchers.any())).thenAnswer(call -> {
            com.trading.model.MutualFundTxn saved = call.getArgument(0);
            saved.setMutualFundTxnId(100L);
            return saved;
        });
    }

    private MutualFundTxnOutbound transaction() {
        MutualFundTxnOutbound item = new MutualFundTxnOutbound();
        item.setTxnDate(java.time.LocalDateTime.of(2026, 12, 1, 12, 0));
        return item;
    }

    @Test
    void stampsCandleAndCachesLookupAcrossChunksIncludingMissingDates() {
        java.time.LocalDate date = java.time.LocalDate.of(2026, 12, 1);
        when(candles.resolveCandleIds(date)).thenReturn(new com.trading.model.result.BenchmarkCandleIds(19L, 20L));
        MutualFundTxnOutbound first = transaction();
        MutualFundTxnOutbound second = transaction();
        writer.write(new Chunk<>(first));
        writer.write(new Chunk<>(second));
        org.assertj.core.api.Assertions.assertThat(first.getSensexCandleId()).isEqualTo(19L);
        org.assertj.core.api.Assertions.assertThat(second.getSensexCandleId()).isEqualTo(19L);
        org.assertj.core.api.Assertions.assertThat(first.getNifty50CandleId()).isEqualTo(20L);
        org.assertj.core.api.Assertions.assertThat(second.getNifty50CandleId()).isEqualTo(20L);
        org.mockito.Mockito.verify(candles).resolveCandleIds(date);
        first.setTxnDate(first.getTxnDate().plusDays(1));
        second.setTxnDate(second.getTxnDate().plusDays(1));
        writer.write(new Chunk<>(first, second));
        org.assertj.core.api.Assertions.assertThat(first.getSensexCandleId()).isNull();
        org.assertj.core.api.Assertions.assertThat(first.getNifty50CandleId()).isNull();
        org.mockito.Mockito.verify(candles).resolveCandleIds(date.plusDays(1));
    }

    @Test
    void savesEveryTransactionThroughTheProvidedRepositoryInOrder() {
        MutualFundTxnOutbound first = transaction();
        MutualFundTxnOutbound second = transaction();
        writer.write(new Chunk<>(first, second));
        org.mockito.InOrder order = inOrder(transactions);
        order.verify(transactions).save(first);
        order.verify(transactions).save(second);
        order.verifyNoMoreInteractions();
    }

    @Test
    void stopsOnRepositoryFailureAndRethrowsWithoutPrivateDatabaseDetails() {
        MutualFundTxnOutbound first = transaction();
        MutualFundTxnOutbound second = transaction();
        MutualFundTxnOutbound third = transaction();
        when(transactions.save(second)).thenThrow(new DataIntegrityViolationException("PRIVATE_DATABASE_ROW"));
        assertThatThrownBy(() -> writer.write(new Chunk<>(first, second, third)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("COIN_WRITE_FAILED: DATABASE_OR_INPUT_FAILURE").hasNoCause();
        org.mockito.InOrder order = inOrder(transactions);
        order.verify(transactions).save(first);
        order.verify(transactions).save(second);
        order.verifyNoMoreInteractions();
    }
}
