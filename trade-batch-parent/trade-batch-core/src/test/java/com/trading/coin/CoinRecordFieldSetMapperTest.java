package com.trading.coin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Arrays;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.batch.infrastructure.item.file.transform.DefaultFieldSet;
import org.springframework.validation.BindException;

import com.trading.coin.batch.model.inbound.CoinRecord;
import com.trading.coin.batch.reader.mapper.CoinRecordFieldSetMapper;

class CoinRecordFieldSetMapperTest {
    private static final String[] NAMES = {
            "clientId", "isin", "schemeName", "plan", "transactionMode", "settlementId", "tradeDate",
            "orderedAt", "folioNumber", "amount", "units", "nav", "status", "exchangeOrderId", "remarks", "tag"
    };
    private final CoinRecordFieldSetMapper mapper = new CoinRecordFieldSetMapper();

    @Test
    void mapsAllFieldsWithoutLosingIdentifierTextDecimalPrecisionOrMetadata() throws Exception {
        CoinRecord record = mapper.mapFieldSet(new DefaultFieldSet(values(), NAMES));
        assertThat(record.getClientId()).isEqualTo("000123");
        assertThat(record.getIsin()).isEqualTo("N/A");
        assertThat(record.getSchemeName()).isEqualTo("Example Fund");
        assertThat(record.getPlan()).isEqualTo("Direct");
        assertThat(record.getTransactionMode()).isEqualTo("BUY");
        assertThat(record.getSettlementId()).isEqualTo("000007");
        assertThat(record.getTradeDate()).isEqualTo(LocalDate.of(2024, 2, 29));
        assertThat(record.getOrderedAt()).isEqualTo(LocalTime.of(15, 55));
        assertThat(record.getFolioNumber()).isEqualTo("000001/02");
        assertThat(record.getAmount()).isEqualTo(new BigDecimal("1234567890123456.78"));
        assertThat(record.getUnits()).isEqualTo(new BigDecimal("0.12345678901234567890"));
        assertThat(record.getNav()).isEqualTo(new BigDecimal("100.500000"));
        assertThat(record.getStatus()).isEqualTo("PROCESSING");
        assertThat(record.getExchangeOrderId()).isEqualTo("000000009876543210");
        assertThat(record.getRemarks()).isEqualTo("  Keep, this text  ");
        assertThat(record.getTag()).isEqualTo("  {\"tag\": [\"example\"]}  ");
    }

    @Test
    void leavesBlankDecimalsUnknownAndPreservesBlankText() throws Exception {
        String[] fields = new String[NAMES.length];
        Arrays.fill(fields, "");
        fields[index("tradeDate")] = "01/12/2026";
        fields[index("orderedAt")] = "03:55 PM";
        fields[index("amount")] = "\t";
        fields[index("remarks")] = "  ";
        CoinRecord record = mapper.mapFieldSet(new DefaultFieldSet(fields, NAMES));
        assertThat(record.getTradeDate()).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(record.getOrderedAt()).isEqualTo(LocalTime.of(15, 55));
        assertThat(record.getAmount()).isNull();
        assertThat(record.getUnits()).isNull();
        assertThat(record.getNav()).isNull();
        assertThat(record.getClientId()).isEmpty();
        assertThat(record.getRemarks()).isEqualTo("  ");
    }

    @Test
    void permitsWhitespaceAroundTypedValuesWithoutNormalizingSourceLabels() throws Exception {
        String[] fields = values();
        fields[index("tradeDate")] = " 01/12/2026 ";
        fields[index("orderedAt")] = " 03:55 PM ";
        fields[index("amount")] = " 0.00 ";
        fields[index("units")] = " -1.25 ";
        fields[index("transactionMode")] = " unknown mode ";
        fields[index("status")] = "unrecognised status";
        CoinRecord record = mapper.mapFieldSet(new DefaultFieldSet(fields, NAMES));
        assertThat(record.getTradeDate()).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(record.getOrderedAt()).isEqualTo(LocalTime.of(15, 55));
        assertThat(record.getAmount()).isEqualTo(new BigDecimal("0.00"));
        assertThat(record.getUnits()).isEqualTo(new BigDecimal("-1.25"));
        assertThat(record.getTransactionMode()).isEqualTo(" unknown mode ");
        assertThat(record.getStatus()).isEqualTo("unrecognised status");
    }

    @ParameterizedTest
    @CsvSource({"03:55 AM,3,55", "03:55 PM,15,55", "12:00 AM,0,0", "12:00 PM,12,0", "11:59 PM,23,59"})
    void convertsTwelveHourTimesIncludingMidnightAndNoon(String value, int hour, int minute) throws Exception {
        String[] fields = values();
        fields[index("orderedAt")] = value;
        CoinRecord record = mapper.mapFieldSet(new DefaultFieldSet(fields, NAMES));
        assertThat(record.getOrderedAt()).isEqualTo(LocalTime.of(hour, minute));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t"})
    void rejectsMissingRequiredDateAndTime(String value) {
        String[] fields = values();
        fields[index("tradeDate")] = value;
        fields[index("orderedAt")] = value;
        assertThatThrownBy(() -> mapper.mapFieldSet(new DefaultFieldSet(fields, NAMES)))
                .isInstanceOfSatisfying(BindException.class, errors -> {
                    assertThat(errors.getFieldErrors()).extracting(error -> error.getField())
                            .containsExactly("tradeDate", "orderedAt");
                    assertThat(errors.getFieldErrors()).allSatisfy(error -> {
                        assertThat(error.getCode()).isEqualTo("required");
                        assertThat(error.getRejectedValue()).isNull();
                    });
                });
    }

    @ParameterizedTest
    @CsvSource({
            "tradeDate,29/02/2026", "tradeDate,31/04/2026", "tradeDate,12/31/2026",
            "tradeDate,2026-12-01", "tradeDate,2026-11-30T10:20:30",
            "orderedAt,00:55 AM", "orderedAt,13:55 PM", "orderedAt,03:60 PM",
            "orderedAt,03:55", "orderedAt,15:55:00", "orderedAt,03:55:00 PM",
            "orderedAt,03:55 XM", "orderedAt,10:20:30Z", "orderedAt,2026-11-30T10:20:30",
            "amount,12.34extra", "amount,'1,000.00'", "units,N/A", "nav,NaN", "nav,Infinity"
    })
    void rejectsMalformedTypedValuesWithoutIncludingTheSourceValue(String name, String value) {
        String[] fields = values();
        fields[index(name)] = value;
        assertThatThrownBy(() -> mapper.mapFieldSet(new DefaultFieldSet(fields, NAMES)))
                .isInstanceOfSatisfying(BindException.class, errors -> {
                    assertThat(errors.getFieldErrors()).singleElement().satisfies(error -> {
                        assertThat(error.getField()).isEqualTo(name);
                        assertThat(error.getCode()).isEqualTo("typeMismatch");
                        assertThat(error.getRejectedValue()).isNull();
                    });
                    assertThat(errors.getMessage()).doesNotContain(value);
                    assertThat(errors.getCause()).isNull();
                });
    }

    @Test
    void reportsAllMalformedTypedFieldsInTheRecord() {
        String[] fields = values();
        for (String name : new String[]{"tradeDate", "orderedAt", "amount", "units", "nav"}) {
            fields[index(name)] = "invalid-private-value";
        }
        assertThatThrownBy(() -> mapper.mapFieldSet(new DefaultFieldSet(fields, NAMES)))
                .isInstanceOfSatisfying(BindException.class, errors -> {
                    assertThat(errors.getFieldErrors()).extracting(error -> error.getField())
                            .containsExactly("tradeDate", "orderedAt", "amount", "units", "nav");
                    assertThat(errors.getMessage()).doesNotContain("invalid-private-value");
                });
    }

    private static String[] values() {
        return new String[]{"000123", "N/A", "Example Fund", "Direct", "BUY", "000007", "29/02/2024",
                "03:55 PM", "000001/02", "1234567890123456.78", "0.12345678901234567890",
                "100.500000", "PROCESSING", "000000009876543210", "  Keep, this text  ",
                "  {\"tag\": [\"example\"]}  "};
    }

    private static int index(String field) { return Arrays.asList(NAMES).indexOf(field); }
}
