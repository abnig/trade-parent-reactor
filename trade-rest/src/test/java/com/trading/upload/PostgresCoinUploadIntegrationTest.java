package com.trading.upload;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.util.unit.DataSize;

import com.trading.coin.service.CoinTransactionUploadJobService;
import com.trading.controller.MutualFundTxnController;
import com.trading.exception.GlobalExceptionHandler;
import com.trading.model.LoginAccount;
import com.trading.repository.MutualFundBrokerAccountRepository;
import com.trading.repository.MutualFundRepository;
import com.trading.repository.MutualFundTxnRepository;
import com.trading.repository.UserPortfolioRepositoryFactory;
import com.trading.security.AccountPrincipal;
import com.trading.support.PostgresTestDatabase;
import com.trading.validation.MutualFundReferenceValidator;

class PostgresCoinUploadIntegrationTest {
    @TempDir Path directory;

    @AfterEach
    void clearPrincipal() { SecurityContextHolder.clearContext(); }

    @Test
    void multipartRequestRunsTheProductionCoinJobAndStoresItsFailureInPostgres() throws Exception {
        DriverManagerDataSource source = PostgresTestDatabase.dataSource("coin_upload_test");
        JdbcTemplate jdbc = new JdbcTemplate(source);
        jdbc.execute("DROP SCHEMA public CASCADE");
        jdbc.execute("CREATE SCHEMA public");
        new ResourceDatabasePopulator(new ClassPathResource("db/migration/V2__spring_batch_schema.sql"))
                .execute(source);
        UserPortfolioRepositoryFactory repositories = mock(UserPortfolioRepositoryFactory.class);
        MutualFundBrokerAccountRepository brokers = mock(MutualFundBrokerAccountRepository.class);
        when(repositories.brokers(42L)).thenReturn(brokers);
        when(repositories.funds(42L)).thenReturn(mock(MutualFundRepository.class));
        when(repositories.transactions(42L)).thenReturn(mock(MutualFundTxnRepository.class));
        com.trading.repository.CoinUploadRepository uploads = mock(com.trading.repository.CoinUploadRepository.class);
        when(uploads.reserve(org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString()))
                .thenReturn(new com.trading.model.coin.CoinUploadAttempt(1L, 1L));
        when(uploads.find(42L, 1L)).thenReturn(new com.trading.model.coin.CoinUploadFile(0L, "sample.csv", null, "FAILED", null, null, null, null, null, null, null, null));
        ZerodhaTransactionUploadService service = new ZerodhaTransactionUploadService(directory, DataSize.ofKilobytes(10),
                new CoinTransactionUploadJobService(source, repositories, org.mockito.Mockito.mock(com.trading.repository.market.MutualFundCandleService.class, invocation -> com.trading.model.result.BenchmarkCandleIds.EMPTY), uploads));
        org.springframework.test.web.servlet.MockMvc mvc = MockMvcBuilders.standaloneSetup(new MutualFundTxnController(
                mock(MutualFundTxnRepository.class), mock(MutualFundReferenceValidator.class), service, org.mockito.Mockito.mock(com.trading.repository.market.MutualFundCandleService.class, invocation -> com.trading.model.result.BenchmarkCandleIds.EMPTY)))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        AccountPrincipal principal = new AccountPrincipal(new LoginAccount(42L, "synthetic", "unused",
                true, true, true, true, Set.of("ROLE_USER")));
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities()));

        // A missing account must produce job failure through the HTTP layer.
        MockMultipartFile file = new MockMultipartFile("file", "sample.csv", "text/csv",
                ("client_id,isin,scheme_name,plan,transaction_mode,settlement_id,trade_date,ordered_at,"
                        + "folio_number,amount,units,nav,status,exchange_order_id,remarks,tag\n"
                        + "SYNTHETIC,TESTISIN,Example,Direct,BUY,001,30/11/2026,10:00 AM,0001,10,1,10,COMPLETE,0002,example,tag\n")
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        mvc.perform(multipart("/api/mutual-fund-txns/zerodha-upload").file(file))
                .andExpect(status().isInternalServerError());

        assertThat(jdbc.queryForObject("SELECT job_name FROM batch_job_instance", String.class))
                .isEqualTo("coin-transaction-upload-job");
        assertThat(jdbc.queryForObject("SELECT status FROM batch_job_execution", String.class)).isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("SELECT parameter_value FROM batch_job_execution_params WHERE parameter_name='LOGGED_IN_USER'",
                String.class)).isEqualTo("42");
        String input = jdbc.queryForObject("SELECT parameter_value FROM batch_job_execution_params WHERE parameter_name='inputFile'",
                String.class);
        assertThat(Path.of(input).getParent()).isEqualTo(directory);
        assertThat(Path.of(input)).doesNotExist();
        try (Stream<Path> files = Files.list(directory)) { assertThat(files).isEmpty(); }
        verify(brokers).findbyOwnerUserId(42L);
    }
}
