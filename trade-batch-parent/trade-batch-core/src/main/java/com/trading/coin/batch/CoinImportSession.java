package com.trading.coin.batch;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import com.trading.coin.batch.model.inbound.CoinRecord;
import com.trading.model.MutualFundTxn;
import com.trading.model.coin.CoinUploadRow;
import com.trading.model.coin.CoinUploadAttempt;
import com.trading.repository.CoinUploadRepository;
import org.springframework.batch.core.step.StepExecution;

/** One isolated job execution; never persisted in a Batch execution context or shared between retries. */
public class CoinImportSession {
    private record PendingRow(long number, Map<String, String> source, String outcome,
            MutualFundTxn transaction, Long originalRow) { }
    private final CoinUploadRepository uploads;
    private final long owner;
    private final CoinUploadAttempt attempt;
    private final List<PendingRow> rows = new ArrayList<>();

    public CoinImportSession(CoinUploadRepository uploads, long owner, CoinUploadAttempt attempt) {
        this.uploads = uploads;
        this.owner = owner;
        this.attempt = attempt;
    }
    public long uploadId() { return attempt.uploadId(); }
    public void reset() { rows.clear(); }
    public void begin(StepExecution step) {
        uploads.begin(owner, attempt, step.getJobExecution().getJobInstance().getId(), step.getJobExecution().getId());
    }
    public void record(long number, CoinRecord item, String outcome, MutualFundTxn transaction, Long originalRow) {
        Map<String, String> source = new LinkedHashMap<>();
        source.put("clientId", item.getClientId());
        source.put("isin", item.getIsin());
        source.put("schemeName", item.getSchemeName());
        source.put("plan", item.getPlan());
        source.put("transactionMode", item.getTransactionMode());
        source.put("settlementId", item.getSettlementId());
        source.put("tradeDate", text(item.getTradeDate()));
        source.put("orderedAt", text(item.getOrderedAt()));
        source.put("folioNumber", item.getFolioNumber());
        source.put("amount", text(item.getAmount()));
        source.put("units", text(item.getUnits()));
        source.put("nav", text(item.getNav()));
        source.put("status", item.getStatus());
        source.put("exchangeOrderId", item.getExchangeOrderId());
        source.put("remarks", item.getRemarks());
        source.put("tag", item.getTag());
        rows.add(new PendingRow(number, source, outcome, transaction, originalRow));
    }
    private static String text(Object value) { return value == null ? null : value.toString(); }
    public void complete() {
        List<CoinUploadRow> details = rows.stream().map(row -> new CoinUploadRow(row.number(), row.source(), row.outcome(),
                row.transaction() == null ? null : text(row.transaction().getMutualFundTxnId()), row.originalRow(), null)).toList();
        try {
            uploads.complete(owner, attempt.uploadId(), details);
        } catch (RuntimeException failure) {
            throw com.trading.coin.service.CoinBatchFailure.sanitized("HISTORY_WRITE", failure);
        }
    }
}
