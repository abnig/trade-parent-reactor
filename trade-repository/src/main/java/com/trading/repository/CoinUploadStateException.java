package com.trading.repository;

/** Safe conflict text that may be returned to an authenticated client. */
public class CoinUploadStateException extends RuntimeException {
    public CoinUploadStateException(String message) { super(message); }
}
