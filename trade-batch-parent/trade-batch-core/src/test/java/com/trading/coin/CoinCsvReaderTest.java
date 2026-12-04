package com.trading.coin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.batch.infrastructure.item.ExecutionContext;
import org.springframework.batch.infrastructure.item.file.FlatFileParseException;
import org.springframework.core.io.ByteArrayResource;

import com.trading.coin.batch.config.CoinBatchConfiguration;
import com.trading.coin.batch.model.inbound.CoinRecord;
import com.trading.coin.batch.reader.CoinRecordFileItemReader;

class CoinCsvReaderTest {
    private static final String HEADER = "client_id,isin,scheme_name,plan,transaction_mode,settlement_id,trade_date,ordered_at,"
            + "folio_number,amount,units,nav,status,exchange_order_id,remarks,tag\n";

    @Test
    void wholeFileRetryIgnoresAnyPreviousReaderPosition() throws Exception {
        String csv = HEADER + "000123,TESTISIN,Example,Direct,BUY,001,01/12/2026,03:55 PM,0001,10,1,10,COMPLETE,FIRST,,\n"
                + "000123,TESTISIN,Example,Direct,BUY,002,01/12/2026,03:55 PM,0001,10,1,10,COMPLETE,SECOND,,\n";
        CoinRecordFileItemReader reader = new CoinBatchConfiguration().coinRecordFileItemReader();
        reader.setName("coin-retry");
        reader.setResource(new ByteArrayResource(csv.getBytes(StandardCharsets.UTF_8)));
        ExecutionContext previous = new ExecutionContext();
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

    @ParameterizedTest
    @ValueSource(strings = {"\n", "\r\n"})
    void configuredReaderSkipsHeaderAndMapsEveryDataRow(String lineEnding) throws Exception {
        String csv = HEADER + "000123,TESTISIN,\"Example, Fund\",Direct,BUY,000007,01/12/2026,03:55 PM,000001,10.50,0.5,21.00,COMPLETE,000009,\"  note, with comma  \",\"{\"\"tag\"\": [\"\"example\"\"]}\"\n"
                + "000123,TESTISIN,Example Fund,Direct,SELL,000008,01/12/2026,12:00 AM,000001,10.50,0.5,21.00,COMPLETE,000010,,\n";
        CoinRecordFileItemReader reader = new CoinBatchConfiguration().coinRecordFileItemReader();
        reader.setResource(new ByteArrayResource(csv.replace("\n", lineEnding).getBytes(StandardCharsets.UTF_8)));
        try {
            reader.open(new ExecutionContext());
            CoinRecord first = reader.read();
            assertThat(first.getClientId()).isEqualTo("000123");
            assertThat(first.getTradeDate()).isEqualTo(LocalDate.of(2026, 12, 1));
            assertThat(first.getOrderedAt()).isEqualTo(LocalTime.of(15, 55));
            assertThat(first.getSchemeName()).isEqualTo("Example, Fund");
            assertThat(first.getAmount()).isEqualByComparingTo("10.50");
            assertThat(first.getRemarks()).isEqualTo("  note, with comma  ");
            assertThat(first.getTag()).isEqualTo("{\"tag\": [\"example\"]}");
            CoinRecord second = reader.read();
            assertThat(second.getTransactionMode()).isEqualTo("SELL");
            assertThat(second.getOrderedAt()).isEqualTo(LocalTime.MIDNIGHT);
            assertThat(second.getRemarks()).isEmpty();
            assertThat(second.getTag()).isEmpty();
            assertThat(reader.read()).isNull();
        } finally {
            reader.close();
        }
    }

    @Test
    void malformedFirstDataRowStillFailsAtLineTwo() {
        String csv = HEADER + "000123,TESTISIN,Example,Direct,BUY,001,invalid-date,03:55 PM,0001,10,1,10,COMPLETE,FIRST,,\n";
        CoinRecordFileItemReader reader = new CoinBatchConfiguration().coinRecordFileItemReader();
        reader.setResource(new ByteArrayResource(csv.getBytes(StandardCharsets.UTF_8)));
        try {
            reader.open(new ExecutionContext());
            assertThatThrownBy(reader::read).isInstanceOfSatisfying(FlatFileParseException.class,
                    failure -> assertThat(failure.getLineNumber()).isEqualTo(2));
        } finally {
            reader.close();
        }
    }
}
