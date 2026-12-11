package com.trading.coin.batch.processor;

import java.time.LocalDateTime;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import com.trading.model.MutualFundTxn;
import com.trading.repository.MutualFundTxnRepository;
import com.trading.coin.batch.CoinImportSession;
import java.util.Objects;

import org.jspecify.annotations.Nullable;
import org.springframework.batch.core.listener.StepExecutionListener;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.batch.infrastructure.item.ItemProcessor;

import com.trading.coin.batch.model.inbound.CoinRecord;
import com.trading.coin.batch.model.outbound.BaseOutbound;
import com.trading.coin.batch.model.outbound.MutualFundTxnOutbound;
import com.trading.model.MutualFund;
import com.trading.model.MutualFundBrokerAccount;
import com.trading.coin.service.CoinBatchFailure;
import com.trading.model.enums.TransactionType;
import com.trading.repository.MutualFundBrokerAccountRepository;
import com.trading.repository.MutualFundRepository;

/** Resolves an unambiguous owner/account/ISIN/folio identity before linking a transaction. */
public class CoinRecordProcessor implements ItemProcessor<CoinRecord, List<BaseOutbound>>, StepExecutionListener {
    private Long loggedInUser;
    private final MutualFundBrokerAccountRepository brokers;
    private final MutualFundRepository funds;
    private final MutualFundTxnRepository transactions;
    private final CoinImportSession session;
    private record OrderKey(Long accountId, String orderId) { }
    private record Accepted(MutualFundTxn transaction, long rowNumber) { }
    private final Map<OrderKey, Accepted> accepted = new HashMap<>();
    private long rowNumber;

    public CoinRecordProcessor(MutualFundBrokerAccountRepository brokers, MutualFundRepository funds, MutualFundTxnRepository transactions, CoinImportSession session) {
        this.brokers = brokers;
        this.funds = funds;
        this.transactions = transactions;
        this.session = session;
    }

    @Override
    public @Nullable List<BaseOutbound> process(CoinRecord item) {
        long currentRow = ++rowNumber;
        if ("CANCELLED_BY_USER".equals(item.getStatus())) throw new IllegalArgumentException("RESERVED_TRANSACTION_STATUS");
        if ("PROCESSING".equals(item.getStatus())) {
            session.record(currentRow, item, "IGNORED_PROCESSING", null, null);
            return null;
        }

        if (!usableIdentifier(item.getClientId()) || !usableIdentifier(item.getIsin())
                || !usableIdentifier(item.getFolioNumber())) {
            throw new IllegalArgumentException("INCOMPLETE_FUND_IDENTITY");
        }
        if (!usableIdentifier(item.getExchangeOrderId())) throw new IllegalArgumentException("INCOMPLETE_ORDER_IDENTITY");
        CoinTransactionMatch.validatePrecision(item.getAmount(), 18, 2);
        CoinTransactionMatch.validatePrecision(item.getUnits(), 21, 6);
        CoinTransactionMatch.validatePrecision(item.getNav(), 21, 6);
        MutualFundBrokerAccount account = resolveAccount(item.getClientId());
        MutualFund fund = resolveFund(item, account);
        validateResolvedFund(fund, item, account);

        MutualFundTxnOutbound transaction = new MutualFundTxnOutbound();
        transaction.setMutualFundId(fund.getMutualFundId());
        transaction.setTransactionType(TransactionType.valueOf(item.getTransactionMode()));
        transaction.setSettlementId(item.getSettlementId());
        transaction.setTxnDate(LocalDateTime.of(item.getTradeDate(), item.getOrderedAt()));
        transaction.setAmount(item.getAmount());
        transaction.setUnits(item.getUnits());
        transaction.setAvgPrice(item.getNav());
        transaction.setStatus(item.getStatus());
        transaction.setExchangeOrderId(item.getExchangeOrderId());
        transaction.setRemarks(item.getRemarks());
        transaction.setTag(item.getTag());
        OrderKey key = new OrderKey(account.getId(), item.getExchangeOrderId());
        Accepted pending = accepted.get(key);
        if (pending != null) {
            if (!CoinTransactionMatch.exact(pending.transaction(), transaction)) throw new IllegalArgumentException("ORDER_DETAILS_CONFLICT");
            session.record(currentRow, item, "DUPLICATE_SKIPPED", pending.transaction(), pending.rowNumber());
            return null;
        }
        List<MutualFundTxn> existing;
        try {
            existing = transactions.findActiveByAccountAndOrderId(account.getId(), item.getExchangeOrderId());
        } catch (RuntimeException failure) {
            throw CoinBatchFailure.sanitized("TRANSACTION_LOOKUP", failure);
        }
        if (!existing.isEmpty()) {
            if (existing.stream().anyMatch(candidate -> !CoinTransactionMatch.exact(candidate, transaction)))
                throw new IllegalArgumentException("ORDER_DETAILS_CONFLICT");
            MutualFundTxn first = existing.stream().min(java.util.Comparator.comparing(MutualFundTxn::getMutualFundTxnId)).orElseThrow();
            session.record(currentRow, item, "DUPLICATE_SKIPPED", first, null);
            return null;
        }
        transaction.setSourceUploadId(session.uploadId());
        accepted.put(key, new Accepted(transaction, currentRow));
        session.record(currentRow, item, "POSTED", transaction, null);
        return List.of(transaction);
    }

    private MutualFundBrokerAccount resolveAccount(String clientId) {
        List<MutualFundBrokerAccount> ownedAccounts;
        try {
            ownedAccounts = brokers.findbyOwnerUserId(loggedInUser);
        } catch (RuntimeException failure) {
            throw CoinBatchFailure.sanitized("ACCOUNT_LOOKUP", failure);
        }
        List<MutualFundBrokerAccount> matches = ownedAccounts.stream()
                .filter(candidate -> Objects.equals(candidate.getAccountId(), clientId)).toList();
        if (matches.isEmpty()) throw new IllegalArgumentException("ACCOUNT_NOT_FOUND");
        if (matches.size() > 1) throw new IllegalArgumentException("AMBIGUOUS_ACCOUNT");
        MutualFundBrokerAccount account = matches.getFirst();
        if (account.getId() == null) throw new IllegalArgumentException("INCOMPLETE_ACCOUNT_IDENTITY");
        return account;
    }

    private MutualFund resolveFund(CoinRecord item, MutualFundBrokerAccount account) {
        List<MutualFund> candidates;
        try {
            candidates = funds.findByBrokerAccountIdAndIsin(account.getId(), item.getIsin());
        } catch (RuntimeException failure) {
            throw CoinBatchFailure.sanitized("FUND_LOOKUP", failure);
        }
        List<MutualFund> matches = candidates.stream()
                .filter(candidate -> Objects.equals(candidate.getFolioNumber(), item.getFolioNumber())).toList();
        if (matches.size() > 1) throw new IllegalArgumentException("AMBIGUOUS_FUND");
        if (matches.size() == 1) return matches.getFirst();
        // An incomplete legacy folio could represent this row; never guess or create its duplicate.
        if (candidates.stream().anyMatch(candidate -> !usableIdentifier(candidate.getFolioNumber()))) {
            throw new IllegalArgumentException("INCOMPLETE_FUND_IDENTITY");
        }
        return createFund(item, account);
    }

    private void validateResolvedFund(MutualFund fund, CoinRecord item, MutualFundBrokerAccount account) {
        if (fund == null || fund.getMutualFundId() == null) {
            throw new IllegalArgumentException("UNPERSISTED_FUND");
        }
        if (!Objects.equals(fund.getBrokerAccountId(), account.getId())
                || !Objects.equals(fund.getIsin(), item.getIsin())
                || !Objects.equals(fund.getFolioNumber(), item.getFolioNumber())) {
            throw new IllegalArgumentException("FUND_IDENTITY_MISMATCH");
        }
        if (fund.getPlan() != null && !fund.getPlan().isBlank()
                && item.getPlan() != null && !item.getPlan().isBlank()
                && !fund.getPlan().equals(item.getPlan())) {
            throw new IllegalArgumentException("FUND_PLAN_CONFLICT");
        }
    }

    private static boolean usableIdentifier(String value) {
        return value != null && !value.isBlank() && !"N/A".equals(value) && value.equals(value.strip());
    }

    private MutualFund createFund(CoinRecord item, MutualFundBrokerAccount account) {
        MutualFund fund = new MutualFund();
        fund.setBrokerAccountId(account.getId());
        fund.setIsin(item.getIsin());
        fund.setMutualFundName(item.getSchemeName());
        fund.setPlan(item.getPlan());
        fund.setFolioNumber(item.getFolioNumber());
        try {
            return funds.save(fund);
        } catch (RuntimeException failure) {
            throw CoinBatchFailure.sanitized("FUND_WRITE", failure);
        }
    }

    @Override
    public void beforeStep(StepExecution stepExecution) {
        accepted.clear();
        rowNumber = 0;
        session.reset();
        loggedInUser = stepExecution.getJobParameters().getLong("LOGGED_IN_USER");
    }
}
