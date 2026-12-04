package com.trading.repository.market;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.core.env.MapPropertySource;

import com.squareup.okhttp.MediaType;
import com.squareup.okhttp.Protocol;
import com.squareup.okhttp.Request;
import com.squareup.okhttp.Response;
import com.squareup.okhttp.ResponseBody;
import com.upstox.api.GetHistoricalCandleResponse;

import io.swagger.client.api.HistoryV3Api;

/** Exercises the real SDK's HTTP request construction and JSON parser without network traffic. */
class UpstoxHistoricalCandleServiceTest {
    private static final String TOKEN = "synthetic-test-token";
    private static final String SAMPLE = """
            {"status":"success","data":{"candles":[
              ["2026-12-01T00:00:00+05:30",84897.32,84982.23,84231.87,84483.08,0,0]
            ]}}
            """;
    private final AtomicReference<Request> request = new AtomicReference<>();
    private final UpstoxHistoricalCandleRepository repository = mock(UpstoxHistoricalCandleRepository.class);

    private UpstoxHistoricalCandleService service(String json, int status, String token, String instrument,
            String unit, int interval, String instant) {
        HistoryV3Api api = UpstoxHistoricalCandleService.createApi(token);
        api.getApiClient().getHttpClient().interceptors().add(chain -> {
            request.set(chain.request());
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(status).message("Synthetic response")
                    .body(ResponseBody.create(MediaType.parse("application/json"), json)).build();
        });
        return new UpstoxHistoricalCandleService(token, instrument, unit, interval,
                Clock.fixed(Instant.parse(instant), ZoneOffset.UTC), api, repository);
    }

    private UpstoxHistoricalCandleService service(String json, int status) {
        return service(json, status, TOKEN, "BSE_INDEX|SENSEX", "days", 1, "2026-12-01T19:00:00Z");
    }

    @Test
    void fetchesDailyCandleForRequestedDateEvenWhenDefaultIsIntraday() {
        java.time.LocalDate date = java.time.LocalDate.of(2020, 2, 3);
        org.mockito.Mockito.when(repository.findDailyCandleId("BSE_INDEX|SENSEX", date)).thenReturn(37L);
        Long id = service(SAMPLE, 200, TOKEN, "BSE_INDEX|SENSEX", "minutes", 5,
                "2026-12-01T19:00:00Z").fetchDailyCandleId(date);
        assertThat(id).isEqualTo(37L);
        assertThat(request.get().urlString()).endsWith("/days/1/2020-02-03/2020-02-03");
        verify(repository).findDailyCandleId("BSE_INDEX|SENSEX", date);
    }

    @Test
    void sendsExpectedRequestAndReturnsSdkCandleFields() {
        GetHistoricalCandleResponse response = service(SAMPLE, 200).fetchHistoricalCandles();

        assertThat(request.get().method()).isEqualTo("GET");
        assertThat(request.get().urlString()).isEqualTo(
                "https://api.upstox.com/v3/historical-candle/BSE_INDEX%7CSENSEX/days/1/2026-12-02/2026-12-01");
        assertThat(request.get().header("Accept")).isEqualTo("application/json");
        assertThat(request.get().header("Authorization")).isEqualTo("Bearer " + TOKEN);
        assertThat(response.getStatus()).isEqualTo(GetHistoricalCandleResponse.StatusEnum.SUCCESS);
        assertThat(response.getData().getCandles()).hasSize(1);
        List<Object> candle = response.getData().getCandles().get(0);
        assertThat(candle).containsExactly("2026-12-01T00:00:00+05:30",
                new BigDecimal("84897.32"), new BigDecimal("84982.23"),
                new BigDecimal("84231.87"), new BigDecimal("84483.08"),
                BigDecimal.ZERO, BigDecimal.ZERO);
        verify(repository).saveCandles("BSE_INDEX|SENSEX", "days", 1, response.getData().getCandles());
    }

    @ParameterizedTest
    @CsvSource({
        "2026-12-31T19:00:00Z,2027-01-01,2026-12-31",
        "2024-02-29T19:00:00Z,2024-03-01,2024-02-29",
        "2026-12-01T18:00:00Z,2026-12-01,2026-11-30"
    })
    void computesCalendarDatesInIndiaAcrossBoundaries(String instant, String today, String yesterday) {
        service(SAMPLE, 200, TOKEN, "BSE_INDEX|SENSEX", "days", 1, instant).fetchHistoricalCandles();
        assertThat(request.get().urlString()).endsWith("/" + today + "/" + yesterday);
    }

    @Test
    void usesConfiguredInstrumentUnitAndInterval() {
        service(SAMPLE, 200, TOKEN, "NSE_INDEX|Nifty 50", "minutes", 3,
                "2026-12-01T19:00:00Z").fetchHistoricalCandles();
        assertThat(request.get().urlString()).contains("/NSE_INDEX%7CNifty%2050/minutes/3/");
    }

    @Test
    void preservesDecimalAndIntegerPrecisionThroughSdkDeserialization() {
        String json = SAMPLE.replace("84897.32", "84897.123456789012345")
                .replace(",0,0]", ",9007199254740993,25]");
        List<Object> candle = service(json, 200).fetchHistoricalCandles().getData().getCandles().get(0);
        assertThat(candle.get(1)).isEqualTo(new BigDecimal("84897.123456789012345"));
        assertThat(candle.get(5)).isEqualTo(new BigDecimal("9007199254740993"));
        assertThat(candle.get(6)).isEqualTo(new BigDecimal("25"));
    }

    @Test
    void emptyCandleListIsAValidResult() {
        GetHistoricalCandleResponse response = service(
                "{\"status\":\"success\",\"data\":{\"candles\":[]}}", 200).fetchHistoricalCandles();
        assertThat(response.getData().getCandles()).isEmpty();
    }

    @Test
    void missingTokenFailsBeforeAnyHttpRequest() {
        UpstoxHistoricalCandleService service = service(SAMPLE, 200, "", "BSE_INDEX|SENSEX", "days", 1,
                "2026-12-01T19:00:00Z");
        assertThatThrownBy(service::fetchHistoricalCandles)
                .hasMessage("Configure upstox.access-token or UPSTOX_ACCESS_TOKEN");
        assertThat(request.get()).isNull();
        verifyNoInteractions(repository);
    }

    @Test
    void httpFailureDoesNotExposeProviderBodyOrSdkCause() {
        assertThatThrownBy(service("private provider data", 401)::fetchHistoricalCandles)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Upstox historical candle request failed (HTTP 401)").hasNoCause();
        verifyNoInteractions(repository);
    }

    @Test
    void returnsTheExactSdkResponseWithoutDomainMapping() {
        GetHistoricalCandleResponse expected = UpstoxHistoricalCandleService.createApi(TOKEN)
                .getApiClient().getJSON().deserialize(SAMPLE, GetHistoricalCandleResponse.class);
        HistoryV3Api api = new HistoryV3Api() {
            @Override
            public GetHistoricalCandleResponse getHistoricalCandleData1(String instrumentKey, String unit,
                    Integer interval, String toDate, String fromDate) {
                return expected;
            }
        };
        UpstoxHistoricalCandleService service = new UpstoxHistoricalCandleService(
                TOKEN, "BSE_INDEX|SENSEX", "days", 1,
                Clock.fixed(Instant.parse("2026-12-01T19:00:00Z"), ZoneOffset.UTC), api, repository);
        assertThat(service.fetchHistoricalCandles()).isSameAs(expected);
    }

    @Test
    void springCreatesServiceWithDefaultSettingsWithoutRequiringCredentialsAtStartup() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(
                    new MapPropertySource("test", Map.of("upstox.access-token", "")));
            context.registerBean(UpstoxHistoricalCandleRepository.class, () -> repository);
            context.register(UpstoxHistoricalCandleService.class);
            context.refresh();
            UpstoxHistoricalCandleService service = context.getBean(UpstoxHistoricalCandleService.class);
            assertThatThrownBy(service::fetchHistoricalCandles)
                    .hasMessage("Configure upstox.access-token or UPSTOX_ACCESS_TOKEN");
        }
    }

    @Test
    void rejectsEncodedInstrumentKeysAndInvalidIntervals() {
        assertThatThrownBy(() -> service(SAMPLE, 200, TOKEN, "BSE_INDEX%7CSENSEX", "days", 1,
                "2026-12-01T19:00:00Z")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service(SAMPLE, 200, TOKEN, "BSE_INDEX|SENSEX", "days", 2,
                "2026-12-01T19:00:00Z")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service(SAMPLE, 200, TOKEN, "BSE_INDEX|SENSEX", "hours", 0,
                "2026-12-01T19:00:00Z")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void passesConfiguredInstrumentAndIntervalToPersistence() {
        GetHistoricalCandleResponse response = service(SAMPLE, 200, TOKEN, "NSE_INDEX|Nifty 50",
                "minutes", 5, "2026-12-01T19:00:00Z").fetchHistoricalCandles();
        verify(repository).saveCandles("NSE_INDEX|Nifty 50", "minutes", 5, response.getData().getCandles());
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "{}", "{\"status\":\"error\"}",
            "{\"status\":\"success\"}", "{\"status\":\"success\",\"data\":{\"candles\":null}}"})
    void incompleteOrUnsuccessfulResponsesAreNeverPersisted(String json) {
        assertThatThrownBy(service(json, 200)::fetchHistoricalCandles)
                .isInstanceOf(IllegalStateException.class).hasNoCause();
        verifyNoInteractions(repository);
    }

    @Test
    void databaseFailureIsNotReportedAsASuccessfulFetchOrAnHttpFailure() {
        DataAccessResourceFailureException failure = new DataAccessResourceFailureException("Synthetic DB outage");
        doThrow(failure).when(repository).saveCandles(anyString(), anyString(), anyInt(), anyList());
        assertThatThrownBy(service(SAMPLE, 200)::fetchHistoricalCandles).isSameAs(failure);
    }
}
