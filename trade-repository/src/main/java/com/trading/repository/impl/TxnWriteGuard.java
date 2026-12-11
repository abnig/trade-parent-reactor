package com.trading.repository.impl;

import com.trading.model.MutualFundTxn;
import com.trading.repository.CoinUploadStateException;

final class TxnWriteGuard {
    private TxnWriteGuard() { }
    static void validateStatus(MutualFundTxn transaction) {
        if ("CANCELLED_BY_USER".equals(transaction.getStatus()))
            throw new CoinUploadStateException("Use the file undo action to cancel imported transactions.");
    }
    static void validateManual(MutualFundTxn transaction) {
        validateStatus(transaction);
        if (transaction.getSourceUploadId() != null) throw imported();
    }
    static CoinUploadStateException imported() {
        return new CoinUploadStateException("Imported transactions cannot be edited or deleted. Undo the file and reload it.");
    }
}
