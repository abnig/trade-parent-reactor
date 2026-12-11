package com.trading.model.coin;

import java.util.Map;

/** IDs and source decimals are strings so browser display cannot lose precision or leading zeroes. */
public record CoinUploadRow(long rowNumber, Map<String, String> source, String outcome,
        String transactionId, Long duplicateOfRowNumber, String transactionStatus) { }
