package com.trading.repository.impl;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.sql.DataSource;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.trading.model.coin.CoinUploadFile;
import com.trading.model.coin.CoinUploadAttempt;
import com.trading.model.coin.CoinUploadRow;
import com.trading.repository.CoinUploadRepository;
import com.trading.repository.CoinUploadStateException;
import com.trading.repository.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/** PostgreSQL file lifecycle. All decisions use the same owner transaction lock as import/undo. */
public class JdbcCoinUploadRepository implements CoinUploadRepository {
    private record StoredRow(long rowNumber, Map<String, String> source, String outcome,
            String transactionId, Long duplicateOfRowNumber) { }
    private static final Gson JSON = new GsonBuilder().serializeNulls().create();
    private static final String COLUMNS = "upload_id, original_filename, previous_upload_id, status, created_at, "
            + "last_attempt_at, completed_at, cancelled_at, total_rows, posted_rows, processing_rows, duplicate_rows";
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;

    public JdbcCoinUploadRepository(DataSource source) {
        jdbc = new JdbcTemplate(source);
        transactions = new TransactionTemplate(new JdbcTransactionManager(source));
    }

    private void lock(long owner) {
        if (owner <= 0 || !TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Coin lifecycle requires an owner transaction");
        // Non-blocking admission: no request can wait indefinitely behind another import.
        Boolean locked = jdbc.queryForObject("SELECT pg_try_advisory_xact_lock(hashtextextended(CAST(? AS TEXT), 0))",
                Boolean.class, "coin-upload-owner:" + owner);
        if (!Boolean.TRUE.equals(locked)) throw new CoinUploadStateException("Another Coin import or undo is in progress. Retry when it finishes.");
    }

    @Override
    public CoinUploadAttempt reserve(long owner, String filename, String sha256) {
        return transactions.execute(status -> {
            lock(owner);
            List<CoinUploadFile> active = jdbc.query("SELECT " + COLUMNS + " FROM coin_upload_file_dtls "
                    + "WHERE owner_user_id=? AND original_filename=? AND status <> 'CANCELLED_BY_USER' FOR UPDATE",
                    this::map, owner, filename);
            if (!active.isEmpty()) {
                CoinUploadFile file = active.getFirst();
                if (!"FAILED".equals(file.status())) throw new CoinUploadStateException(
                        "This filename is already loaded or requires review. Undo a completed upload before reloading.");
                jdbc.update("UPDATE coin_upload_file_dtls SET status='RESERVED', content_sha256=?, last_attempt_at=CURRENT_TIMESTAMP, attempt_number=attempt_number+1 "
                        + "WHERE upload_id=? AND owner_user_id=?", sha256, file.uploadId(), owner);
                return new CoinUploadAttempt(file.uploadId(), jdbc.queryForObject("SELECT attempt_number FROM coin_upload_file_dtls WHERE upload_id=? AND owner_user_id=?", Long.class, file.uploadId(), owner));
            }
            Long uploadId = jdbc.queryForObject("""
                    INSERT INTO coin_upload_file_dtls(owner_user_id, original_filename, content_sha256, status, previous_upload_id)
                    VALUES (?, ?, ?, 'RESERVED', (SELECT MAX(upload_id) FROM coin_upload_file_dtls
                        WHERE owner_user_id=? AND original_filename=? AND status='CANCELLED_BY_USER')) RETURNING upload_id
                    """, Long.class, owner, filename, sha256, owner, filename);
            return new CoinUploadAttempt(uploadId, 1);
        });
    }

    @Override
    public void begin(long owner, CoinUploadAttempt attempt, long instanceId, long executionId) {
        lock(owner);
        int updated = jdbc.update("""
                UPDATE coin_upload_file_dtls SET status='RUNNING', batch_job_instance_id=?, latest_job_execution_id=?
                WHERE upload_id=? AND owner_user_id=? AND status='RESERVED' AND attempt_number=?
                """, instanceId, executionId, attempt.uploadId(), owner, attempt.attemptNumber());
        if (updated != 1) throw new CoinUploadStateException("The upload is not reserved for this attempt.");
    }

    @Override
    public void complete(long owner, long uploadId, List<CoinUploadRow> rows) {
        lock(owner);
        long posted = 0;
        long processing = 0;
        Set<String> postedIds = new HashSet<>();
        for (int index = 0; index < rows.size(); index++) {
            CoinUploadRow row = rows.get(index);
            if (row.rowNumber() != index + 1 || row.source() == null) throw invalidHistory();
            switch (row.outcome()) {
                case "POSTED" -> {
                    if (row.transactionId() == null || row.duplicateOfRowNumber() != null || !postedIds.add(row.transactionId())) throw invalidHistory();
                    posted++;
                }
                case "IGNORED_PROCESSING" -> {
                    if (row.transactionId() != null || row.duplicateOfRowNumber() != null || !"PROCESSING".equals(row.source().get("status"))) throw invalidHistory();
                    processing++;
                }
                case "DUPLICATE_SKIPPED" -> {
                    if (row.transactionId() == null) throw invalidHistory();
                    if (row.duplicateOfRowNumber() != null) {
                        long original = row.duplicateOfRowNumber();
                        if (original < 1 || original >= row.rowNumber()) throw invalidHistory();
                        CoinUploadRow first = rows.get(Math.toIntExact(original - 1));
                        if (!"POSTED".equals(first.outcome()) || !row.transactionId().equals(first.transactionId())) throw invalidHistory();
                    }
                }
                default -> throw invalidHistory();
            }
        }
        String document = JSON.toJson(Map.of("version", 1, "rows", rows.stream().map(row ->
                new StoredRow(row.rowNumber(), row.source(), row.outcome(), row.transactionId(), row.duplicateOfRowNumber())).toList()));
        Long validReferences = jdbc.queryForObject("""
                SELECT COUNT(*) FROM jsonb_array_elements(CAST(? AS jsonb)->'rows') r
                JOIN mutual_fund_txn t ON t.mutual_fund_txn_id=CAST(r->>'transactionId' AS BIGINT)
                JOIN mutual_fund f ON f.mutual_fund_id=t.mutual_fund_id
                JOIN mutual_fund_broker_account b ON b.broker_account_id=f.broker_account_id
                WHERE b.owner_user_id=? AND t.status IS DISTINCT FROM 'CANCELLED_BY_USER'
                  AND (r->>'outcome'='DUPLICATE_SKIPPED' OR (r->>'outcome'='POSTED' AND t.source_upload_id=?))
                """, Long.class, document, owner, uploadId);
        Long actualPosted = jdbc.queryForObject("SELECT COUNT(*) FROM mutual_fund_txn WHERE source_upload_id=?", Long.class, uploadId);
        if (validReferences != rows.size() - processing || actualPosted != posted) throw invalidHistory();
        int updated = jdbc.update("""
                UPDATE coin_upload_file_dtls SET status='COMPLETED', completed_at=CURRENT_TIMESTAMP,
                    total_rows=?, posted_rows=?, processing_rows=?, duplicate_rows=?, row_details=CAST(? AS jsonb)
                WHERE upload_id=? AND owner_user_id=? AND status='RUNNING'
                """, rows.size(), posted, processing, rows.size() - posted - processing, document, uploadId, owner);
        if (updated != 1) throw invalidHistory();
    }

    private CoinUploadStateException invalidHistory() { return new CoinUploadStateException("Upload history requires reconciliation."); }

    @Override
    public void finishAttempt(long owner, CoinUploadAttempt attempt, Long instanceId, Long executionId, boolean rollbackConfirmed) {
        transactions.executeWithoutResult(status -> {
            // Conditional bookkeeping needs only the file row lock. It never changes financial data.
            // A late result cannot overwrite a new retry or a committed completion.
            jdbc.execute("SET LOCAL lock_timeout = '5s'");
            jdbc.update("""
                    UPDATE coin_upload_file_dtls SET status=?, batch_job_instance_id=COALESCE(?, batch_job_instance_id),
                        latest_job_execution_id=COALESCE(?, latest_job_execution_id)
                    WHERE upload_id=? AND owner_user_id=? AND attempt_number=? AND status IN ('RESERVED','RUNNING')
                    """, rollbackConfirmed ? "FAILED" : "RECOVERY_REQUIRED", instanceId, executionId,
                    attempt.uploadId(), owner, attempt.attemptNumber());
        });
    }

    @Override
    public CoinUploadFile undo(long owner, long uploadId) {
        return transactions.execute(status -> {
            lock(owner);
            CoinUploadFile file = jdbc.queryForObject("SELECT " + COLUMNS + " FROM coin_upload_file_dtls WHERE owner_user_id=? AND upload_id=? FOR UPDATE",
                    this::map, owner, uploadId);
            if ("CANCELLED_BY_USER".equals(file.status())) return file;
            if (!file.isUndoAllowed()) throw new CoinUploadStateException("Only a completed upload with transaction history can be undone.");
            Long ownedCount = jdbc.queryForObject("""
                    SELECT COUNT(*) FROM mutual_fund_txn t JOIN mutual_fund f ON f.mutual_fund_id=t.mutual_fund_id
                    JOIN mutual_fund_broker_account b ON b.broker_account_id=f.broker_account_id
                    WHERE t.source_upload_id=? AND b.owner_user_id=? AND t.status IS DISTINCT FROM 'CANCELLED_BY_USER'
                    """, Long.class, uploadId, owner);
            if (!file.postedRows().equals(ownedCount)) throw invalidHistory();
            int updated = jdbc.update("UPDATE mutual_fund_txn SET status='CANCELLED_BY_USER', update_date=CURRENT_TIMESTAMP WHERE source_upload_id=?", uploadId);
            if (updated != file.postedRows()) throw invalidHistory();
            jdbc.update("UPDATE coin_upload_file_dtls SET status='CANCELLED_BY_USER', cancelled_at=CURRENT_TIMESTAMP, cancelled_by_user_id=? WHERE upload_id=? AND owner_user_id=?",
                    owner, uploadId, owner);
            return find(owner, uploadId);
        });
    }

    @Override public CoinUploadFile find(long owner, long uploadId) {
        return jdbc.queryForObject("SELECT " + COLUMNS + " FROM coin_upload_file_dtls WHERE owner_user_id=? AND upload_id=?", this::map, owner, uploadId);
    }
    @Override public List<CoinUploadFile> findAll(long owner, PageRequest page) {
        return jdbc.query("SELECT " + COLUMNS + " FROM coin_upload_file_dtls WHERE owner_user_id=? ORDER BY created_at DESC, upload_id DESC LIMIT ? OFFSET ?",
                this::map, owner, page.size(), page.offset());
    }
    @Override public long count(long owner) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM coin_upload_file_dtls WHERE owner_user_id=?", Long.class, owner);
    }
    private void requireDetails(long owner, long uploadId) {
        if (!find(owner, uploadId).isDetailsAvailable()) throw new CoinUploadStateException("Source row details are unavailable for this upload.");
    }
    private void validateOutcome(String outcome) {
        if (outcome != null && !Set.of("POSTED", "IGNORED_PROCESSING", "DUPLICATE_SKIPPED").contains(outcome))
            throw new IllegalArgumentException("Unknown upload row outcome");
    }
    @Override public List<CoinUploadRow> rows(long owner, long uploadId, String outcome, PageRequest page) {
        validateOutcome(outcome);
        requireDetails(owner, uploadId);
        return jdbc.query("""
                SELECT r.value::text AS detail, t.status AS transaction_status
                FROM coin_upload_file_dtls u CROSS JOIN LATERAL jsonb_array_elements(u.row_details->'rows') WITH ORDINALITY r(value, ordinal)
                LEFT JOIN mutual_fund_txn t ON t.mutual_fund_txn_id=CAST(r.value->>'transactionId' AS BIGINT)
                  AND t.mutual_fund_id IN (SELECT f.mutual_fund_id FROM mutual_fund f JOIN mutual_fund_broker_account b
                      ON b.broker_account_id=f.broker_account_id WHERE b.owner_user_id=?)
                WHERE u.owner_user_id=? AND u.upload_id=? AND (CAST(? AS TEXT) IS NULL OR r.value->>'outcome'=?)
                ORDER BY r.ordinal LIMIT ? OFFSET ?
                """, (rs, number) -> {
                    CoinUploadRow row = JSON.fromJson(rs.getString("detail"), CoinUploadRow.class);
                    return new CoinUploadRow(row.rowNumber(), row.source(), row.outcome(), row.transactionId(), row.duplicateOfRowNumber(), rs.getString("transaction_status"));
                }, owner, owner, uploadId, outcome, outcome, page.size(), page.offset());
    }
    @Override public long countRows(long owner, long uploadId, String outcome) {
        validateOutcome(outcome);
        requireDetails(owner, uploadId);
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM coin_upload_file_dtls u CROSS JOIN LATERAL jsonb_array_elements(u.row_details->'rows') r
                WHERE u.owner_user_id=? AND u.upload_id=? AND (CAST(? AS TEXT) IS NULL OR r->>'outcome'=?)
                """, Long.class, owner, uploadId, outcome, outcome);
    }

    private CoinUploadFile map(ResultSet rs, int row) throws SQLException {
        return new CoinUploadFile(rs.getLong("upload_id"), rs.getString("original_filename"), rs.getObject("previous_upload_id", Long.class),
                rs.getString("status"), rs.getString("created_at"), rs.getString("last_attempt_at"), rs.getString("completed_at"), rs.getString("cancelled_at"),
                rs.getObject("total_rows", Long.class), rs.getObject("posted_rows", Long.class), rs.getObject("processing_rows", Long.class), rs.getObject("duplicate_rows", Long.class));
    }
}
