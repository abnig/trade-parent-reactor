package com.trading.model.coin;

/** File-level audit metadata. Source rows are fetched separately and never included in a file list. */
public record CoinUploadFile(long uploadId, String originalFilename, Long previousUploadId,
        String status, String createdAt, String lastAttemptAt, String completedAt,
        String cancelledAt, Long totalRows, Long postedRows, Long processingRows, Long duplicateRows) {
    public boolean isUndoAllowed() { return "COMPLETED".equals(status); }
    public boolean isDetailsAvailable() { return "COMPLETED".equals(status) || "CANCELLED_BY_USER".equals(status); }
}
