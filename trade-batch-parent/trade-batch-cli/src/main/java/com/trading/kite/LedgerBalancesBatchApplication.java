package com.trading.kite;

import java.util.ArrayList;
import java.util.Arrays;

/** Compatibility entry point for IDE launches of the ledger pipeline. */
public class LedgerBalancesBatchApplication {
    public static void main(String[] args) {
        ArrayList<String> ledgerArguments = new ArrayList<>(Arrays.stream(args)
                .filter(argument -> !argument.startsWith("--batch.job=")).toList());
        ledgerArguments.add("--batch.job=ledger");
        TradeBatchApplication.main(ledgerArguments.toArray(String[]::new));
    }
}
