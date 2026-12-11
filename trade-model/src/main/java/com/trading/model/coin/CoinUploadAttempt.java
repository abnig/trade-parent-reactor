package com.trading.model.coin;

/** Stable file generation plus a compare-and-set token for one retry attempt. */
public record CoinUploadAttempt(long uploadId, long attemptNumber) { }
