package com.trading.upload;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.function.IntFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.batch.infrastructure.item.Chunk;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.unit.DataSize;

import com.trading.coin.batch.model.outbound.MutualFundTxnOutbound;
import com.trading.coin.batch.writer.CoinRecordMutualFundTxnWriter;
import com.trading.coin.service.CoinTransactionUploadJobService;
import com.trading.controller.MutualFundTxnController;
import com.trading.exception.GlobalExceptionHandler;
import com.trading.model.LoginAccount;
import com.trading.model.MutualFund;
import com.trading.model.MutualFundBrokerAccount;
import com.trading.model.MutualFundTxn;
import com.trading.model.enums.TransactionType;
import com.trading.repository.PageRequest;
import com.trading.repository.impl.JdbcUserPortfolioRepositoryFactory;
import com.trading.security.AccountPrincipal;
import com.trading.support.PostgresTestDatabase;
import com.trading.validation.MutualFundReferenceValidator;

/** Multipart -> staging -> production job/reader/processor/writer -> real owner-scoped SQL. */
class PostgresCoinPersistenceIntegrationTest {
    @TempDir Path directory;
    private JdbcTemplate jdbc;
    private com.trading.repository.CoinUploadRepository uploads;
    private JdbcUserPortfolioRepositoryFactory repositories;
    private MockMvc mvc;
    private long ownedFund;
    private long foreignFund;
    private final com.trading.repository.market.MutualFundCandleService candles = org.mockito.Mockito.mock(com.trading.repository.market.MutualFundCandleService.class, invocation -> com.trading.model.result.BenchmarkCandleIds.EMPTY);

    @BeforeEach
    void setup() {
        DriverManagerDataSource source = PostgresTestDatabase.dataSource("coin_upload_test");
        jdbc = new JdbcTemplate(source);
        jdbc.execute("DROP SCHEMA public CASCADE");
        jdbc.execute("CREATE SCHEMA public");
        // Real migrations for Batch metadata and every portfolio column/constraint used here.
        List<String> scripts = List.of("V2__spring_batch_schema.sql", "V3__application_schema.sql", "V5__create_app_user.sql",
                "V6__portfolio_ownership.sql", "V9__mutual_fund_orders.sql", "V10__move_folio_to_mutual_fund.sql",
                "V11__move_order_metadata_to_transactions.sql", "V12__unique_broker_account_per_owner.sql",
                "V13__relax_mutual_fund_isin_length.sql", "V17__upstox_historical_candles.sql",
                "V18__upstox_historical_candle_id.sql", "V19__mutual_fund_candle_references.sql");
        ResourceDatabasePopulator populator = new ResourceDatabasePopulator();
        scripts.forEach(name -> populator.addScript(new ClassPathResource("db/migration/" + name)));
        populator.execute(source);
        org.flywaydb.core.Flyway.configure().dataSource(source).locations("classpath:db/migration")
                .baselineOnMigrate(true).baselineVersion("19").target("21").load().migrate();
        jdbc.update("INSERT INTO users (id, username, email, password) VALUES (42, 'synthetic-owner', 'owner@example.invalid', 'unused'), (43, 'synthetic-other', 'other@example.invalid', 'unused')");
        repositories = new JdbcUserPortfolioRepositoryFactory(jdbc);
        uploads = new com.trading.repository.impl.JdbcCoinUploadRepository(source);
        // The foreign record comes first, with the same client ID and ISIN as this owner's record.
        foreignFund = createFund(43, "SYNTHETIC", "TESTISIN");
        ownedFund = createFund(42, "SYNTHETIC", "TESTISIN");
        repositories.transactions(42).save(transaction(ownedFund, "prior-owned"));
        repositories.transactions(43).save(transaction(foreignFund, "prior-foreign"));
        ZerodhaTransactionUploadService service = new ZerodhaTransactionUploadService(directory, DataSize.ofMegabytes(1),
                new CoinTransactionUploadJobService(source, repositories, candles));
        mvc = MockMvcBuilders.standaloneSetup(new MutualFundTxnController(repositories.transactions(42),
                new MutualFundReferenceValidator(repositories.brokers(42), repositories.funds(42)), service, candles),
                new com.trading.controller.CoinUploadController(uploads, repositories.transactions(42)),
                new com.trading.controller.MutualFundValueController(repositories.values(42),
                        new MutualFundReferenceValidator(repositories.brokers(42), repositories.funds(42)), candles))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        AccountPrincipal principal = new AccountPrincipal(new LoginAccount(42L, "synthetic-owner", "unused",
                true, true, true, true, Set.of("ROLE_USER")));
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities()));
    }

    @AfterEach
    void clearPrincipal() { SecurityContextHolder.clearContext(); }

    @Test
    void manualCreationAndCoinImportPersistCandleIdsAndNullFallback() throws Exception {
        Long candleId = jdbc.queryForObject("""
                INSERT INTO upstox_historical_candle
                    (instrument_key, candle_unit, candle_interval, candle_time,
                     open_price, high_price, low_price, close_price, volume, open_interest)
                VALUES ('BSE_INDEX|SENSEX', 'days', 1, '2026-12-01T00:00:00+05:30', 100, 101, 99, 100, 0, 0)
                RETURNING candle_id
                """, Long.class);
        Long nifty50Id = jdbc.queryForObject("""
                INSERT INTO upstox_historical_candle
                    (instrument_key, candle_unit, candle_interval, candle_time,
                     open_price, high_price, low_price, close_price, volume, open_interest)
                VALUES ('NSE_INDEX|Nifty 50', 'days', 1, '2026-12-01T00:00:00+05:30', 200, 201, 199, 200, 0, 0)
                RETURNING candle_id
                """, Long.class);
        java.time.LocalDate date = java.time.LocalDate.of(2026, 12, 1);
        org.mockito.Mockito.when(candles.resolveCandleIds(date)).thenReturn(new com.trading.model.result.BenchmarkCandleIds(candleId, nifty50Id));
        upload(row(1) + row(2), 204);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM mutual_fund_txn WHERE sensex_candle_id = ?", Integer.class, candleId))
                .isEqualTo(2);
        org.mockito.Mockito.verify(candles).resolveCandleIds(date);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM mutual_fund_txn WHERE nifty50_candle_id = ?", Integer.class, nifty50Id)).isEqualTo(2);
        String txn = "{\"mutualFundId\":" + ownedFund + ",\"amount\":10,\"units\":1,\"avgPrice\":10,\"transactionType\":\"BUY\",\"txnDate\":\"2026-12-01\"}";
        String value = "{\"mutualFundId\":" + ownedFund + ",\"totalValue\":10,\"valueAsOfDate\":\"2026-12-01\"}";
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/mutual-fund-txns")
                .contentType("application/json").content(txn)).andExpect(status().isCreated());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/mutual-fund-values")
                .contentType("application/json").content(value)).andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM mutual_fund_txn WHERE sensex_candle_id = ?", Integer.class, candleId))
                .isEqualTo(3);
        assertThat(repositories.values(42).findAll(new PageRequest(0, 100)).getFirst().getSensexCandleId()).isEqualTo(candleId);
        assertThat(repositories.values(42).findAll(new PageRequest(0, 100)).getFirst().getNifty50CandleId()).isEqualTo(nifty50Id);
        com.trading.model.MutualFundValue savedValue = repositories.values(42).findAll(new PageRequest(0, 100)).getFirst();
        assertThat(new com.trading.repository.impl.MutualFundValueRepositoryImpl(jdbc)
                .findById(savedValue.getValId()).getSensexCandleId()).isEqualTo(candleId);
        assertThat(repositories.values(42).update(savedValue).getSensexCandleId()).isEqualTo(candleId);
        savedValue.setValueAsOfDate(savedValue.getValueAsOfDate().plusDays(1));
        assertThat(repositories.values(42).update(savedValue).getSensexCandleId()).isNull();
        assertThat(repositories.values(42).findById(savedValue.getValId()).getNifty50CandleId()).isNull();
        com.trading.model.MutualFundTxn savedTxn = repositories.transactions(42)
                .findByMutualFundId(ownedFund, new PageRequest(0, 100)).stream()
                .filter(item -> item.getSensexCandleId() != null && item.getSourceUploadId() == null).findFirst().orElseThrow();
        assertThat(new com.trading.repository.impl.MutualFundTxnRepositoryImpl(jdbc)
                .findById(savedTxn.getMutualFundTxnId()).getSensexCandleId()).isEqualTo(candleId);
        assertThat(repositories.transactions(42).update(savedTxn).getSensexCandleId()).isEqualTo(candleId);
        savedTxn.setTxnDate(savedTxn.getTxnDate().plusDays(1));
        assertThat(repositories.transactions(42).update(savedTxn).getSensexCandleId()).isNull();
        assertThat(repositories.transactions(42).findById(savedTxn.getMutualFundTxnId()).getNifty50CandleId()).isNull();
        org.mockito.Mockito.when(candles.resolveCandleIds(date)).thenReturn(com.trading.model.result.BenchmarkCandleIds.EMPTY);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/mutual-fund-values")
                .contentType("application/json").content(value)).andExpect(status().isCreated());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/mutual-fund-txns")
                .contentType("application/json").content(txn)).andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM mutual_fund_value WHERE sensex_candle_id IS NULL", Integer.class)).isEqualTo(2);
        org.mockito.Mockito.clearInvocations(candles);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/mutual-fund-values")
                .contentType("application/json").content(value.replace(":" + ownedFund + ",", ":" + foreignFund + ",")))
                .andExpect(status().isBadRequest());
        org.mockito.Mockito.verifyNoInteractions(candles);
    }

    @Test
    void multipartUploadPersistsBuyAndSellWithExactFactsForTheSessionOwner() throws Exception {
        String csv = row(1) + row(2).replace(",BUY,", ",SELL,");
        upload(csv, 204);
        List<MutualFundTxn> rows = repositories.transactions(42).findByMutualFundId(ownedFund, new PageRequest(0, 100));
        assertThat(rows).hasSize(3);
        MutualFundTxn buy = rows.stream().filter(txn -> "00001".equals(txn.getExchangeOrderId())).findFirst().orElseThrow();
        assertThat(buy.getMutualFundTxnId()).isPositive();
        assertThat(buy.getMutualFundId()).isEqualTo(ownedFund);
        assertThat(buy.getTransactionType()).isEqualTo(TransactionType.BUY);
        assertThat(buy.getAmount()).isEqualByComparingTo("123.45");
        assertThat(buy.getUnits()).isEqualByComparingTo("1.234567");
        assertThat(buy.getAvgPrice()).isEqualByComparingTo("100.123456");
        assertThat(buy.getTxnDate()).isEqualTo(LocalDateTime.of(2026, 12, 1, 15, 55));
        assertThat(buy.getStatus()).isEqualTo("COMPLETE");
        assertThat(buy.getSettlementId()).isEqualTo("00001");
        assertThat(buy.getRemarks()).isEqualTo("synthetic, remark");
        assertThat(buy.getTag()).isEqualTo("{\"tag\":\"sample\"}");
        assertThat(buy.getCreateDate()).isNotNull();
        assertThat(buy.getUpdateDate()).isNotNull();
        assertThat(rows).anySatisfy(txn -> {
            assertThat(txn.getExchangeOrderId()).isEqualTo("00002");
            assertThat(txn.getTransactionType()).isEqualTo(TransactionType.SELL);
        });
        assertUnchangedMastersAndForeignData();
        assertLastExecution("COMPLETED", 1, 0);
        assertStagingRemoved();
    }

    @Test
    void mixedFileFiltersProcessingRecordsAndPersistsEveryCompletedRecordAcrossBatches() throws Exception {
        upload(file(251, i -> i % 2 == 0 ? processingRow(i) : row(i)), 204);

        assertThat(repositories.transactions(42).count()).isEqualTo(127);
        assertThat(jdbc.queryForList("SELECT exchange_order_id FROM mutual_fund_txn WHERE mutual_fund_id=? AND exchange_order_id <> 'prior-owned' ORDER BY exchange_order_id",
                String.class, ownedFund)).containsExactlyElementsOf(IntStream.rangeClosed(1, 251)
                        .filter(i -> i % 2 != 0).mapToObj(i -> String.format("%05d", i)).toList());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM mutual_fund_txn WHERE status='PROCESSING'", Long.class)).isZero();
        assertLastExecution("COMPLETED", 1, 0);
        assertThat(jdbc.queryForObject("SELECT read_count FROM batch_step_execution", Long.class)).isEqualTo(251);
        assertThat(jdbc.queryForObject("SELECT filter_count FROM batch_step_execution", Long.class)).isEqualTo(125);
        assertThat(jdbc.queryForObject("SELECT write_count FROM batch_step_execution", Long.class)).isEqualTo(126);
        assertUnchangedMastersAndForeignData();
        assertStagingRemoved();
    }

    @Test
    void processingOnlyFileCompletesWithoutInsertingTransactions() throws Exception {
        long before = sequenceValue();
        upload(processingRow(1) + processingRow(2), 204);

        assertThat(repositories.transactions(42).count()).isEqualTo(1);
        assertThat(sequenceValue()).isEqualTo(before);
        assertLastExecution("COMPLETED", 1, 0);
        assertThat(jdbc.queryForObject("SELECT read_count FROM batch_step_execution", Long.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT filter_count FROM batch_step_execution", Long.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT write_count FROM batch_step_execution", Long.class)).isZero();
        assertUnchangedMastersAndForeignData();
        assertStagingRemoved();
    }

    @Test
    void a251RowFileCommitsAllActualPortfolioRowsOnce() throws Exception {
        upload(file(251, PostgresCoinPersistenceIntegrationTest::row), 204);
        assertThat(repositories.transactions(42).count()).isEqualTo(252);
        assertThat(jdbc.queryForObject("SELECT COUNT(DISTINCT exchange_order_id) FROM mutual_fund_txn WHERE mutual_fund_id=?", Long.class, ownedFund))
                .isEqualTo(252);
        assertLastExecution("COMPLETED", 1, 0);
        assertThat(jdbc.queryForObject("SELECT write_count FROM batch_step_execution", Long.class)).isEqualTo(251);
        assertUnchangedMastersAndForeignData();
        assertStagingRemoved();
    }

    @ParameterizedTest
    @ValueSource(strings = {"malformed-date", "malformed-time", "blank-date", "blank-time", "database-status"})
    void lateFailureRollsBackRealInsertsAndCorrectedReuploadStartsFromTheBeginning(String failure) throws Exception {
        long before = sequenceValue();
        if (failure.equals("database-status")) jdbc.execute("ALTER TABLE mutual_fund_txn ADD CONSTRAINT synthetic_status_limit CHECK (length(status) < 50)");
        String csv = file(251, i -> i != 151 ? row(i) : switch (failure) {
            case "malformed-date" -> row(i).replace("01/12/2026", "bad-date");
            case "malformed-time" -> row(i).replace("03:55 PM", "bad-time");
            case "blank-date" -> row(i).replace("01/12/2026", "");
            case "blank-time" -> row(i).replace("03:55 PM", "");
            default -> row(i).replace(",COMPLETE,", "," + "X".repeat(256) + ","); // A test-only PostgreSQL constraint forces a late database failure.
        });
        upload(csv, 500);
        assertThat(repositories.transactions(42).count()).isEqualTo(1);
        assertThat(sequenceValue() - before).isEqualTo(failure.equals("database-status") ? 151 : 100);
        assertLastExecution("FAILED", 0, 1);
        assertUnchangedMastersAndForeignData();
        assertStagingRemoved();
        if (failure.equals("database-status")) {
            assertThat(jdbc.queryForObject("SELECT exit_message FROM batch_step_execution", String.class))
                    .contains("COIN_WRITE_FAILED: DATABASE_OR_INPUT_FAILURE")
                    .doesNotContain("Failing row contains", "synthetic, remark");
        }

        upload(file(251, PostgresCoinPersistenceIntegrationTest::row), 204);
        assertThat(repositories.transactions(42).count()).isEqualTo(252);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM batch_job_instance", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT status FROM batch_job_execution ORDER BY job_execution_id", String.class))
                .containsExactly("FAILED", "COMPLETED");
        assertLastExecution("COMPLETED", 1, 0);
        assertThat(jdbc.queryForObject("SELECT COUNT(DISTINCT parameter_value) FROM batch_job_execution_params WHERE parameter_name='inputFile'", Integer.class)).isEqualTo(2);
        upload(row(1), 409);
        assertThat(repositories.transactions(42).count()).isEqualTo(252);
        assertStagingRemoved();
    }

    @Test
    void missingFundIsCreatedOnceAndReusedAcrossWriterBatches() throws Exception {
        upload(file(251, i -> row(i).replace("TESTISIN", "NEWISIN")), 204);
        MutualFund fund = repositories.funds(42).findByIsin("NEWISIN").orElseThrow();
        assertThat(fund.getBrokerAccountId())
                .isEqualTo(repositories.funds(42).findById(ownedFund).getBrokerAccountId());
        assertThat(fund.getMutualFundName()).isEqualTo("Example");
        assertThat(fund.getPlan()).isEqualTo("Direct");
        assertThat(fund.getFolioNumber()).isEqualTo("0001");
        assertThat(repositories.funds(42).count()).isEqualTo(2);
        assertThat(repositories.transactions(42).countByMutualFundId(fund.getMutualFundId())).isEqualTo(251);
        assertThat(repositories.transactions(43).count()).isEqualTo(1);
        assertLastExecution("COMPLETED", 1, 0);
        assertStagingRemoved();
    }

    @Test
    void newFundAndTransactionsRollBackTogetherAndRetryCreatesOneFund() throws Exception {
        String csv = file(251, i -> row(i).replace("TESTISIN", "NEWISIN"));
        upload(file(251, i -> {
            String sourceRow = row(i).replace("TESTISIN", "NEWISIN");
            return i == 151 ? sourceRow.replace(",123.45,", ",,") : sourceRow;
        }), 500);
        assertThat(repositories.funds(42).findByIsin("NEWISIN")).isEmpty();
        assertUnchangedMastersAndForeignData();
        assertThat(repositories.transactions(42).count()).isEqualTo(1);
        assertLastExecution("FAILED", 0, 1);
        upload(csv, 204);
        MutualFund fund = repositories.funds(42).findByIsin("NEWISIN").orElseThrow();
        assertThat(repositories.funds(42).count()).isEqualTo(2);
        assertThat(repositories.transactions(42).countByMutualFundId(fund.getMutualFundId())).isEqualTo(251);
        assertStagingRemoved();
    }

    @Test
    void foreignOnlyIsinCreatesAnOwnerFundWithoutUsingTheForeignFund() throws Exception {
        long otherFund = createFund(43, "OTHER-ACCOUNT", "FOREIGN-ONLY");
        upload(row(1).replace("TESTISIN", "FOREIGN-ONLY"), 204);
        MutualFund fund = repositories.funds(42).findByIsin("FOREIGN-ONLY").orElseThrow();
        assertThat(fund.getMutualFundId()).isNotEqualTo(otherFund);
        assertThat(fund.getBrokerAccountId())
                .isEqualTo(repositories.funds(42).findById(ownedFund).getBrokerAccountId());
        assertThat(repositories.transactions(42).countByMutualFundId(fund.getMutualFundId())).isEqualTo(1);
        assertThat(repositories.transactions(43).countByMutualFundId(otherFund)).isZero();
        assertThat(repositories.transactions(43).count()).isEqualTo(1);
        assertLastExecution("COMPLETED", 1, 0);
        assertStagingRemoved();
    }

    @Test
    void sameAccountAndIsinSelectsTheSourceFolioInsteadOfTheFirstFund() throws Exception {
        long secondFund = createFund(42, ownedAccountId(), "TESTISIN", "0002");
        upload(row(1).replace(",0001,", ",0002,"), 204);
        assertThat(repositories.transactions(42).countByMutualFundId(secondFund)).isEqualTo(1);
        assertThat(repositories.transactions(42).countByMutualFundId(ownedFund)).isEqualTo(1);
        assertThat(repositories.funds(42).findById(ownedFund).getFolioNumber()).isEqualTo("0001");
        assertThat(repositories.transactions(43).count()).isEqualTo(1);
        assertLastExecution("COMPLETED", 1, 0);
    }

    @Test
    void sameIsinAndFolioInASecondAccountUsesThatAccountsFund() throws Exception {
        long secondFund = createFund(42, "SECOND-ACCOUNT", "TESTISIN");
        upload(row(1).replace("SYNTHETIC", "SECOND-ACCOUNT"), 204);
        assertThat(repositories.transactions(42).countByMutualFundId(secondFund)).isEqualTo(1);
        assertThat(repositories.transactions(42).countByMutualFundId(ownedFund)).isEqualTo(1);
        assertThat(repositories.funds(42).count()).isEqualTo(2);
        assertLastExecution("COMPLETED", 1, 0);
    }

    @Test
    void newFoliosOfTheSameIsinAreCreatedSeparatelyAndReusedAcrossBatches() throws Exception {
        upload(file(251, i -> row(i).replace(",0001,", i % 2 == 0 ? ",0002," : ",0003,")), 204);
        List<MutualFund> funds = repositories.funds(42).findByBrokerAccountId(ownedAccountId(), new PageRequest(0, 10));
        assertThat(funds).extracting(MutualFund::getFolioNumber).containsExactly("0001", "0003", "0002");
        for (MutualFund fund : funds) {
            long expected = switch (fund.getFolioNumber()) {
                case "0002" -> 125;
                case "0003" -> 126;
                default -> 1;
            };
            assertThat(repositories.transactions(42).countByMutualFundId(fund.getMutualFundId())).isEqualTo(expected);
        }
        assertThat(repositories.transactions(43).count()).isEqualTo(1);
        assertLastExecution("COMPLETED", 1, 0);
    }

    @Test
    void sameIsinInAnotherAccountDoesNotPreventCreatingAMissingFundHere() throws Exception {
        long otherFund = createFund(42, "SECOND-ACCOUNT", "SECOND-ISIN");
        upload(row(1).replace("TESTISIN", "SECOND-ISIN"), 204);
        List<MutualFund> funds = repositories.funds(42).findByBrokerAccountId(ownedAccountId(), new PageRequest(0, 10));
        MutualFund created = funds.stream().filter(fund -> "SECOND-ISIN".equals(fund.getIsin())).findFirst().orElseThrow();
        assertThat(repositories.transactions(42).countByMutualFundId(created.getMutualFundId())).isEqualTo(1);
        assertThat(repositories.transactions(42).countByMutualFundId(otherFund)).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"duplicate-fund", "ambiguous-account", "unknown-folio", "plan-conflict"})
    void lateIdentityFailureRollsBackNewFundsAndTransactionsAndAllowsCorrectedRetry(String scenario) throws Exception {
        long problemId;
        String error;
        switch (scenario) {
            case "duplicate-fund" -> {
                problemId = createFund(42, ownedAccountId(), "TESTISIN", "0001");
                error = "AMBIGUOUS_FUND";
            }
            case "ambiguous-account" -> {
                MutualFundBrokerAccount account = new MutualFundBrokerAccount();
                account.setBrokerName("Another broker");
                account.setAccountId("AMBIGUOUS-CLIENT");
                repositories.brokers(42).save(account);
                problemId = account.getId();
                account = new MutualFundBrokerAccount();
                account.setBrokerName("Zerodha Coin");
                account.setAccountId("AMBIGUOUS-CLIENT");
                repositories.brokers(42).save(account);
                error = "AMBIGUOUS_ACCOUNT";
            }
            case "unknown-folio" -> {
                problemId = createFund(42, ownedAccountId(), "INCOMPLETE-ISIN", null);
                error = "INCOMPLETE_FUND_IDENTITY";
            }
            default -> {
                problemId = ownedFund;
                jdbc.update("UPDATE mutual_fund SET plan='Regular' WHERE mutual_fund_id=?", problemId);
                error = "FUND_PLAN_CONFLICT";
            }
        }
        long initialFunds = repositories.funds(42).count();
        String csv = file(251, i -> {
            if (i != 151) return row(i).replace("TESTISIN", "NEWISIN");
            return switch (scenario) {
                case "ambiguous-account" -> row(i).replace("SYNTHETIC", "AMBIGUOUS-CLIENT");
                case "unknown-folio" -> row(i).replace("TESTISIN", "INCOMPLETE-ISIN");
                default -> row(i);
            };
        });
        upload(csv, 500);
        assertThat(repositories.funds(42).count()).isEqualTo(initialFunds);
        assertThat(repositories.funds(42).findByIsin("NEWISIN")).isEmpty();
        assertThat(repositories.transactions(42).count()).isEqualTo(1);
        assertThat(repositories.transactions(43).count()).isEqualTo(1);
        assertLastExecution("FAILED", 0, 1);
        String failure = jdbc.queryForObject("SELECT exit_message FROM batch_step_execution ORDER BY step_execution_id DESC LIMIT 1", String.class);
        assertThat(failure).contains(error).doesNotContain("SYNTHETIC", "TESTISIN", "AMBIGUOUS-CLIENT", "INCOMPLETE-ISIN");
        switch (scenario) {
            case "duplicate-fund" -> repositories.funds(42).deleteById(problemId);
            case "ambiguous-account" -> repositories.brokers(42).deleteById(problemId);
            case "unknown-folio" -> jdbc.update("UPDATE mutual_fund SET folio_number='0001' WHERE mutual_fund_id=?", problemId);
            default -> jdbc.update("UPDATE mutual_fund SET plan='Direct' WHERE mutual_fund_id=?", problemId);
        }
        upload(csv, 204);
        assertThat(repositories.transactions(42).count()).isEqualTo(252);
        assertThat(repositories.transactions(42).countByMutualFundId(
                repositories.funds(42).findByIsin("NEWISIN").orElseThrow().getMutualFundId())).isEqualTo(250);
        assertThat(jdbc.queryForList("SELECT status FROM batch_job_execution ORDER BY job_execution_id", String.class))
                .containsExactly("FAILED", "COMPLETED");
        assertLastExecution("COMPLETED", 1, 0);
        assertStagingRemoved();
    }

    @Test
    void realWriterAndRepositoryRejectForgedForeignFundIdsAndRollBackPriorWrites() {
        CoinRecordMutualFundTxnWriter writer = new CoinRecordMutualFundTxnWriter(repositories.transactions(42), candles);
        TransactionTemplate transaction = new TransactionTemplate(new JdbcTransactionManager(jdbc.getDataSource()));
        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> writer.write(new Chunk<>(
                transaction(ownedFund, "valid"), transaction(foreignFund, "forged")))))
                .hasMessage("COIN_WRITE_FAILED: DATABASE_OR_INPUT_FAILURE").hasNoCause();
        assertThat(repositories.transactions(42).count()).isEqualTo(1);
        assertThat(repositories.transactions(43).count()).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"synthetic.csv", "../../synthetic.csv", "C:\\fakepath\\synthetic.csv"})
    void completedFilenameIsRejectedEvenWithDifferentBytesAndNewStaging(String filename) throws Exception {
        upload(row(1), 204);
        long sequence = sequenceValue();
        upload(filename, row(2), 409);
        assertThat(repositories.transactions(42).count()).isEqualTo(2);
        assertThat(sequenceValue()).isEqualTo(sequence);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM batch_job_instance", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM batch_job_execution", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT parameter_name FROM batch_job_execution_params WHERE identifying='Y' ORDER BY parameter_name", String.class))
                .containsExactly("LOGGED_IN_USER", "filename", "uploadId");
        assertThat(jdbc.queryForObject("SELECT parameter_value FROM batch_job_execution_params WHERE parameter_name='filename'", String.class))
                .isEqualTo("synthetic.csv");
        assertThat(jdbc.queryForObject("SELECT identifying FROM batch_job_execution_params WHERE parameter_name='inputFile'", String.class))
                .isEqualTo("N");
        assertUnchangedMastersAndForeignData();
        assertStagingRemoved();
    }

    @Test
    void differentFilenameCreatesANewInstanceAndSkipsOverlappingRows() throws Exception {
        upload(row(1), 204);
        upload("another.csv", row(1), 204);
        assertThat(repositories.transactions(42).count()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM batch_job_instance", Integer.class)).isEqualTo(2);
        assertStagingRemoved();
    }

    @Test
    void duplicateRowsWithinOneFileProduceOnlyOneTransaction() throws Exception {
        upload(row(1) + row(1), 204);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM mutual_fund_txn WHERE mutual_fund_id=? AND exchange_order_id='00001'",
                Integer.class, ownedFund)).isEqualTo(1);
        assertStagingRemoved();
    }

    @Test
    void theSameFilenameIsIndependentForEachAuthenticatedOwner() throws Exception {
        upload(row(1), 204);
        AccountPrincipal principal = new AccountPrincipal(new LoginAccount(43L, "synthetic-other", "unused",
                true, true, true, true, Set.of("ROLE_USER")));
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities()));
        upload(row(1), 204);
        upload(row(1), 409);
        assertThat(repositories.transactions(42).count()).isEqualTo(2);
        assertThat(repositories.transactions(43).count()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM batch_job_instance", Integer.class)).isEqualTo(2);
        assertStagingRemoved();
    }

    @ParameterizedTest
    @ValueSource(strings = {"STARTED", "UNKNOWN", "ABANDONED"})
    void runningOrUnsafeInstanceCannotBeRelaunched(String existingStatus) throws Exception {
        upload(row(1).replace("01/12/2026", "bad-date"), 500);
        // Synthetic metadata states exercise Spring Batch's restart checks without a live service.
        jdbc.update("UPDATE batch_job_execution SET status=?", existingStatus);
        upload(row(1), 409);
        assertThat(repositories.transactions(42).count()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM batch_job_execution", Integer.class)).isEqualTo(1);
        assertStagingRemoved();
    }

    @Test
    void fileHistoryUndoAndReloadPreserveSourceOutcomesAndCreatorOwnership() throws Exception {
        upload("A.csv", row(1) + processingRow(9) + row(1) + row(2), 204);
        long first = uploadId("A.csv");
        com.trading.model.coin.CoinUploadFile original = uploads.find(42, first);
        assertThat(original.totalRows()).isEqualTo(4);
        assertThat(original.postedRows()).isEqualTo(2);
        assertThat(original.processingRows()).isEqualTo(1);
        assertThat(original.duplicateRows()).isEqualTo(1);
        String sourceJson = jdbc.queryForObject("SELECT row_details::text FROM coin_upload_file_dtls WHERE upload_id=?", String.class, first);
        assertThat(uploads.rows(42, first, "IGNORED_PROCESSING", PageRequest.of(0, 20))).singleElement().satisfies(ignored -> {
            assertThat(ignored.source().get("status")).isEqualTo("PROCESSING");
            assertThat(ignored.source().get("clientId")).isEqualTo("UNKNOWN");
            assertThat(ignored.transactionId()).isNull();
        });
        assertThat(uploads.rows(42, first, "DUPLICATE_SKIPPED", PageRequest.of(0, 20))).singleElement()
                .satisfies(duplicate -> assertThat(duplicate.duplicateOfRowNumber()).isEqualTo(1));
        upload("B.csv", row(1) + row(3), 204);
        long second = uploadId("B.csv");
        assertThat(uploads.find(42, second).postedRows()).isEqualTo(1);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/coin-uploads/{id}/undo", second))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.status").value("CANCELLED_BY_USER"));
        assertThat(repositories.transactions(42).count()).isEqualTo(3); // manual + A's two orders
        assertThat(repositories.transactions(42).findByUploadId(second, PageRequest.of(0, 20))).singleElement()
                .satisfies(txn -> assertThat(txn.getStatus()).isEqualTo("CANCELLED_BY_USER"));
        com.trading.model.coin.CoinUploadFile cancelled = uploads.undo(42, first);
        assertThat(uploads.undo(42, first).cancelledAt()).isEqualTo(cancelled.cancelledAt());
        assertThat(repositories.transactions(42).count()).isEqualTo(1); // manual remains
        assertThat(repositories.transactions(43).count()).isEqualTo(1);
        assertThat(repositories.transactions(42).getSummary().getTotalValue()).isEqualByComparingTo("10");
        assertThat(repositories.transactions(42).getFundInvestments().getFirst().totalInvested()).isEqualByComparingTo("10");
        assertThat(new com.trading.repository.impl.MutualFundTxnRepositoryImpl(jdbc).count()).isEqualTo(2);
        assertThat(new com.trading.repository.impl.JdbcAnalyticsRepository(jdbc).findPortfolio(42, null, null).totalInvested()).isEqualByComparingTo("10");
        assertThat(jdbc.queryForObject("SELECT row_details::text FROM coin_upload_file_dtls WHERE upload_id=?", String.class, first)).isEqualTo(sourceJson);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/coin-uploads/{id}/rows", first).param("size", "1").param("page", "1"))
                .andExpect(status().isOk()).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.content[0].rowNumber").value(2))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.totalElements").value(4));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/coin-uploads/{id}/transactions", first))
                .andExpect(status().isOk()).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.totalElements").value(2))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.content[0].status").value("CANCELLED_BY_USER"));
        assertThat(uploads.rows(42, second, "DUPLICATE_SKIPPED", PageRequest.of(0, 20)).getFirst().transactionStatus()).isEqualTo("CANCELLED_BY_USER");
        upload("A.csv", row(1) + processingRow(9) + row(1) + row(2), 204);
        long reloaded = uploadId("A.csv");
        assertThat(reloaded).isNotEqualTo(first);
        assertThat(uploads.find(42, reloaded).previousUploadId()).isEqualTo(first);
        assertThat(uploads.find(42, reloaded).postedRows()).isEqualTo(2);
        assertThat(repositories.transactions(42).count()).isEqualTo(3);
        assertThat(uploads.find(42, first).status()).isEqualTo("CANCELLED_BY_USER");
    }

    @Test
    void duplicatesAfterWriterFlushAndZeroPostingFilesRetainCompleteHistory() throws Exception {
        upload("large.csv", file(105, PostgresCoinPersistenceIntegrationTest::row) + row(1), 204);
        long large = uploadId("large.csv");
        assertThat(uploads.find(42, large).postedRows()).isEqualTo(105);
        assertThat(uploads.rows(42, large, "DUPLICATE_SKIPPED", PageRequest.of(0, 20)).getFirst().duplicateOfRowNumber()).isEqualTo(1);
        upload("duplicates.csv", row(1) + row(2), 204);
        long duplicates = uploadId("duplicates.csv");
        assertThat(uploads.find(42, duplicates).postedRows()).isZero();
        assertThat(uploads.find(42, duplicates).duplicateRows()).isEqualTo(2);
        uploads.undo(42, duplicates);
        assertThat(repositories.transactions(42).count()).isEqualTo(106);
        upload("processing.csv", processingRow(1), 204);
        long processing = uploadId("processing.csv");
        assertThat(uploads.find(42, processing).postedRows()).isZero();
        assertThat(uploads.find(42, processing).processingRows()).isEqualTo(1);
        uploads.undo(42, processing);
        assertThat(uploads.rows(42, processing, null, PageRequest.of(0, 20))).hasSize(1);
    }

    @Test
    void changedOrderDetailsRollbackTheWholeFileAndRetryReusesTheUpload() throws Exception {
        upload("conflict.csv", file(105, PostgresCoinPersistenceIntegrationTest::row) + row(1).replace("123.45", "123.46"), 500);
        long failed = uploadId("conflict.csv");
        assertThat(uploads.find(42, failed).status()).isEqualTo("FAILED");
        assertThat(uploads.find(42, failed).totalRows()).isNull();
        assertThat(repositories.transactions(42).count()).isEqualTo(1);
        upload("conflict.csv", row(1), 204);
        assertThat(uploadId("conflict.csv")).isEqualTo(failed);
        assertThat(uploads.find(42, failed).postedRows()).isEqualTo(1);
        upload("changed.csv", row(2) + row(1).replace("123.45", "123.46"), 500);
        assertThat(repositories.transactions(42).count()).isEqualTo(2);
        uploads.finishAttempt(42, new com.trading.model.coin.CoinUploadAttempt(failed, 2), null, null, false); // later bookkeeping failure must not overwrite a commit
        assertThat(uploads.find(42, failed).status()).isEqualTo("COMPLETED");
    }

    @Test
    void importedTransactionsCannotBeEditedDeletedOrForgedThroughManualRequests() throws Exception {
        upload(row(1), 204);
        long id = repositories.transactions(42).findByUploadId(uploadId("synthetic.csv"), PageRequest.of(0, 20)).getFirst().getMutualFundTxnId();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/mutual-fund-txns/{id}", id)).andExpect(status().isConflict());
        MutualFundTxn txn = repositories.transactions(42).findById(id);
        txn.setSourceUploadId(null);
        assertThatThrownBy(() -> repositories.transactions(42).update(txn)).isInstanceOf(com.trading.repository.CoinUploadStateException.class);
        MutualFundTxn manual = transaction(ownedFund, "forged");
        manual.setStatus("CANCELLED_BY_USER");
        assertThatThrownBy(() -> repositories.transactions(42).save(manual)).isInstanceOf(com.trading.repository.CoinUploadStateException.class);
        uploads.undo(42, uploadId("synthetic.csv"));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/mutual-fund-txns/{id}", id)).andExpect(status().isConflict());
    }

    @Test
    void foreignFilesAndInvalidHistoryRequestsAreRejected() throws Exception {
        upload(row(1), 204);
        long id = uploadId("synthetic.csv");
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/coin-uploads/{id}/rows", id).param("outcome", "invalid")).andExpect(status().isBadRequest());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/coin-uploads").param("size", "101")).andExpect(status().isBadRequest());
        AccountPrincipal foreign = new AccountPrincipal(new LoginAccount(43L, "other", "unused", true, true, true, true, Set.of("ROLE_USER")));
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(foreign, null, foreign.getAuthorities()));
        for (String suffix : List.of("", "/rows", "/transactions")) {
            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/coin-uploads/" + id + suffix)).andExpect(status().isNotFound());
        }
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/coin-uploads/{id}/undo", id)).andExpect(status().isNotFound());
        assertThat(uploads.find(42, id).status()).isEqualTo("COMPLETED");
    }

    @Test
    void mismatchedProvenanceRejectsUndoWithoutPartiallyCancelling() throws Exception {
        upload(row(1) + row(2), 204);
        long id = uploadId("synthetic.csv");
        jdbc.update("DELETE FROM mutual_fund_txn WHERE source_upload_id=? AND exchange_order_id='00001'", id);
        assertThatThrownBy(() -> uploads.undo(42, id)).isInstanceOf(com.trading.repository.CoinUploadStateException.class);
        assertThat(uploads.find(42, id).status()).isEqualTo("COMPLETED");
        assertThat(repositories.transactions(42).findByUploadId(id, PageRequest.of(0, 20)).getFirst().getStatus()).isEqualTo("COMPLETE");
    }

    @Test
    void concurrentImportCannotBypassOwnerLockAndRetryFindsCommittedDuplicate() throws Exception {
        java.util.concurrent.CountDownLatch writing = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        org.mockito.Mockito.when(candles.resolveCandleIds(org.mockito.ArgumentMatchers.any())).thenAnswer(call -> {
            writing.countDown();
            if (!release.await(10, java.util.concurrent.TimeUnit.SECONDS)) throw new IllegalStateException("Test timed out");
            return com.trading.model.result.BenchmarkCandleIds.EMPTY;
        });
        String header = "client_id,isin,scheme_name,plan,transaction_mode,settlement_id,trade_date,ordered_at,folio_number,amount,units,nav,status,exchange_order_id,remarks,tag\n";
        Path input = Files.writeString(directory.resolve("parallel.csv"), header + row(1));
        CoinTransactionUploadJobService first = new CoinTransactionUploadJobService(jdbc.getDataSource(), repositories, candles);
        CoinTransactionUploadJobService second = new CoinTransactionUploadJobService(jdbc.getDataSource(), repositories, candles);
        try (java.util.concurrent.ExecutorService executor = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            java.util.concurrent.Future<org.springframework.batch.core.job.JobExecution> result = executor.submit(() -> first.runFile(input, "parallel-A.csv", 42));
            try {
                assertThat(writing.await(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
                assertThatThrownBy(() -> second.runFile(input, "parallel-B.csv", 42)).isInstanceOf(com.trading.coin.service.CoinUploadConflictException.class);
                assertThatThrownBy(() -> uploads.undo(42, uploadId("parallel-A.csv"))).isInstanceOf(com.trading.repository.CoinUploadStateException.class);
                // A separate owner does not share the lock.
                assertThat(uploads.reserve(43, "other.csv", "test-hash").uploadId()).isPositive();
            } finally { release.countDown(); }
            assertThat(result.get(10, java.util.concurrent.TimeUnit.SECONDS).getStatus()).isEqualTo(org.springframework.batch.core.BatchStatus.COMPLETED);
        }
        assertThat(second.runFile(input, "parallel-B.csv", 42).getStatus()).isEqualTo(org.springframework.batch.core.BatchStatus.COMPLETED);
        assertThat(uploads.find(42, uploadId("parallel-B.csv")).duplicateRows()).isEqualTo(1);
        assertThat(repositories.transactions(42).count()).isEqualTo(2);
    }

    @Test
    void attemptTokensProtectRetriesAndUnknownOutcomesBlockReplay() {
        com.trading.model.coin.CoinUploadAttempt first = uploads.reserve(42, "retry.csv", "one");
        uploads.finishAttempt(42, first, 100L, 101L, true);
        com.trading.model.coin.CoinUploadAttempt retry = uploads.reserve(42, "retry.csv", "two");
        assertThat(retry.uploadId()).isEqualTo(first.uploadId());
        assertThat(retry.attemptNumber()).isEqualTo(first.attemptNumber() + 1);
        uploads.finishAttempt(42, first, 100L, 101L, true);
        assertThat(uploads.find(42, retry.uploadId()).status()).isEqualTo("RESERVED");
        uploads.finishAttempt(42, retry, 100L, 102L, false);
        assertThat(uploads.find(42, retry.uploadId()).status()).isEqualTo("RECOVERY_REQUIRED");
        assertThat(jdbc.queryForObject("SELECT latest_job_execution_id FROM coin_upload_file_dtls WHERE upload_id=?", Long.class, retry.uploadId())).isEqualTo(102L);
        assertThatThrownBy(() -> uploads.reserve(42, "retry.csv", "three")).isInstanceOf(com.trading.repository.CoinUploadStateException.class);
        assertThatThrownBy(() -> uploads.undo(42, retry.uploadId())).isInstanceOf(com.trading.repository.CoinUploadStateException.class);
    }

    @Test
    void defaultUploadLimitRetainsIgnoredRowsWithPagedJsonReads() throws Exception {
        String header = "client_id,isin,scheme_name,plan,transaction_mode,settlement_id,trade_date,ordered_at,folio_number,amount,units,nav,status,exchange_order_id,remarks,tag\n";
        String ignored = processingRow(1);
        long dataRows = (10 * 1024 * 1024 - header.getBytes(StandardCharsets.UTF_8).length) / ignored.getBytes(StandardCharsets.UTF_8).length;
        Path file = directory.resolve("capacity.csv");
        try (java.io.BufferedWriter writer = Files.newBufferedWriter(file)) {
            writer.write(header);
            for (long row = 0; row < dataRows; row++) writer.write(ignored);
        }
        java.util.concurrent.atomic.LongAccumulator peakHeap = new java.util.concurrent.atomic.LongAccumulator(Math::max, 0);
        long started = System.nanoTime();
        try (java.util.concurrent.ScheduledExecutorService monitor = java.util.concurrent.Executors.newSingleThreadScheduledExecutor()) {
            monitor.scheduleAtFixedRate(() -> peakHeap.accumulate(java.lang.management.ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed()),
                    0, 10, java.util.concurrent.TimeUnit.MILLISECONDS);
            org.springframework.batch.core.job.JobExecution execution = new CoinTransactionUploadJobService(jdbc.getDataSource(), repositories, candles)
                    .runFile(file, "capacity.csv", 42);
            assertThat(execution.getStatus()).isEqualTo(org.springframework.batch.core.BatchStatus.COMPLETED);
            monitor.shutdown();
        }
        long elapsedMillis = java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        long id = uploadId("capacity.csv");
        assertThat(uploads.find(42, id).processingRows()).isEqualTo(dataRows);
        assertThat(uploads.find(42, id).postedRows()).isZero();
        assertThat(repositories.transactions(42).count()).isEqualTo(1);
        long readStart = System.nanoTime();
        assertThat(uploads.rows(42, id, "IGNORED_PROCESSING", PageRequest.of((dataRows - 1) / 20, 20))).isNotEmpty();
        long readMillis = java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - readStart);
        long jsonBytes = jdbc.queryForObject("SELECT octet_length(row_details::text) FROM coin_upload_file_dtls WHERE upload_id=?", Long.class, id);
        System.out.println("Coin synthetic capacity: inputBytes=" + Files.size(file) + ", rows=" + dataRows
                + ", jsonBytes=" + jsonBytes + ", observedJvmHeapBytes=" + peakHeap.get()
                + ", importMillis=" + elapsedMillis + ", lastPageMillis=" + readMillis);
    }

    private long uploadId(String filename) {
        return jdbc.queryForObject("SELECT MAX(upload_id) FROM coin_upload_file_dtls WHERE owner_user_id=42 AND original_filename=?", Long.class, filename);
    }

    private void upload(String csv, int expectedStatus) throws Exception {
        upload("synthetic.csv", csv, expectedStatus);
    }

    private void upload(String filename, String csv, int expectedStatus) throws Exception {
        String header = "client_id,isin,scheme_name,plan,transaction_mode,settlement_id,trade_date,ordered_at,"
                + "folio_number,amount,units,nav,status,exchange_order_id,remarks,tag\n";
        MockMultipartFile file = new MockMultipartFile("file", filename, "text/csv", (header + csv).getBytes(StandardCharsets.UTF_8));
        mvc.perform(multipart("/api/mutual-fund-txns/zerodha-upload").file(file)
                        .param("ownerUserId", "43").param("LOGGED_IN_USER", "43"))
                .andExpect(status().is(expectedStatus));
    }

    private long createFund(long owner, String client, String isin) {
        MutualFundBrokerAccount account = new MutualFundBrokerAccount();
        account.setBrokerName("Zerodha Coin");
        account.setAccountId(client);
        repositories.brokers(owner).save(account);
        return createFund(owner, account.getId(), isin, "0001");
    }

    private long ownedAccountId() {
        return repositories.funds(42).findById(ownedFund).getBrokerAccountId();
    }

    private long createFund(long owner, long accountId, String isin, String folio) {
        MutualFund fund = new MutualFund();
        fund.setBrokerAccountId(accountId);
        fund.setMutualFundName("Synthetic fund");
        fund.setIsin(isin);
        fund.setPlan("Direct");
        fund.setFolioNumber(folio);
        return repositories.funds(owner).save(fund).getMutualFundId();
    }

    private void assertUnchangedMastersAndForeignData() {
        assertThat(repositories.brokers(42).count()).isEqualTo(1);
        assertThat(repositories.funds(42).count()).isEqualTo(1);
        assertThat(repositories.funds(42).findById(ownedFund).getFolioNumber()).isEqualTo("0001");
        assertThat(repositories.transactions(43).count()).isEqualTo(1);
        assertThat(repositories.transactions(43).findAll(new PageRequest(0, 10))).singleElement()
                .satisfies(txn -> assertThat(txn.getExchangeOrderId()).isEqualTo("prior-foreign"));
    }

    private void assertLastExecution(String expected, int commits, int rollbacks) {
        assertThat(jdbc.queryForObject("SELECT status FROM batch_job_execution ORDER BY job_execution_id DESC LIMIT 1", String.class)).isEqualTo(expected);
        assertThat(jdbc.queryForObject("SELECT commit_count FROM batch_step_execution ORDER BY step_execution_id DESC LIMIT 1", Integer.class)).isEqualTo(commits);
        assertThat(jdbc.queryForObject("SELECT rollback_count FROM batch_step_execution ORDER BY step_execution_id DESC LIMIT 1", Integer.class)).isEqualTo(rollbacks);
        assertThat(jdbc.queryForList("SELECT DISTINCT parameter_value FROM batch_job_execution_params WHERE parameter_name='LOGGED_IN_USER'", String.class)).containsExactly("42");
    }

    private void assertStagingRemoved() throws Exception {
        try (Stream<Path> files = Files.list(directory)) { assertThat(files).isEmpty(); }
        for (String path : jdbc.queryForList("SELECT parameter_value FROM batch_job_execution_params WHERE parameter_name='inputFile'", String.class)) {
            assertThat(Path.of(path)).doesNotExist();
        }
    }

    private long sequenceValue() {
        return jdbc.queryForObject("SELECT last_value FROM mutual_fund_txn_mutual_fund_txn_id_seq", Long.class);
    }

    private static MutualFundTxnOutbound transaction(long fund, String order) {
        MutualFundTxnOutbound txn = new MutualFundTxnOutbound();
        txn.setMutualFundId(fund);
        txn.setTransactionType(TransactionType.BUY);
        txn.setTxnDate(LocalDateTime.of(2026, 11, 29, 10, 0));
        txn.setAmount(new BigDecimal("10.00"));
        txn.setUnits(BigDecimal.ONE);
        txn.setAvgPrice(BigDecimal.TEN);
        txn.setStatus("COMPLETE");
        txn.setExchangeOrderId(order);
        return txn;
    }

    private static String file(int rows, IntFunction<String> mapper) {
        return IntStream.rangeClosed(1, rows).mapToObj(mapper).collect(Collectors.joining());
    }

    private static String row(int i) {
        return "SYNTHETIC,TESTISIN,Example,Direct,BUY,00001,01/12/2026,03:55 PM,0001,123.45,1.234567,100.123456,COMPLETE,"
                + String.format("%05d", i) + ",\"synthetic, remark\",\"{\"\"tag\"\":\"\"sample\"\"}\"\n";
    }

    private static String processingRow(int i) {
        return row(i).replace(",COMPLETE,", ",PROCESSING,")
                .replace("SYNTHETIC,TESTISIN,", "UNKNOWN,MISSING,")
                .replace(",123.45,1.234567,100.123456,", ",,,,");
    }
}
