package com.trading.coin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.step.StepExecution;

import com.trading.coin.batch.model.inbound.CoinRecord;
import com.trading.coin.batch.model.outbound.MutualFundTxnOutbound;
import com.trading.coin.batch.processor.CoinRecordProcessor;
import com.trading.model.MutualFund;
import com.trading.model.MutualFundBrokerAccount;
import com.trading.model.enums.TransactionType;
import com.trading.repository.MutualFundBrokerAccountRepository;
import com.trading.repository.MutualFundRepository;

class CoinRecordProcessorTest {
    private final MutualFundBrokerAccountRepository brokers = mock(MutualFundBrokerAccountRepository.class);
    private final MutualFundRepository funds = mock(MutualFundRepository.class);
    private final CoinRecordProcessor processor = new CoinRecordProcessor(brokers, funds);
    private final CoinRecord record = record();

    CoinRecordProcessorTest() {
        var parameters = new JobParametersBuilder().addLong("LOGGED_IN_USER", 42L).toJobParameters();
        var step = mock(StepExecution.class);
        when(step.getJobParameters()).thenReturn(parameters);
        processor.beforeStep(step);
        var account = new MutualFundBrokerAccount();
        account.setId(10L);
        account.setAccountId("SYNTHETIC");
        when(brokers.findbyOwnerUserId(42L)).thenReturn(List.of(account));
    }

    @Test
    void existingFundProducesOnlyALinkedTransactionWithAllSourceFacts() {
        var fund = fund(10L);
        when(funds.findByIsin("TESTISIN")).thenReturn(Optional.of(fund));
        var outputs = processor.process(record);
        assertThat(outputs).singleElement().isInstanceOfSatisfying(MutualFundTxnOutbound.class, txn -> {
            assertThat(txn.getMutualFundId()).isEqualTo(99L);
            assertThat(txn.getTransactionType()).isEqualTo(TransactionType.BUY);
            assertThat(txn.getTxnDate()).isEqualTo(LocalDateTime.of(record.getTradeDate(), record.getOrderedAt()));
            assertThat(txn.getAmount()).isEqualTo(record.getAmount());
            assertThat(txn.getUnits()).isEqualTo(record.getUnits());
            assertThat(txn.getAvgPrice()).isEqualTo(record.getNav());
            assertThat(txn.getSettlementId()).isEqualTo("001");
            assertThat(txn.getStatus()).isEqualTo("COMPLETE");
            assertThat(txn.getExchangeOrderId()).isEqualTo("002");
            assertThat(txn.getRemarks()).isEqualTo("remark");
            assertThat(txn.getTag()).isEqualTo("tag");
        });
        verify(brokers).findbyOwnerUserId(42L);
        verify(funds).findByIsin("TESTISIN");
        verifyNoMoreInteractions(brokers, funds);
    }

    @Test
    void processingRecordsAreFilteredBeforeAnyMasterLookup() {
        record.setStatus("PROCESSING");
        record.setClientId("UNKNOWN");
        record.setIsin("MISSING");
        record.setAmount(null);
        record.setUnits(null);
        record.setNav(null);

        assertThat(processor.process(record)).isNull();
        verifyNoInteractions(brokers, funds);
    }

    @Test
    void missingFundIsRejectedWithoutCreatingMasters() {
        when(funds.findByIsin("TESTISIN")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> processor.process(record))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Coin mutual fund not found");
        verify(funds).findByIsin("TESTISIN");
        verifyNoMoreInteractions(funds);
    }

    @Test
    void missingAccountIsRejectedBeforeFundLookup() {
        when(brokers.findbyOwnerUserId(42L)).thenReturn(List.of());
        assertThatThrownBy(() -> processor.process(record))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Coin broker account not found");
        verifyNoInteractions(funds);
    }

    @Test
    void aFundUnderAnotherAccountCannotBeUsed() {
        when(funds.findByIsin("TESTISIN")).thenReturn(Optional.of(fund(11L)));
        assertThatThrownBy(() -> processor.process(record))
                .hasMessage("Coin mutual fund does not belong to the matched account");
    }

    @Test
    void anUnpersistedFundCannotBeUsed() {
        var fund = fund(10L);
        fund.setMutualFundId(null);
        when(funds.findByIsin("TESTISIN")).thenReturn(Optional.of(fund));
        assertThatThrownBy(() -> processor.process(record)).hasMessage("Coin mutual fund has no persistent ID");
    }

    private static MutualFund fund(long accountId) {
        var fund = new MutualFund();
        fund.setMutualFundId(99L);
        fund.setBrokerAccountId(accountId);
        return fund;
    }

    private static CoinRecord record() {
        var record = new CoinRecord();
        record.setClientId("SYNTHETIC");
        record.setIsin("TESTISIN");
        record.setTransactionMode("BUY");
        record.setTradeDate(LocalDate.of(2026, 11, 30));
        record.setOrderedAt(LocalTime.of(10, 0));
        record.setAmount(new BigDecimal("10.00"));
        record.setUnits(BigDecimal.ONE);
        record.setNav(BigDecimal.TEN);
        record.setSettlementId("001");
        record.setStatus("COMPLETE");
        record.setExchangeOrderId("002");
        record.setRemarks("remark");
        record.setTag("tag");
        return record;
    }
}
