package com.trading.repository.market;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import java.util.Objects;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.PropertySource;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import com.google.gson.ToNumberPolicy;
import com.upstox.ApiClient;
import com.upstox.ApiException;
import com.upstox.api.GetHistoricalCandleResponse;
import com.upstox.auth.OAuth;

import io.swagger.client.api.HistoryV3Api;

/** Fetches yesterday through today and saves shared candles; does not schedule API calls. */
@Service
@PropertySource(value = "classpath:upstox.properties", ignoreResourceNotFound = true)
public class UpstoxHistoricalCandleService {
    // Supply the raw pipe: the SDK URL-encodes it exactly once.
    public static final String NIFTY_50_INSTRUMENT_KEY = "NSE_INDEX|Nifty 50";
    public static final String SENSEX_INSTRUMENT_KEY = "BSE_INDEX|SENSEX";
    public static final String DEFAULT_INSTRUMENT_KEY = NIFTY_50_INSTRUMENT_KEY;
    public static final String DEFAULT_UNIT = "days";
    public static final int DEFAULT_INTERVAL = 1;
    public static final ZoneId MARKET_ZONE = ZoneId.of("Asia/Kolkata");

    private final String accessToken;
    private final String instrumentKey;
    private final String unit;
    private final int interval;
    private final Clock clock;
    private final HistoryV3Api historyApi;
    private final UpstoxHistoricalCandleRepository candleRepository;

    @Autowired
    public UpstoxHistoricalCandleService(
            @Value("${upstox.access-token:${UPSTOX_ACCESS_TOKEN:}}") String accessToken,
            @Value("${upstox.historical.instrument-key:" + DEFAULT_INSTRUMENT_KEY + "}") String instrumentKey,
            @Value("${upstox.historical.unit:" + DEFAULT_UNIT + "}") String unit,
            @Value("${upstox.historical.interval:" + DEFAULT_INTERVAL + "}") int interval,
            UpstoxHistoricalCandleRepository candleRepository) {
        this(accessToken, instrumentKey, unit, interval, Clock.system(MARKET_ZONE), createApi(accessToken),
                candleRepository);
    }

    UpstoxHistoricalCandleService(String accessToken, String instrumentKey, String unit, int interval,
            Clock clock, HistoryV3Api historyApi, UpstoxHistoricalCandleRepository candleRepository) {
        this.instrumentKey = normalizeInstrumentKey(instrumentKey);
        int maximumInterval = switch (Objects.requireNonNull(unit, "Upstox candle unit is required")) {
            case "minutes" -> 300;
            case "hours" -> 5;
            case "days", "weeks", "months" -> 1;
            default -> throw new IllegalArgumentException("Unsupported Upstox candle unit");
        };
        if (interval < 1 || interval > maximumInterval) {
            throw new IllegalArgumentException("Unsupported Upstox candle interval for the configured unit");
        }
        this.accessToken = accessToken;
        this.unit = unit;
        this.interval = interval;
        this.clock = Objects.requireNonNull(clock).withZone(MARKET_ZONE);
        this.historyApi = Objects.requireNonNull(historyApi);
        this.candleRepository = Objects.requireNonNull(candleRepository);
    }

    static HistoryV3Api createApi(String accessToken) {
        ApiClient client = new ApiClient();
        OAuth authentication = (OAuth) client.getAuthentication("OAUTH2");
        authentication.setAccessToken(accessToken);
        // SDK 1.30 declares no auth schemes for this V3 method, so attach Bearer explicitly.
        if (accessToken != null && !accessToken.isBlank()) {
            client.addDefaultHeader("Authorization", "Bearer " + authentication.getAccessToken());
        }
        client.setConnectTimeout(10_000);
        client.setReadTimeout(30_000);
        // SDK candle values are Object: avoid Gson's default conversion to Double.
        client.getJSON().setGson(client.getJSON().getGson().newBuilder()
                .setObjectToNumberStrategy(ToNumberPolicy.BIG_DECIMAL).create());
        HistoryV3Api api = new HistoryV3Api(client);
        api.setHeadersOverrides(Map.of("Accept", "application/json"));
        return api;
    }

    public GetHistoricalCandleResponse fetchHistoricalCandles() {
        return fetchHistoricalCandles(instrumentKey);
    }

    /** Fetch and persist a raw or URL-encoded instrument key using the configured interval. */
    public GetHistoricalCandleResponse fetchHistoricalCandles(String requestedInstrumentKey) {
        String normalizedInstrumentKey = normalizeInstrumentKey(requestedInstrumentKey);
        LocalDate today = LocalDate.now(clock);
        return fetchHistoricalCandles(normalizedInstrumentKey, unit, interval, today.minusDays(1), today);
    }

    /** Fetch the configured benchmark for the exact Indian market date, always daily. */
    public Long fetchDailyCandleId(LocalDate date) {
        return fetchDailyCandleId(instrumentKey, date);
    }

    /** Fetch and resolve the exact daily candle for a raw or URL-encoded instrument key. */
    public Long fetchDailyCandleId(String requestedInstrumentKey, LocalDate date) {
        String normalizedInstrumentKey = normalizeInstrumentKey(requestedInstrumentKey);
        Objects.requireNonNull(date, "Candle date is required");
        fetchHistoricalCandles(normalizedInstrumentKey, "days", 1, date, date);
        return candleRepository.findDailyCandleId(normalizedInstrumentKey, date);
    }

    private static String normalizeInstrumentKey(String instrumentKey) {
        if (instrumentKey != null) {
            String decoded;
            try {
                // Decode a URI path, preserving literal '+' characters rather than treating them as spaces.
                decoded = StringUtils.uriDecode(instrumentKey, StandardCharsets.UTF_8);
            } catch (IllegalArgumentException failure) {
                throw new IllegalArgumentException("Invalid Upstox instrument key encoding");
            }
            int separator = decoded.indexOf('|');
            if (separator > 0 && separator == decoded.lastIndexOf('|')
                    && !decoded.substring(0, separator).isBlank()
                    && !decoded.substring(separator + 1).isBlank() && !decoded.contains("%")) {
                return decoded;
            }
        }
        throw new IllegalArgumentException("Provide a raw or URL-encoded Upstox instrument key containing a pipe");
    }

    private GetHistoricalCandleResponse fetchHistoricalCandles(String requestedInstrumentKey,
            String requestedUnit, int requestedInterval, LocalDate fromDate, LocalDate toDate) {
        if (accessToken == null || accessToken.isBlank()) {
            throw new IllegalStateException("Configure upstox.access-token or UPSTOX_ACCESS_TOKEN");
        }
        GetHistoricalCandleResponse response;
        try {
            response = historyApi.getHistoricalCandleData1(
                    requestedInstrumentKey, requestedUnit, requestedInterval, toDate.toString(), fromDate.toString());
        } catch (ApiException failure) {
            // SDK exception bodies/headers may contain private data; do not propagate them.
            throw new IllegalStateException("Upstox historical candle request failed (HTTP "
                    + failure.getCode() + ")");
        } catch (RuntimeException failure) {
            throw new IllegalStateException("Upstox historical candle request or response failed");
        }
        if (response == null || response.getStatus() != GetHistoricalCandleResponse.StatusEnum.SUCCESS
                || response.getData() == null || response.getData().getCandles() == null) {
            throw new IllegalStateException("Upstox historical candle response is incomplete or unsuccessful");
        }
        // Persist the complete response atomically (joining an enrichment transaction when present).
        candleRepository.saveCandles(requestedInstrumentKey, requestedUnit, requestedInterval,
                response.getData().getCandles());
        return response;
    }
}
