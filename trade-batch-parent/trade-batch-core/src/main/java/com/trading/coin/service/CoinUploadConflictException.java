package com.trading.coin.service;

/** A safe conflict message for an existing Batch job instance. */
public final class CoinUploadConflictException extends IllegalStateException {
    private static final long serialVersionUID = 1L;

    public CoinUploadConflictException(String message) {
        super(message);
    }
}
