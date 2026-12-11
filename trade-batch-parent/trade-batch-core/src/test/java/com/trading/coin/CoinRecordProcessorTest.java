package com.trading.coin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.job.parameters.JobParameters;
import com.trading.coin.batch.model.outbound.BaseOutbound;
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
    private final com.trading.repository.MutualFundTxnRepository transactions = mock(com.trading.repository.MutualFundTxnRepository.class);
    private final com.trading.coin.batch.CoinImportSession session = mock(com.trading.coin.batch.CoinImportSession.class);
    private final CoinRecordProcessor processor = new CoinRecordProcessor(brokers, funds, transactions, session);
    private final CoinRecord record = record();

    CoinRecordProcessorTest() {
        JobParameters parameters = new JobParametersBuilder().addLong("LOGGED_IN_USER", 42L).toJobParameters();
        StepExecution step = mock(StepExecution.class);
        when(step.getJobParameters()).thenReturn(parameters);
        processor.beforeStep(step);
        MutualFundBrokerAccount account = new MutualFundBrokerAccount();
        account.setId(10L);
        account.setAccountId("SYNTHETIC");
        when(brokers.findbyOwnerUserId(42L)).thenReturn(List.of(account));
    }

    @Test
    void duplicateBeforeWriterFlushIsFilteredAndKeepsOriginalRowReference() {
        when(funds.findByBrokerAccountIdAndIsin(10L, "TESTISIN")).thenReturn(List.of(fund(10L)));
        MutualFundTxnOutbound first = (MutualFundTxnOutbound) processor.process(record).getFirst();
        record.setAmount(new BigDecimal("10.0000"));
        first.setAmount(new BigDecimal("10.00"));
        assertThat(processor.process(record)).isNull();
        verify(transactions).findActiveByAccountAndOrderId(10L, "002");
        verify(session).record(2L, record, "DUPLICATE_SKIPPED", first, 1L);
    }

    @Test
    void exactOldTransactionIsFilteredButChangedDetailsFail() {
        when(funds.findByBrokerAccountIdAndIsin(10L, "TESTISIN")).thenReturn(List.of(fund(10L)));
        MutualFundTxnOutbound old = (MutualFundTxnOutbound) processor.process(record).getFirst();
        old.setMutualFundTxnId(700L);
        StepExecution step = mock(StepExecution.class);
        when(step.getJobParameters()).thenReturn(new JobParametersBuilder().addLong("LOGGED_IN_USER", 42L).toJobParameters());
        processor.beforeStep(step);
        when(transactions.findActiveByAccountAndOrderId(10L, "002")).thenReturn(List.of(old));
        assertThat(processor.process(record)).isNull();
        verify(session).record(1L, record, "DUPLICATE_SKIPPED", old, null);
        record.setRemarks("changed details");
        assertThatThrownBy(() -> processor.process(record)).hasMessage("ORDER_DETAILS_CONFLICT");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "N/A", " 002", "002 "})
    void unusableOrderIdentityFailsBeforeFundCreation(String orderId) {
        record.setExchangeOrderId(orderId);
        assertThatThrownBy(() -> processor.process(record)).hasMessage("INCOMPLETE_ORDER_IDENTITY");
        verifyNoInteractions(funds, transactions);
    }

    @Test
    void rejectsValuesThatDatabaseWouldRoundAndReservedCancellationStatus() {
        record.setAmount(new BigDecimal("10.001"));
        assertThatThrownBy(() -> processor.process(record)).hasMessage("INVALID_TRANSACTION_PRECISION");
        record.setStatus("CANCELLED_BY_USER");
        assertThatThrownBy(() -> processor.process(record)).hasMessage("RESERVED_TRANSACTION_STATUS");
        verifyNoInteractions(funds, transactions);
    }

    @Test
    void existingFundProducesOnlyALinkedTransactionWithAllSourceFacts() {
        MutualFund fund = fund(10L);
        when(funds.findByBrokerAccountIdAndIsin(10L, "TESTISIN")).thenReturn(List.of(fund));
        List<BaseOutbound> outputs = processor.process(record);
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
        verify(funds).findByBrokerAccountIdAndIsin(10L, "TESTISIN");
        verifyNoMoreInteractions(brokers, funds);
    }

    @Test
    void processingRecordsAreFilteredBeforeAnyMasterLookup() {
        record.setStatus("PROCESSING");
        record.setClientId(null);
        record.setIsin("N/A");
        record.setFolioNumber(" ");
        record.setAmount(null);
        record.setUnits(null);
        record.setNav(null);

        assertThat(processor.process(record)).isNull();
        verifyNoInteractions(brokers, funds);
    }

    @Test
    void missingFundIsSavedFromBrokerageFactsAndItsReturnedIdLinksTheTransaction() {
        when(funds.findByBrokerAccountIdAndIsin(10L, "TESTISIN")).thenReturn(List.of());
        when(funds.save(any(MutualFund.class))).thenAnswer(call -> {
            MutualFund created = call.getArgument(0);
            assertThat(created.getBrokerAccountId()).isEqualTo(10L);
            assertThat(created.getIsin()).isEqualTo("TESTISIN");
            assertThat(created.getMutualFundName()).isEqualTo("Brokerage scheme");
            assertThat(created.getPlan()).isEqualTo("Direct");
            assertThat(created.getFolioNumber()).isEqualTo("000123");
            return fund(10L);
        });
        assertThat(processor.process(record)).singleElement()
                .isInstanceOfSatisfying(MutualFundTxnOutbound.class,
                        txn -> assertThat(txn.getMutualFundId()).isEqualTo(99L));
        verify(funds).save(any(MutualFund.class));
    }

    @Test
    void fundSaveFailureDoesNotExposeDatabaseDetails() {
        when(funds.findByBrokerAccountIdAndIsin(10L, "TESTISIN")).thenReturn(List.of());
        when(funds.save(any(MutualFund.class))).thenThrow(new IllegalStateException("private row"));
        assertThatThrownBy(() -> processor.process(record))
                .hasMessage("COIN_FUND_WRITE_FAILED: DATABASE_OR_INPUT_FAILURE").hasNoCause();
    }

    @Test
    void missingAccountIsRejectedBeforeFundLookup() {
        when(brokers.findbyOwnerUserId(42L)).thenReturn(List.of());
        assertThatThrownBy(() -> processor.process(record))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("ACCOUNT_NOT_FOUND");
        verifyNoInteractions(funds);
    }

    @Test
    void aFundUnderAnotherAccountCannotBeUsed() {
        when(funds.findByBrokerAccountIdAndIsin(10L, "TESTISIN")).thenReturn(List.of(fund(11L)));
        assertThatThrownBy(() -> processor.process(record))
                .hasMessage("FUND_IDENTITY_MISMATCH");
    }

    @Test
    void anUnpersistedFundCannotBeUsed() {
        MutualFund fund = fund(10L);
        fund.setMutualFundId(null);
        when(funds.findByBrokerAccountIdAndIsin(10L, "TESTISIN")).thenReturn(List.of(fund));
        assertThatThrownBy(() -> processor.process(record)).hasMessage("UNPERSISTED_FUND");
    }

    @Test
    void folioMatchDoesNotSelectTheFirstIsinCandidateOrUseSchemeName() {
        MutualFund first = fund(10L);
        first.setMutualFundId(98L);
        first.setFolioNumber("123");
        MutualFund exact = fund(10L);
        exact.setMutualFundName("An older display name");
        when(funds.findByBrokerAccountIdAndIsin(10L, "TESTISIN")).thenReturn(List.of(first, exact));
        assertLinkedFund(99L);
        verify(funds, never()).save(any());
        assertThat(exact.getMutualFundName()).isEqualTo("An older display name");
    }

    @Test
    void differingCompleteFoliosAllowCreatingTheSourceFolio() {
        MutualFund existing = fund(10L);
        existing.setFolioNumber("123");
        when(funds.findByBrokerAccountIdAndIsin(10L, "TESTISIN")).thenReturn(List.of(existing));
        when(funds.save(any())).thenReturn(fund(10L));
        assertLinkedFund(99L);
        verify(funds).save(any());
        assertThat(existing.getFolioNumber()).isEqualTo("123");
    }

    @Test
    void secondAccountIsPassedToTheRepositoryForTheSameIsin() {
        MutualFundBrokerAccount other = new MutualFundBrokerAccount();
        other.setId(11L);
        other.setAccountId("SECOND");
        MutualFundBrokerAccount first = new MutualFundBrokerAccount();
        first.setId(10L);
        first.setAccountId("SYNTHETIC");
        when(brokers.findbyOwnerUserId(42L)).thenReturn(List.of(first, other));
        record.setClientId("SECOND");
        when(funds.findByBrokerAccountIdAndIsin(11L, "TESTISIN")).thenReturn(List.of(fund(11L)));
        assertLinkedFund(99L);
        verify(funds).findByBrokerAccountIdAndIsin(11L, "TESTISIN");
        verifyNoMoreInteractions(funds);
    }

    @Test
    void ambiguousAccountsFailBeforeFundLookup() {
        MutualFundBrokerAccount first = new MutualFundBrokerAccount();
        first.setId(10L);
        first.setAccountId("SYNTHETIC");
        MutualFundBrokerAccount second = new MutualFundBrokerAccount();
        second.setId(11L);
        second.setAccountId("SYNTHETIC");
        when(brokers.findbyOwnerUserId(42L)).thenReturn(List.of(first, second));
        assertThatThrownBy(() -> processor.process(record)).hasMessage("AMBIGUOUS_ACCOUNT").hasNoCause();
        verifyNoInteractions(funds);
    }

    @Test
    void accountWithoutPersistentIdFailsBeforeFundLookup() {
        MutualFundBrokerAccount account = new MutualFundBrokerAccount();
        account.setAccountId("SYNTHETIC");
        when(brokers.findbyOwnerUserId(42L)).thenReturn(List.of(account));
        assertThatThrownBy(() -> processor.process(record)).hasMessage("INCOMPLETE_ACCOUNT_IDENTITY");
        verifyNoInteractions(funds);
    }

    @Test
    void duplicateExactIdentitiesCannotBeDisambiguatedUsingPlan() {
        MutualFund second = fund(10L);
        second.setMutualFundId(100L);
        second.setPlan("Regular");
        when(funds.findByBrokerAccountIdAndIsin(10L, "TESTISIN")).thenReturn(List.of(fund(10L), second));
        assertThatThrownBy(() -> processor.process(record)).hasMessage("AMBIGUOUS_FUND").hasNoCause();
        verify(funds, never()).save(any());
    }

    @ParameterizedTest
    @MethodSource("invalidSourceIdentities")
    void incompleteSourceIdentityFailsBeforeMasterLookups(BiConsumer<CoinRecord, String> field, String value) {
        field.accept(record, value);
        assertThatThrownBy(() -> processor.process(record)).hasMessage("INCOMPLETE_FUND_IDENTITY").hasNoCause();
        verifyNoInteractions(brokers, funds);
    }

    private static Stream<Arguments> invalidSourceIdentities() {
        List<BiConsumer<CoinRecord, String>> fields = List.of(
                CoinRecord::setClientId, CoinRecord::setIsin, CoinRecord::setFolioNumber);
        return fields.stream().flatMap(field -> Stream.of(null, "", " ", "N/A", " padded", "padded ", "\tvalue")
                .map(value -> Arguments.of(field, value)));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "N/A", " 000123"})
    void incompleteLegacyFolioBlocksCreationButNotAnExactCompleteMatch(String folio) {
        MutualFund legacy = fund(10L);
        legacy.setFolioNumber(folio);
        when(funds.findByBrokerAccountIdAndIsin(10L, "TESTISIN")).thenReturn(List.of(legacy));
        assertThatThrownBy(() -> processor.process(record)).hasMessage("INCOMPLETE_FUND_IDENTITY");
        verify(funds, never()).save(any());
        when(funds.findByBrokerAccountIdAndIsin(10L, "TESTISIN")).thenReturn(List.of(legacy, fund(10L)));
        assertLinkedFund(99L);
        verify(funds, never()).save(any());
        assertThat(legacy.getFolioNumber()).isEqualTo(folio);
    }

    @Test
    void conflictingPlanFailsWithoutCreatingOrUpdatingAFund() {
        MutualFund fund = fund(10L);
        fund.setPlan("Regular");
        when(funds.findByBrokerAccountIdAndIsin(10L, "TESTISIN")).thenReturn(List.of(fund));
        assertThatThrownBy(() -> processor.process(record)).hasMessage("FUND_PLAN_CONFLICT");
        verify(funds, never()).save(any());
        verify(funds, never()).update(any());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" "})
    void missingPlanOnEitherSideDoesNotOverwriteAnExactMatch(String plan) {
        MutualFund fund = fund(10L);
        fund.setPlan(plan);
        when(funds.findByBrokerAccountIdAndIsin(10L, "TESTISIN")).thenReturn(List.of(fund));
        assertLinkedFund(99L);
        assertThat(fund.getPlan()).isEqualTo(plan);
        fund.setPlan("Direct");
        record.setPlan(plan);
        record.setExchangeOrderId("different-order");
        assertLinkedFund(99L);
        assertThat(fund.getPlan()).isEqualTo("Direct");
        verify(funds, never()).save(any());
        verify(funds, never()).update(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"account", "isin", "folio", "id", "plan", "null"})
    void newlySavedFundMustStillMatchTheCompleteSourceIdentity(String mismatch) {
        MutualFund saved = fund(10L);
        switch (mismatch) {
            case "account" -> saved.setBrokerAccountId(11L);
            case "isin" -> saved.setIsin("OTHER");
            case "folio" -> saved.setFolioNumber("123");
            case "id" -> saved.setMutualFundId(null);
            case "plan" -> saved.setPlan("Regular");
            default -> saved = null;
        }
        when(funds.save(any())).thenReturn(saved);
        String error = switch (mismatch) {
            case "null", "id" -> "UNPERSISTED_FUND";
            case "plan" -> "FUND_PLAN_CONFLICT";
            default -> "FUND_IDENTITY_MISMATCH";
        };
        assertThatThrownBy(() -> processor.process(record)).hasMessage(error).hasNoCause();
    }

    @Test
    void lookupFailuresDoNotExposePrivateDatabaseDetails() {
        when(funds.findByBrokerAccountIdAndIsin(10L, "TESTISIN"))
                .thenThrow(new IllegalStateException("private row"));
        assertThatThrownBy(() -> processor.process(record))
                .hasMessage("COIN_FUND_LOOKUP_FAILED: DATABASE_OR_INPUT_FAILURE").hasNoCause();
        when(brokers.findbyOwnerUserId(42L)).thenThrow(new IllegalStateException("private account"));
        assertThatThrownBy(() -> processor.process(record))
                .hasMessage("COIN_ACCOUNT_LOOKUP_FAILED: DATABASE_OR_INPUT_FAILURE").hasNoCause();
    }

    private void assertLinkedFund(long id) {
        assertThat(processor.process(record)).singleElement().isInstanceOfSatisfying(MutualFundTxnOutbound.class,
                transaction -> assertThat(transaction.getMutualFundId()).isEqualTo(id));
    }

    private static MutualFund fund(long accountId) {
        MutualFund fund = new MutualFund();
        fund.setMutualFundId(99L);
        fund.setBrokerAccountId(accountId);
        fund.setIsin("TESTISIN");
        fund.setFolioNumber("000123");
        fund.setPlan("Direct");
        return fund;
    }

    private static CoinRecord record() {
        CoinRecord record = new CoinRecord();
        record.setClientId("SYNTHETIC");
        record.setIsin("TESTISIN");
        record.setSchemeName("Brokerage scheme");
        record.setPlan("Direct");
        record.setFolioNumber("000123");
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
