package com.trading.coin.batch.processor;

import java.time.LocalDateTime;
import java.util.List;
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

/** Filters processing orders, then resolves or creates funds for remaining records. */
public class CoinRecordProcessor implements ItemProcessor<CoinRecord, List<BaseOutbound>>, StepExecutionListener {
    private Long loggedInUser;
    private final MutualFundBrokerAccountRepository brokers;
    private final MutualFundRepository funds;

    public CoinRecordProcessor(MutualFundBrokerAccountRepository brokers, MutualFundRepository funds) {
        this.brokers = brokers;
        this.funds = funds;
    }

    @Override
    public @Nullable List<BaseOutbound> process(CoinRecord item) {
        if ("PROCESSING".equals(item.getStatus())) {
            return null;
        }

        MutualFundBrokerAccount account = brokers.findbyOwnerUserId(loggedInUser).stream()
                .filter(candidate -> Objects.equals(candidate.getAccountId(), item.getClientId()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Coin broker account not found"));
        MutualFund fund = funds.findByIsin(item.getIsin())
                .orElseGet(() -> createFund(item, account));
        if (!Objects.equals(fund.getBrokerAccountId(), account.getId())) {
            throw new IllegalArgumentException("Coin mutual fund does not belong to the matched account");
        }
        if (fund.getMutualFundId() == null) {
            throw new IllegalArgumentException("Coin mutual fund has no persistent ID");
        }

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
        return List.of(transaction);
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
        loggedInUser = stepExecution.getJobParameters().getLong("LOGGED_IN_USER");
    }
}
