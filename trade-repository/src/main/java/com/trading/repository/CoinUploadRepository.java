package com.trading.repository;

import java.util.List;
import com.trading.model.coin.CoinUploadFile;
import com.trading.model.coin.CoinUploadAttempt;
import com.trading.model.coin.CoinUploadRow;

public interface CoinUploadRepository {
    CoinUploadAttempt reserve(long owner, String filename, String sha256);
    void begin(long owner, CoinUploadAttempt attempt, long instanceId, long executionId);
    void complete(long owner, long uploadId, List<CoinUploadRow> rows);
    void finishAttempt(long owner, CoinUploadAttempt attempt, Long instanceId, Long executionId, boolean rollbackConfirmed);
    CoinUploadFile undo(long owner, long uploadId);
    CoinUploadFile find(long owner, long uploadId);
    List<CoinUploadFile> findAll(long owner, PageRequest page);
    long count(long owner);
    List<CoinUploadRow> rows(long owner, long uploadId, String outcome, PageRequest page);
    long countRows(long owner, long uploadId, String outcome);
}
