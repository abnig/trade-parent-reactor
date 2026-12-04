package com.trading.upload;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.trading.coin.service.CoinTransactionUploadJobService;
import com.trading.coin.service.CoinUploadConflictException;
import com.trading.model.LoginAccount;
import com.trading.model.RecoveryAccount;
import com.trading.repository.PasswordRecoveryRepository;
import com.trading.security.AccountPrincipal;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:coin-endpoint;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.username=sa", "spring.datasource.password=",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect",
    "spring.jpa.hibernate.ddl-auto=none", "spring.flyway.enabled=false",
    "spring.servlet.multipart.max-file-size=1KB"
})
@AutoConfigureMockMvc
class CoinUploadEndpointTest {
    private static final String ROUTE = "/api/mutual-fund-txns/zerodha-upload";
    @TempDir static Path directory;
    @Autowired MockMvc mvc;
    @MockitoBean CoinTransactionUploadJobService jobs;
    @MockitoBean PasswordRecoveryRepository recovery;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry properties) {
        properties.add("app.upload.zerodha-transactions-directory", () -> directory.toString());
    }

    @BeforeEach
    void session() {
        RecoveryAccount account = mock(RecoveryAccount.class);
        when(account.eligible()).thenReturn(true);
        when(account.credentialVersion()).thenReturn(0L);
        when(recovery.account(42L)).thenReturn(Optional.of(account));
    }

    @Test
    void multipartRequestReachesJobWithSessionOwnerAndReturns204OnlyAfterCompletion() throws Exception {
        when(jobs.runFile(any(), eq("test.csv"), eq(42L))).thenAnswer(call -> {
            Path path = call.getArgument(0);
            assertThat(path.getParent()).isEqualTo(directory);
            assertThat(Files.readString(path)).isEqualTo("synthetic csv");
            return execution(BatchStatus.COMPLETED);
        });
        mvc.perform(multipart(ROUTE).file(file("synthetic csv"))
                        .param("LOGGED_IN_USER", "999").with(user(principal())).with(csrf()))
                .andExpect(status().isNoContent()).andExpect(content().string(""));
        verify(jobs).runFile(any(), eq("test.csv"), eq(42L));
        assertNoStagedFiles();
    }

    @Test
    void requiresAuthenticationAndCsrfBeforeStagingOrLaunching() throws Exception {
        mvc.perform(multipart(ROUTE).file(file("csv")).with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(multipart(ROUTE).file(file("csv")).with(user(principal())))
                .andExpect(status().isForbidden());
        verifyNoInteractions(jobs);
        assertNoStagedFiles();
    }

    @Test
    void rejectsMissingEmptyAndOversizedFiles() throws Exception {
        mvc.perform(multipart(ROUTE).with(user(principal())).with(csrf())).andExpect(status().isBadRequest());
        mvc.perform(multipart(ROUTE).file(file("")).with(user(principal())).with(csrf()))
                .andExpect(status().isBadRequest());
        mvc.perform(multipart(ROUTE).file(file("x".repeat(1025))).with(user(principal())).with(csrf()))
                .andExpect(status().isContentTooLarge());
        verifyNoInteractions(jobs);
        assertNoStagedFiles();
    }

    @Test
    void failedJobIsAnHttpErrorAndStagedFileIsRemoved() throws Exception {
        JobExecution failed = execution(BatchStatus.FAILED);
        when(jobs.runFile(any(), anyString(), anyLong())).thenReturn(failed);
        mvc.perform(multipart(ROUTE).file(file("csv")).with(user(principal())).with(csrf()))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("The Coin upload job did not complete."));
        assertNoStagedFiles();
    }

    @Test
    void completedFilenameConflictReturns409AndRemovesStaging() throws Exception {
        when(jobs.runFile(any(), eq("test.csv"), eq(42L)))
                .thenThrow(new CoinUploadConflictException("A Coin upload with this filename has already completed."));
        mvc.perform(multipart(ROUTE).file(file("csv")).with(user(principal())).with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("A Coin upload with this filename has already completed."));
        assertNoStagedFiles();
    }

    private static AccountPrincipal principal() {
        return new AccountPrincipal(new LoginAccount(42, "synthetic", "unused", true, true, true, true, Set.of("ROLE_USER")));
    }

    private static MockMultipartFile file(String text) {
        return new MockMultipartFile("file", "../../test.csv", "text/csv", text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static JobExecution execution(BatchStatus status) {
        JobExecution execution = mock(JobExecution.class);
        when(execution.getStatus()).thenReturn(status);
        return execution;
    }

    private static void assertNoStagedFiles() throws Exception {
        try (Stream<Path> files = Files.list(directory)) { assertThat(files).isEmpty(); }
    }
}
