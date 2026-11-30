package com.trading.coin;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.springframework.batch.infrastructure.item.ExecutionContext;
import org.springframework.core.io.ByteArrayResource;

import com.trading.coin.batch.config.CoinBatchConfiguration;

class CoinCsvReaderTest {
    @Test
    void wholeFileRetryIgnoresAnyPreviousReaderPosition() throws Exception {
        String csv = "000123,TESTISIN,Example,Direct,BUY,001,2026-11-30,10:00:00,0001,10,1,10,COMPLETE,FIRST,,\n"
                + "000123,TESTISIN,Example,Direct,BUY,002,2026-11-30,10:00:00,0001,10,1,10,COMPLETE,SECOND,,\n";
        var reader = new CoinBatchConfiguration().coinRecordFileItemReader();
        reader.setName("coin-retry");
        reader.setResource(new ByteArrayResource(csv.getBytes(StandardCharsets.UTF_8)));
        var previous = new ExecutionContext();
        previous.putInt("coin-retry.read.count", 1);
        try {
            reader.open(previous);
            assertThat(reader.read().getExchangeOrderId()).isEqualTo("FIRST");
            assertThat(reader.read().getExchangeOrderId()).isEqualTo("SECOND");
            assertThat(reader.read()).isNull();
        } finally {
            reader.close();
        }
    }

    @Test
    void configuredReaderMapsQuotedFieldsAndTrailingEmptyValues() throws Exception {
        String csv = "000123,TESTISIN,\"Example, Fund\",Direct,BUY,000007,2026-11-30,10:20:30,000001,10.50,0.5,21.00,COMPLETE,000009,\"  note, with comma  \",\"{\"\"tag\"\": [\"\"example\"\"]}\"\n"
                + "000123,TESTISIN,Example Fund,Direct,SELL,000008,2026-11-30,11:20:30,000001,10.50,0.5,21.00,COMPLETE,000010,,\n";
        var reader = new CoinBatchConfiguration().coinRecordFileItemReader();
        reader.setResource(new ByteArrayResource(csv.getBytes(StandardCharsets.UTF_8)));
        try {
            reader.open(new ExecutionContext());
            var first = reader.read();
            assertThat(first.getClientId()).isEqualTo("000123");
            assertThat(first.getSchemeName()).isEqualTo("Example, Fund");
            assertThat(first.getAmount()).isEqualByComparingTo("10.50");
            assertThat(first.getRemarks()).isEqualTo("  note, with comma  ");
            assertThat(first.getTag()).isEqualTo("{\"tag\": [\"example\"]}");
            var second = reader.read();
            assertThat(second.getTransactionMode()).isEqualTo("SELL");
            assertThat(second.getRemarks()).isEmpty();
            assertThat(second.getTag()).isEmpty();
            assertThat(reader.read()).isNull();
        } finally {
            reader.close();
        }
    }
}
