package com.trading.repository.market;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.util.unit.DataSize;

import com.trading.coin.service.CoinTransactionUploadJobService;
import com.trading.controller.MutualFundTxnController;
import com.trading.controller.MutualFundValueController;
import com.trading.exception.GlobalExceptionHandler;
import com.trading.model.LoginAccount;
import com.trading.model.MutualFund;
import com.trading.model.MutualFundBrokerAccount;
import com.trading.model.MutualFundTxn;
import com.trading.model.MutualFundValue;
import com.trading.repository.PageRequest;
import com.trading.repository.impl.JdbcUserPortfolioRepositoryFactory;
import com.trading.repository.impl.MutualFundTxnRepositoryImpl;
import com.trading.repository.impl.MutualFundValueRepositoryImpl;
import com.trading.security.AccountPrincipal;
import com.trading.support.PostgresTestDatabase;
import com.trading.upload.ZerodhaTransactionUploadService;
import com.trading.validation.MutualFundReferenceValidator;
import com.upstox.ApiException;
import com.upstox.api.GetHistoricalCandleResponse;

import io.swagger.client.api.HistoryV3Api;

/** Real manual/CSV entry points, benchmark orchestration and SQL, with synthetic provider data. */
class PostgresBenchmarkLinkingTest {
    private static final String SENSEX = "BSE_INDEX|SENSEX";
    private static final String NIFTY50 = "NSE_INDEX|Nifty 50";
    @TempDir Path directory;
    private final List<String> requested = new ArrayList<>();
    private JdbcTemplate jdbc;
    private MockMvc mvc;
    private String schema;
    private long fundId;
    private String failedInstrument;
    private String missingInstrument;

    @BeforeEach
    void setup() {
        DriverManagerDataSource source = PostgresTestDatabase.dataSource("market_test");
        schema = "benchmark_links_" + UUID.randomUUID().toString().replace("-", "");
        new JdbcTemplate(source).execute("CREATE SCHEMA " + schema);
        Properties properties = new Properties();
        properties.setProperty("currentSchema", schema);
        source.setConnectionProperties(properties);
        jdbc = new JdbcTemplate(source);
        ResourceDatabasePopulator scripts = new ResourceDatabasePopulator();
        for (String name : List.of("V2__spring_batch_schema.sql", "V3__application_schema.sql",
                "V5__create_app_user.sql", "V6__portfolio_ownership.sql", "V9__mutual_fund_orders.sql",
                "V10__move_folio_to_mutual_fund.sql", "V11__move_order_metadata_to_transactions.sql",
                "V12__unique_broker_account_per_owner.sql", "V13__relax_mutual_fund_isin_length.sql",
                "V17__upstox_historical_candles.sql", "V18__upstox_historical_candle_id.sql",
                "V19__mutual_fund_candle_references.sql")) {
            scripts.addScript(new ClassPathResource("db/migration/" + name));
        }
        scripts.execute(source);
        org.flywaydb.core.Flyway.configure().dataSource(source).locations("classpath:db/migration")
                .baselineOnMigrate(true).baselineVersion("19").target("20").load().migrate();
        jdbc.update("INSERT INTO users(id, username, email, password) VALUES (42, 'synthetic', 'test@example.invalid', 'unused')");
        JdbcUserPortfolioRepositoryFactory repositories = new JdbcUserPortfolioRepositoryFactory(jdbc);
        MutualFundBrokerAccount account = new MutualFundBrokerAccount();
        account.setBrokerName("Zerodha");
        account.setAccountId("SYNTHETIC");
        repositories.brokers(42).save(account);
        MutualFund fund = new MutualFund();
        fund.setBrokerAccountId(account.getId());
        fund.setMutualFundName("Synthetic fund");
        fund.setIsin("TESTISIN");
        fund.setFolioNumber("0001");
        fund.setPlan("Direct");
        fundId = repositories.funds(42).save(fund).getMutualFundId();

        HistoryV3Api api = new HistoryV3Api() {
            @Override
            public GetHistoricalCandleResponse getHistoricalCandleData1(String instrument, String unit,
                    Integer interval, String toDate, String fromDate) throws ApiException {
                assertThat(instrument).isIn(SENSEX, NIFTY50);
                assertThat(unit).isEqualTo("days");
                assertThat(interval).isEqualTo(1);
                assertThat(toDate).isEqualTo(fromDate);
                requested.add(instrument + "@" + fromDate);
                if (instrument.equals(failedInstrument)) throw new ApiException(503, "Synthetic failure");
                String candle = instrument.equals(missingInstrument) ? "" :
                        "[\"" + fromDate + "T00:00:00+05:30\",100,101,99,100,0,0]";
                return getApiClient().getJSON().deserialize(
                        "{\"status\":\"success\",\"data\":{\"candles\":[" + candle + "]}}", GetHistoricalCandleResponse.class);
            }
        };
        // A different default/intraday setting must not change the two named daily references.
        UpstoxHistoricalCandleService upstox = new UpstoxHistoricalCandleService("synthetic-token",
                "NSE_INDEX|Nifty Bank", "minutes", 5, Clock.systemUTC(), api,
                new JdbcUpstoxHistoricalCandleRepository(jdbc));
        MutualFundCandleService candles = new MutualFundCandleService(upstox, source);
        ZerodhaTransactionUploadService upload = new ZerodhaTransactionUploadService(directory, DataSize.ofMegabytes(1),
                new CoinTransactionUploadJobService(source, repositories, candles));
        MutualFundReferenceValidator references = new MutualFundReferenceValidator(repositories.brokers(42), repositories.funds(42));
        mvc = MockMvcBuilders.standaloneSetup(
                new MutualFundTxnController(repositories.transactions(42), references, upload, candles),
                new MutualFundValueController(repositories.values(42), references, candles))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        AccountPrincipal principal = new AccountPrincipal(new LoginAccount(42L, "synthetic", "unused",
                true, true, true, true, Set.of("ROLE_USER")));
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities()));
    }

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
        if (jdbc != null) jdbc.execute("DROP SCHEMA " + schema + " CASCADE");
    }

    private void manualTransaction() throws Exception {
        mvc.perform(post("/api/mutual-fund-txns").contentType("application/json").content("""
                {"mutualFundId":%d,"amount":100,"units":1,"avgPrice":100,"transactionType":"BUY","txnDate":"2026-12-01"}
                """.formatted(fundId))).andExpect(status().isCreated());
    }

    private void manualValue() throws Exception {
        mvc.perform(post("/api/mutual-fund-values").contentType("application/json").content("""
                {"mutualFundId":%d,"totalValue":100,"valueAsOfDate":"2026-12-01"}
                """.formatted(fundId))).andExpect(status().isCreated());
    }

    private String csvRow(int order, String date) {
        return "SYNTHETIC,TESTISIN,Synthetic fund,Direct,BUY,001," + date
                + ",03:55 PM,0001,100,1,100,COMPLETE," + order + ",,\n";
    }

    private void upload(String rows) throws Exception {
        String header = "client_id,isin,scheme_name,plan,transaction_mode,settlement_id,trade_date,ordered_at,"
                + "folio_number,amount,units,nav,status,exchange_order_id,remarks,tag\n";
        MockMultipartFile file = new MockMultipartFile("file", "benchmarks.csv", "text/csv",
                (header + rows).getBytes(StandardCharsets.UTF_8));
        mvc.perform(multipart("/api/mutual-fund-txns/zerodha-upload").file(file)).andExpect(status().isNoContent());
    }

    private void assertLinks(String table, int count) {
        String date = table.equals("mutual_fund_txn") ? "txn_date" : "value_as_of_date";
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " t"
                + " JOIN upstox_historical_candle s ON s.candle_id = t.sensex_candle_id"
                + " JOIN upstox_historical_candle n ON n.candle_id = t.nifty50_candle_id"
                + " WHERE s.instrument_key = ? AND n.instrument_key = ?"
                + " AND (s.candle_time AT TIME ZONE 'Asia/Kolkata')::date = t." + date + "::date"
                + " AND (n.candle_time AT TIME ZONE 'Asia/Kolkata')::date = t." + date + "::date",
                Integer.class, SENSEX, NIFTY50)).isEqualTo(count);
    }

    @Test
    void manualTransactionsAndValuationsLinkBothBenchmarksAndReuseSharedRows() throws Exception {
        manualTransaction();
        manualValue();
        assertLinks("mutual_fund_txn", 1);
        assertLinks("mutual_fund_value", 1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM upstox_historical_candle", Integer.class)).isEqualTo(2);
        assertThat(requested).containsExactly(SENSEX + "@2026-12-01", NIFTY50 + "@2026-12-01",
                SENSEX + "@2026-12-01", NIFTY50 + "@2026-12-01");
    }

    @Test
    void globalRepositoriesInsertAndReadBothReferences() throws Exception {
        manualTransaction();
        manualValue();
        MutualFundTxnRepositoryImpl transactions = new MutualFundTxnRepositoryImpl(jdbc);
        MutualFundValueRepositoryImpl values = new MutualFundValueRepositoryImpl(jdbc);
        MutualFundTxn txn = transactions.findAll(new PageRequest(0, 10)).getFirst();
        MutualFundValue value = values.findAll(new PageRequest(0, 10)).getFirst();
        Long sensex = txn.getSensexCandleId();
        Long nifty50 = txn.getNifty50CandleId();
        assertThat(sensex).isNotNull().isNotEqualTo(nifty50);
        assertThat(nifty50).isNotNull();
        MutualFundTxn savedTxn = transactions.save(txn);
        MutualFundValue savedValue = values.save(value);
        assertThat(savedTxn.getSensexCandleId()).isEqualTo(sensex);
        assertThat(savedTxn.getNifty50CandleId()).isEqualTo(nifty50);
        assertThat(savedValue.getSensexCandleId()).isEqualTo(sensex);
        assertThat(savedValue.getNifty50CandleId()).isEqualTo(nifty50);
        assertLinks("mutual_fund_txn", 2);
        assertLinks("mutual_fund_value", 2);
    }

    @Test
    void csvLinksBothBenchmarksOncePerDateAcrossChunks() throws Exception {
        StringBuilder rows = new StringBuilder();
        for (int index = 1; index <= 251; index++) rows.append(csvRow(index, "01/12/2026"));
        rows.append(csvRow(252, "02/12/2026"));
        rows.append(csvRow(253, "03/12/2026").replace("COMPLETE", "PROCESSING"));
        upload(rows.toString());
        assertLinks("mutual_fund_txn", 252);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM upstox_historical_candle", Integer.class)).isEqualTo(4);
        assertThat(requested).containsExactly(SENSEX + "@2026-12-01", NIFTY50 + "@2026-12-01",
                SENSEX + "@2026-12-02", NIFTY50 + "@2026-12-02");
    }

    @ParameterizedTest
    @CsvSource({"BSE_INDEX|SENSEX,HTTP", "NSE_INDEX|Nifty 50,HTTP",
            "BSE_INDEX|SENSEX,SQL", "NSE_INDEX|Nifty 50,SQL",
            "BSE_INDEX|SENSEX,EMPTY", "NSE_INDEX|Nifty 50,EMPTY"})
    void oneUnavailableBenchmarkKeepsTheOtherLinkAndFinancialWrites(String instrument, String failure) throws Exception {
        if (failure.equals("HTTP")) failedInstrument = instrument;
        else if (failure.equals("EMPTY")) missingInstrument = instrument;
        else jdbc.execute("ALTER TABLE upstox_historical_candle ADD CONSTRAINT reject_one CHECK (instrument_key <> '" + instrument + "')");
        manualTransaction();
        manualValue();
        upload(csvRow(1, "01/12/2026") + csvRow(2, "01/12/2026"));
        String missing = instrument.equals(SENSEX) ? "sensex_candle_id" : "nifty50_candle_id";
        String available = instrument.equals(SENSEX) ? "nifty50_candle_id" : "sensex_candle_id";
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM mutual_fund_txn WHERE " + missing
                + " IS NULL AND " + available + " IS NOT NULL", Integer.class)).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM mutual_fund_value WHERE " + missing
                + " IS NULL AND " + available + " IS NOT NULL", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM upstox_historical_candle", Integer.class)).isEqualTo(1);
        assertThat(requested).hasSize(6);
    }
}
