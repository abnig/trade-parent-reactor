package com.trading.security;

import com.trading.model.result.FundInvestmentSummary;
import com.trading.repository.MutualFundBrokerAccountRepository;
import com.trading.repository.impl.MutualFundBrokerAccountRepositoryImpl;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
    "upstox.access-token=",
    "spring.datasource.url=jdbc:h2:mem:ownership;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.username=sa", "spring.datasource.password=",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect",
    "spring.jpa.hibernate.ddl-auto=none", "spring.flyway.enabled=false"
})
@AutoConfigureMockMvc
class SessionAndOwnershipTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired com.trading.repository.UserPortfolioRepositoryFactory repositories;
   
    private static final String PASSWORD = "a-long-password";
    private static final String[] PATHS = {"/api/broker-accounts", "/api/mutual-funds", "/api/mutual-fund-txns", "/api/mutual-fund-values"};
    private static final String FUND = "{\"brokerAccountId\":1,\"mutualFundName\":\"My fund\"}";
    private static final String TXN = "{\"mutualFundId\":1,\"amount\":10,\"units\":1,\"avgPrice\":10,\"txnDate\":\"2026-09-07T00:00:00\",\"transactionType\":\"BUY\"}";
    private static final String VALUE = "{\"mutualFundId\":1,\"totalValue\":15,\"valueAsOfDate\":\"2026-09-07T00:00:00\"}";

    @BeforeEach
    void seed() throws Exception {
        resetSchema();
        for (String file : new String[]{"V3__application_schema.sql", "V5__create_app_user.sql", "V6__portfolio_ownership.sql", "V7__password_recovery.sql", "V9__mutual_fund_orders.sql", "V10__move_folio_to_mutual_fund.sql", "V11__move_order_metadata_to_transactions.sql", "V12__unique_broker_account_per_owner.sql", "V13__relax_mutual_fund_isin_length.sql"}) {
            String sql = adaptMigration(new ClassPathResource("db/migration/" + file)
                    .getContentAsString(StandardCharsets.UTF_8));
            for (String statement : sql.split(";")) if (!statement.isBlank()) jdbc.execute(statement);
        }
        jdbc.execute("ALTER TABLE mutual_fund_txn ADD COLUMN sensex_candle_id BIGINT");
        jdbc.execute("ALTER TABLE mutual_fund_txn ADD COLUMN nifty50_candle_id BIGINT");
        jdbc.execute("ALTER TABLE mutual_fund_txn ADD COLUMN source_upload_id BIGINT");
        jdbc.execute("ALTER TABLE mutual_fund_value ADD COLUMN sensex_candle_id BIGINT");
        jdbc.execute("ALTER TABLE mutual_fund_value ADD COLUMN nifty50_candle_id BIGINT");
        jdbc.execute("""
                CREATE TABLE upstox_historical_candle (
                    candle_id BIGINT PRIMARY KEY, instrument_key TEXT NOT NULL,
                    candle_unit TEXT NOT NULL, candle_interval INTEGER NOT NULL,
                    candle_time TIMESTAMP WITH TIME ZONE NOT NULL,
                    open_price NUMERIC NOT NULL, high_price NUMERIC NOT NULL,
                    low_price NUMERIC NOT NULL, close_price NUMERIC NOT NULL
                )
                """);
        String hash = new BCryptPasswordEncoder(4).encode(PASSWORD);
        for (String username : new String[]{"alice", "bob", "disabled"}) {
            jdbc.update("INSERT INTO users(username,email,password,enabled) VALUES(?,?,?,?)", username, username + "@example.com", hash, !username.equals("disabled"));
        }
        jdbc.update("INSERT INTO user_roles SELECT id, 1 FROM users");
        for (int n = 1; n <= 3; n++) {
            jdbc.update("INSERT INTO mutual_fund_broker_account(broker_name,account_id,owner_user_id) VALUES(?,?,?)", "Broker " + n, "Account " + n, n == 3 ? null : n);
            jdbc.update("INSERT INTO mutual_fund(broker_account_id,mutual_fund_name) VALUES(?,?)", n, "Fund " + n);
            jdbc.update("INSERT INTO mutual_fund_txn(mutual_fund_id,amount,txn_date,units,avg_price,txn_type) VALUES(?,?,CURRENT_TIMESTAMP,1,10,'BUY')", n, n * 10);
            jdbc.update("INSERT INTO mutual_fund_value(mutual_fund_id,total_value,value_as_of_date) VALUES(?,?,CURRENT_TIMESTAMP)", n, n * 15);
        }
    }

    void resetSchema() { jdbc.execute("DROP ALL OBJECTS"); }

    String adaptMigration(String sql) {
        return sql.replace(" ON CONFLICT (name) DO NOTHING", ""); // H2 lacks this PostgreSQL syntax.
    }

    @Test void brokerOwnerLookupCannotOverrideTheRepositoryOwner() {
        MutualFundBrokerAccountRepository alice = repositories.brokers(1);
        assertEquals(java.util.List.of(1L), alice.findbyOwnerUserId(1L).stream()
                .map(com.trading.model.MutualFundBrokerAccount::getId).toList());
        assertTrue(alice.findbyOwnerUserId(2L).isEmpty());
        assertTrue(alice.findbyOwnerUserId(null).isEmpty());

        MutualFundBrokerAccountRepositoryImpl unscoped = new com.trading.repository.impl.MutualFundBrokerAccountRepositoryImpl(jdbc);
        assertEquals(java.util.List.of(2L), unscoped.findbyOwnerUserId(2L).stream()
                .map(com.trading.model.MutualFundBrokerAccount::getId).toList());
        assertTrue(unscoped.findbyOwnerUserId(999L).isEmpty());
    }

    @Test void fundIsinLookupBindsTheOwnerAndHidesForeignAndUnassignedFunds() {
        jdbc.update("UPDATE mutual_fund SET isin = 'SHARED-ISIN' WHERE mutual_fund_id IN (1, 2)");
        jdbc.update("UPDATE mutual_fund SET isin = 'UNASSIGNED' WHERE mutual_fund_id = 3");
        assertEquals(1L, repositories.funds(1).findByIsin("SHARED-ISIN").orElseThrow().getMutualFundId());
        assertEquals(2L, repositories.funds(2).findByIsin("SHARED-ISIN").orElseThrow().getMutualFundId());
        assertTrue(repositories.funds(3).findByIsin("SHARED-ISIN").isEmpty());
        assertTrue(repositories.funds(1).findByIsin("UNASSIGNED").isEmpty());
        assertTrue(repositories.funds(1).findByIsin("MISSING").isEmpty());
    }

    @Test void accountIsinCandidatesPreserveAllFoliosAndEnforceOwnerAndAccountScopes() {
        jdbc.update("UPDATE mutual_fund SET isin='SHARED-ISIN', folio_number='0001', plan='Direct'");
        jdbc.update("INSERT INTO mutual_fund_broker_account(broker_name,account_id,owner_user_id) VALUES('Second','Account 4',1)");
        jdbc.update("INSERT INTO mutual_fund(broker_account_id,mutual_fund_name,isin,folio_number) VALUES(4,'Second account','SHARED-ISIN','0001')");
        for (String folio : new String[]{"0002", "0001", null}) {
            jdbc.update("INSERT INTO mutual_fund(broker_account_id,mutual_fund_name,isin,folio_number,plan) VALUES(1,'Candidate','SHARED-ISIN',?,'Direct')", folio);
        }
        jdbc.update("INSERT INTO mutual_fund(broker_account_id,mutual_fund_name,isin,folio_number) VALUES(1,'Other ISIN','OTHER-ISIN','0001')");
        com.trading.repository.MutualFundRepository owned = repositories.funds(1);
        List<com.trading.model.MutualFund> candidates = owned.findByBrokerAccountIdAndIsin(1L, "SHARED-ISIN");
        assertEquals(4, candidates.size());
        assertEquals(java.util.Arrays.asList("0001", "0002", "0001", null),
                candidates.stream().map(com.trading.model.MutualFund::getFolioNumber).toList());
        assertTrue(candidates.stream().allMatch(fund -> fund.getBrokerAccountId() == 1L
                && "SHARED-ISIN".equals(fund.getIsin()) && "Direct".equals(fund.getPlan())));
        assertEquals(1, owned.findByBrokerAccountIdAndIsin(4L, "SHARED-ISIN").size());
        assertTrue(owned.findByBrokerAccountIdAndIsin(2L, "SHARED-ISIN").isEmpty());
        assertTrue(owned.findByBrokerAccountIdAndIsin(3L, "SHARED-ISIN").isEmpty());
        assertTrue(repositories.funds(2).findByBrokerAccountIdAndIsin(1L, "SHARED-ISIN").isEmpty());
        assertTrue(owned.findByBrokerAccountIdAndIsin(1L, "SHARED-ISIN' OR 1=1 --").isEmpty());
        com.trading.repository.MutualFundRepository global = new com.trading.repository.impl.MutualFundRepositoryImpl(jdbc);
        assertEquals(candidates.stream().map(com.trading.model.MutualFund::getMutualFundId).toList(),
                global.findByBrokerAccountIdAndIsin(1L, "SHARED-ISIN").stream()
                        .map(com.trading.model.MutualFund::getMutualFundId).toList());
        assertEquals(1, global.findByBrokerAccountIdAndIsin(2L, "SHARED-ISIN").size());
        assertEquals(1, global.findByBrokerAccountIdAndIsin(4L, "SHARED-ISIN").size());
        assertTrue(global.findByBrokerAccountIdAndIsin(1L, "SHARED-ISIN' OR 1=1 --").isEmpty());
    }

    private MockHttpServletRequestBuilder secured(MockHttpServletRequestBuilder request, MockHttpSession session) throws Exception {
        MvcResult result = mvc.perform(get("/api/auth/csrf").session(session)).andExpect(status().isOk()).andReturn();
        JsonNode token = json.readTree(result.getResponse().getContentAsString());
        return request.session(session).header(token.get("headerName").asString(), token.get("token").asString());
    }

    private MockHttpSession login(String username) throws Exception {
        MockHttpSession session = new MockHttpSession();
        mvc.perform(secured(post("/api/auth/login").param("username", username).param("password", PASSWORD), session))
                .andExpect(status().isNoContent());
        return session;
    }

    @Test void duplicateBrokerAccountsAreRejectedForOneOwnerButAllowedAcrossOwners() throws Exception {
        MockHttpSession alice = login("alice");
        String duplicate = "{\"brokerName\":\"Broker 1\",\"accountId\":\"Account 1\"}";
        mvc.perform(secured(post("/api/broker-accounts"), alice).contentType("application/json").content(duplicate))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Request violates a data constraint."));
        mvc.perform(secured(post("/api/broker-accounts"), login("bob")).contentType("application/json").content(duplicate))
                .andExpect(status().isCreated());
        MvcResult created = mvc.perform(secured(post("/api/broker-accounts"), alice).contentType("application/json")
                        .content("{\"brokerName\":\"Broker 1\",\"accountId\":\"Another account\"}"))
                .andExpect(status().isCreated()).andReturn();
        long id = json.readTree(created.getResponse().getContentAsString()).get("id").asLong();
        mvc.perform(secured(put("/api/broker-accounts/" + id), alice).contentType("application/json").content(duplicate))
                .andExpect(status().isBadRequest());
        assertEquals("Another account", jdbc.queryForObject("SELECT account_id FROM mutual_fund_broker_account WHERE broker_account_id=?", String.class, id));
    }

    @Test void fundInvestmentTotalsIncludeAllTransactionsAndOnlyOwnedFunds() throws Exception {
        jdbc.update("INSERT INTO mutual_fund(broker_account_id,mutual_fund_name) VALUES(1,'Fund 1')");
        for (int n = 0; n < 101; n++) {
            jdbc.update("INSERT INTO mutual_fund_txn(mutual_fund_id,amount,txn_date,units,avg_price,txn_type) VALUES(1,1,CURRENT_TIMESTAMP,1,1,'BUY')");
        }
        jdbc.update("INSERT INTO mutual_fund_txn(mutual_fund_id,amount,txn_date,units,avg_price,txn_type) VALUES(1,5,CURRENT_TIMESTAMP,1,5,'SELL')");
        mvc.perform(get("/api/mutual-fund-txns/summary/by-fund")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/mutual-fund-txns/summary/by-fund").session(login("alice")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].mutualFundId").value(1))
                .andExpect(jsonPath("$[0].totalInvested").value(106))
                .andExpect(jsonPath("$[1].mutualFundId").value(4))
                .andExpect(jsonPath("$[1].totalInvested").value(0));
        mvc.perform(get("/api/mutual-fund-txns/summary/by-fund").session(login("bob")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].mutualFundId").value(2))
                .andExpect(jsonPath("$[0].totalInvested").value(20));
        List<FundInvestmentSummary> unscoped = new com.trading.repository.impl.MutualFundTxnRepositoryImpl(jdbc).getFundInvestments();
        assertEquals(4, unscoped.size());
        assertEquals(0, unscoped.getFirst().totalInvested().compareTo(new java.math.BigDecimal("106")));
    }

    @Test void anonymousCannotReadOrWritePortfolio() throws Exception {
        for (String path : PATHS) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
            mvc.perform(post(path).contentType("application/json").content("{}")).andExpect(status().isUnauthorized());
        }
        mvc.perform(get("/api/mutual-fund-txns/summary")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
    }

    @Test void healthEndpointIsPublicForTheUiServiceReadinessCheck() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    @Test void loginRestoresSessionAndLogoutInvalidatesIt() throws Exception {
        MockHttpSession session = new MockHttpSession();
        String oldId = session.getId();
        mvc.perform(secured(post("/api/auth/login").param("username", "alice").param("password", PASSWORD), session))
                .andExpect(status().isNoContent());
        assertNotEquals(oldId, session.getId());
        mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1)).andExpect(jsonPath("$.username").value("alice"))
                .andExpect(jsonPath("$.roles[0]").value("ROLE_USER")).andExpect(jsonPath("$.password").doesNotExist());
        mvc.perform(secured(post("/api/auth/logout"), session)).andExpect(status().isNoContent());
        assertTrue(session.isInvalid());
        mvc.perform(get(PATHS[0])).andExpect(status().isUnauthorized());
    }

    @Test void badCredentialsAndDisabledAccountsHaveSameGenericFailure() throws Exception {
        for (String username : new String[]{"unknown", "disabled", "alice"}) {
            mvc.perform(secured(post("/api/auth/login").param("username", username)
                    .param("password", username.equals("alice") ? "wrong" : PASSWORD), new MockHttpSession()))
                    .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.message").value("Invalid username or password."));
        }
    }

    @Test void coinHistoryRequiresAuthenticationAndUndoRequiresCsrf() throws Exception {
        mvc.perform(get("/api/coin-uploads")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/coin-uploads/1/rows")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/coin-uploads/1/undo")).andExpect(status().isUnauthorized());
        MockHttpSession session = login("alice");
        mvc.perform(post("/api/coin-uploads/1/undo").session(session)).andExpect(status().isForbidden());
    }

    @Test void csrfRequiredForLoginRegistrationAndAuthenticatedWrites() throws Exception {
        mvc.perform(post("/api/auth/login").param("username", "alice").param("password", PASSWORD)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/register").contentType("application/json").content("{}")).andExpect(status().isUnauthorized());
        MockHttpSession session = login("alice");
        mvc.perform(delete(PATHS[2] + "/1").session(session)).andExpect(status().isForbidden());
        mvc.perform(post("/api/auth/logout").session(session)).andExpect(status().isForbidden());
    }

    @Test void eachUserSeesOnlyOwnListsAndTotalsAndUnassignedDataIsHidden() throws Exception {
        for (int owner = 1; owner <= 2; owner++) {
            MockHttpSession session = login(owner == 1 ? "alice" : "bob");
            for (String path : PATHS) {
                mvc.perform(get(path).session(session)).andExpect(status().isOk())
                        .andExpect(jsonPath("$.totalElements").value(1)).andExpect(jsonPath("$.content.length()").value(1));
                mvc.perform(get(path + "/" + owner).session(session)).andExpect(status().isOk());
                mvc.perform(get(path + "/" + (3 - owner)).session(session)).andExpect(status().isNotFound());
                mvc.perform(get(path + "/3").session(session)).andExpect(status().isNotFound());
                mvc.perform(get(path + "?page=1&size=1").session(session)).andExpect(status().isOk())
                        .andExpect(jsonPath("$.totalElements").value(1)).andExpect(jsonPath("$.content.length()").value(0));
            }
            mvc.perform(get("/api/mutual-fund-txns/summary").session(session)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalValue").value(owner * 10));
            mvc.perform(get("/api/mutual-fund-txns/summary?mutualFundId=" + (3 - owner)).session(session))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalValue").value(0));
            for (String path : new String[]{"/api/mutual-funds/broker-account/", "/api/mutual-fund-txns/mutual-fund/", "/api/mutual-fund-values/mutual-fund/"}) {
                mvc.perform(get(path + (3 - owner)).session(session)).andExpect(status().isOk())
                        .andExpect(jsonPath("$.totalElements").value(0)).andExpect(jsonPath("$.content.length()").value(0));
            }
        }
    }

    @Test void crossUserUpdatesDeletesAndParentReassignmentAreRejected() throws Exception {
        MockHttpSession session = login("alice");
        String[] bodies = {"{\"brokerName\":\"Changed\",\"accountId\":\"X\"}", FUND, TXN, VALUE};
        for (int n = 0; n < PATHS.length; n++) {
            mvc.perform(secured(put(PATHS[n] + "/2").contentType("application/json").content(bodies[n]), session)).andExpect(status().isNotFound());
            mvc.perform(secured(delete(PATHS[n] + "/2"), session)).andExpect(status().isNotFound());
            if (n > 0) {
                String foreignParent = bodies[n].replace("Id\":1", "Id\":2");
                mvc.perform(secured(post(PATHS[n]).contentType("application/json").content(foreignParent), session)).andExpect(status().isBadRequest());
                mvc.perform(secured(put(PATHS[n] + "/1").contentType("application/json").content(foreignParent), session)).andExpect(status().isBadRequest());
            }
        }
        assertEquals("Fund 2", jdbc.queryForObject("SELECT mutual_fund_name FROM mutual_fund WHERE mutual_fund_id=2", String.class));
        assertEquals(3, jdbc.queryForObject("SELECT COUNT(*) FROM mutual_fund_txn", Integer.class));
    }

    @Test void ownedCreatesUpdatesAndDeletesWorkAndOwnerCannotBeSpoofed() throws Exception {
        MockHttpSession session = login("alice");
        mvc.perform(secured(post(PATHS[0]).contentType("application/json")
                .content("{\"id\":2,\"brokerName\":\"New\",\"accountId\":\"New\",\"ownerUserId\":2}"), session))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(4));
        assertEquals(1L, jdbc.queryForObject("SELECT owner_user_id FROM mutual_fund_broker_account WHERE broker_account_id=4", Long.class));
        String[] bodies = {"{\"brokerName\":\"Updated\",\"accountId\":\"Y\"}", FUND, TXN, VALUE};
        for (int n = 1; n < PATHS.length; n++) {
            mvc.perform(secured(post(PATHS[n]).contentType("application/json").content(bodies[n]), session)).andExpect(status().isCreated());
        }
        for (int n = PATHS.length - 1; n >= 0; n--) {
            mvc.perform(secured(put(PATHS[n] + "/4").contentType("application/json").content(bodies[n]), session)).andExpect(status().isOk());
            mvc.perform(secured(delete(PATHS[n] + "/4"), session)).andExpect(status().isNoContent());
        }
    }

    @Test void lockedExpiredAndCredentialExpiredAccountsCannotLogin() throws Exception {
        for (String flag : new String[]{"account_non_locked", "account_non_expired", "credentials_non_expired"}) {
            jdbc.update("UPDATE users SET " + flag + " = FALSE WHERE username='alice'");
            mvc.perform(secured(post("/api/auth/login").param("username", "alice").param("password", PASSWORD), new MockHttpSession()))
                    .andExpect(status().isUnauthorized());
            jdbc.update("UPDATE users SET " + flag + " = TRUE WHERE username='alice'");
        }
    }

    @Test void analyticsReturnsAllOwnedFundsAndCompleteChronologicalHistory() throws Exception {
        for (int i = 0; i < 105; i++) {
            jdbc.update("INSERT INTO mutual_fund(broker_account_id,mutual_fund_name) VALUES(1,?)", "Extra " + i);
            jdbc.update("INSERT INTO mutual_fund_value(mutual_fund_id,total_value,value_as_of_date) VALUES(1,?,?)",
                    i, java.time.LocalDateTime.of(2020, 1, 1, 0, 0).plusDays(104 - i));
        }
        MockHttpSession session = login("alice");
        mvc.perform(get("/api/analytics/funds").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(106))
                .andExpect(jsonPath("$[0].brokerAccountId").value(1));
        mvc.perform(get("/api/analytics/funds/1/values").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(106))
                .andExpect(jsonPath("$[0].totalValue").value(104))
                .andExpect(jsonPath("$[105].totalValue").value(15));
        // Shared management endpoints retain their existing pagination contract.
        mvc.perform(get("/api/mutual-funds").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(106)).andExpect(jsonPath("$.content.length()").value(20));
        MockHttpSession bob = login("bob");
        mvc.perform(get("/api/analytics/funds").session(bob)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].mutualFundId").value(2));
    }

    @Test void analyticsRequiresLoginAndHidesForeignUnknownAndUnassignedHistory() throws Exception {
        mvc.perform(get("/api/analytics/funds")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/analytics/funds/1/values")).andExpect(status().isUnauthorized());
        MockHttpSession session = login("alice");
        for (long fundId : new long[]{2, 3, 999}) {
            mvc.perform(get("/api/analytics/funds/" + fundId + "/values").session(session))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        }
        mvc.perform(get("/api/analytics/funds/0/values").session(session)).andExpect(status().isBadRequest());
        jdbc.update("DELETE FROM mutual_fund_value WHERE mutual_fund_id=1");
        mvc.perform(get("/api/analytics/funds/1/values").session(session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test void analyticsReturnsBothSavedBenchmarkPricesWithoutLosingUnlinkedValuations() throws Exception {
        // The UTC timestamp is the preceding date; candles must use the India-local date.
        jdbc.update("""
                INSERT INTO upstox_historical_candle VALUES
                    (101, 'BSE_INDEX|SENSEX', 'days', 1, '2026-01-01T18:30:00Z', 80000, 81000, 79000, 80500),
                    (102, 'NSE_INDEX|Nifty 50', 'days', 1, '2026-01-02T00:00:00+05:30', 24000, 24300, 23800, 24200)
                """);
        jdbc.update("""
                UPDATE mutual_fund_value SET value_as_of_date = '2026-01-02T00:00:00',
                    sensex_candle_id = 101, nifty50_candle_id = 102 WHERE mutual_fund_id = 1
                """);
        jdbc.update("""
                INSERT INTO mutual_fund_value(mutual_fund_id, total_value, value_as_of_date, sensex_candle_id)
                VALUES (1, 20, '2026-01-02T12:00:00', 101), (1, 25, '2026-01-03T00:00:00', NULL)
                """);
        mvc.perform(get("/api/analytics/funds/1/values").session(login("alice")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].valId").value(1))
                .andExpect(jsonPath("$[0].mutualFundId").value(1))
                .andExpect(jsonPath("$[0].totalValue").value(15))
                .andExpect(jsonPath("$[0].valueAsOfDate").value("2026-01-02T00:00:00"))
                .andExpect(jsonPath("$[0].sensexCandleId").value(101))
                .andExpect(jsonPath("$[0].nifty50CandleId").value(102))
                .andExpect(jsonPath("$[0].sensex.date").value("2026-01-02"))
                .andExpect(jsonPath("$[0].sensex.open").value(80000))
                .andExpect(jsonPath("$[0].sensex.high").value(81000))
                .andExpect(jsonPath("$[0].sensex.low").value(79000))
                .andExpect(jsonPath("$[0].sensex.close").value(80500))
                .andExpect(jsonPath("$[0].nifty50.date").value("2026-01-02"))
                .andExpect(jsonPath("$[0].nifty50.open").value(24000))
                .andExpect(jsonPath("$[0].nifty50.high").value(24300))
                .andExpect(jsonPath("$[0].nifty50.low").value(23800))
                .andExpect(jsonPath("$[0].nifty50.close").value(24200))
                .andExpect(jsonPath("$[1].sensex.close").value(80500))
                .andExpect(jsonPath("$[1].nifty50").doesNotExist())
                .andExpect(jsonPath("$[2].totalValue").value(25))
                .andExpect(jsonPath("$[2].sensex").doesNotExist())
                .andExpect(jsonPath("$[2].nifty50").doesNotExist());
        // Shared candle data never grants access to another owner's valuations.
        mvc.perform(get("/api/analytics/funds/1/values").session(login("bob")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test void analyticsDoesNotSubstituteWrongDateInstrumentOrIntervalCandles() throws Exception {
        jdbc.update("""
                INSERT INTO upstox_historical_candle VALUES
                    (101, 'BSE_INDEX|SENSEX', 'days', 1, '2026-01-01T00:00:00+05:30', 80, 81, 79, 80),
                    (102, 'NSE_INDEX|Nifty 50', 'days', 1, '2026-01-02T00:00:00+05:30', 24, 25, 23, 24),
                    (103, 'BSE_INDEX|SENSEX', 'minutes', 1, '2026-01-02T09:15:00+05:30', 80, 81, 79, 80),
                    (104, 'NSE_INDEX|Nifty 50', 'weeks', 1, '2026-01-02T00:00:00+05:30', 24, 25, 23, 24)
                """);
        jdbc.update("DELETE FROM mutual_fund_value WHERE mutual_fund_id = 1");
        jdbc.update("""
                INSERT INTO mutual_fund_value(mutual_fund_id, total_value, value_as_of_date, sensex_candle_id, nifty50_candle_id)
                VALUES (1, 10, '2026-01-02T00:00:00', 101, NULL),
                       (1, 20, '2026-01-02T00:00:00', 102, 101),
                       (1, 30, '2026-01-02T00:00:00', 103, 104)
                """);
        mvc.perform(get("/api/analytics/funds/1/values").session(login("alice")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].totalValue").value(10))
                .andExpect(jsonPath("$[1].totalValue").value(20))
                .andExpect(jsonPath("$[2].totalValue").value(30))
                .andExpect(jsonPath("$[0].sensex").doesNotExist())
                .andExpect(jsonPath("$[0].nifty50").doesNotExist())
                .andExpect(jsonPath("$[1].sensex").doesNotExist())
                .andExpect(jsonPath("$[1].nifty50").doesNotExist())
                .andExpect(jsonPath("$[2].sensex").doesNotExist())
                .andExpect(jsonPath("$[2].nifty50").doesNotExist());
    }

    @Test void registrationRemainsPublicButDoesNotLogUserIn() throws Exception {
        MockHttpSession session = new MockHttpSession();
        mvc.perform(secured(post("/api/auth/register").contentType("application/json")
                .content("{\"username\":\"newuser\",\"email\":\"new@example.com\",\"password\":\"a-long-password\",\"roles\":[\"ROLE_ADMIN\"]}"), session))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.roles[0]").value("ROLE_USER"));
        mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isUnauthorized());
        MockHttpSession loggedIn = login("newuser");
        mvc.perform(get(PATHS[0]).session(loggedIn)).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
    }
}
