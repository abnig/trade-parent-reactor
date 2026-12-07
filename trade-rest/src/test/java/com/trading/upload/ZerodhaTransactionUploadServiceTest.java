package com.trading.upload;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.util.unit.DataSize;

import com.trading.coin.service.CoinTransactionUploadJobService;
import com.trading.coin.service.CoinUploadConflictException;

class ZerodhaTransactionUploadServiceTest {
    @TempDir Path directory;
    private final CoinTransactionUploadJobService jobs = mock(CoinTransactionUploadJobService.class);

    @Test
    void stagesUniqueFilesPassesOwnerAndCleansUpAfterSynchronousCompletion() throws Exception {
        List<Path> inputs = new ArrayList<>();
        when(jobs.runFile(any(), eq("outside.csv"), eq(42L))).thenAnswer(call -> {
            Path input = call.getArgument(0);
            assertThat(input.getParent()).isEqualTo(directory);
            assertThat(input.getFileName().toString()).startsWith("coin-").endsWith(".csv");
            assertThat(Files.readString(input)).isEqualTo("synthetic csv");
            inputs.add(input);
            return execution(BatchStatus.COMPLETED);
        });
        ZerodhaTransactionUploadService service = service(100);
        MockMultipartFile file = file("../../outside.csv", "synthetic csv");
        service.upload(file, 42L);
        service.upload(file, 42L);
        assertThat(inputs).hasSize(2).doesNotHaveDuplicates();
        assertThat(inputs).allSatisfy(path -> assertThat(path).doesNotExist());
        assertEmptyDirectory();
    }

    @Test
    void rejectsEmptyOversizedAndUnauthenticatedUploadsWithoutLaunching() {
        ZerodhaTransactionUploadService service = service(4);
        assertFailure(() -> service.upload(file("test.csv", ""), 1), HttpStatus.BAD_REQUEST);
        assertFailure(() -> service.upload(file("test.csv", "12345"), 1), HttpStatus.CONTENT_TOO_LARGE);
        assertFailure(() -> service.upload(file("test.csv", "123"), 0), HttpStatus.UNAUTHORIZED);
        verifyNoInteractions(jobs);
    }

    @Test
    void requiresAUsableFilenameBeforeStagingOrLaunching() throws Exception {
        for (String name : java.util.Arrays.asList(null, "", " ", ".", "..", "folder/", "bad\n.csv", "x".repeat(256))) {
            assertFailure(() -> service(100).upload(file(name, "csv"), 42), HttpStatus.BAD_REQUEST);
        }
        verifyNoInteractions(jobs);
        assertEmptyDirectory();
    }

    @Test
    void passesWindowsBasenameAndMapsBatchIdentityConflictsTo409WithCleanup() throws Exception {
        when(jobs.runFile(any(), eq("Report.csv"), eq(42L)))
                .thenThrow(new CoinUploadConflictException("A Coin upload with this filename has already completed."))
                .thenReturn(execution(BatchStatus.COMPLETED));
        ZerodhaTransactionUploadService service = service(100);
        MockMultipartFile file = file("C:\\fakepath\\Report.csv", "csv");
        assertFailure(() -> service.upload(file, 42), HttpStatus.CONFLICT);
        assertEmptyDirectory();
        service.upload(file, 42);
        assertEmptyDirectory();
    }

    @Test
    void enforcesStreamLimitEvenIfDeclaredSizeIsWrong() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "test.csv", "text/csv", "12345".getBytes()) {
            @Override public long getSize() { return 1; }
        };
        assertFailure(() -> service(4).upload(file, 1), HttpStatus.CONTENT_TOO_LARGE);
        verifyNoInteractions(jobs);
        assertEmptyDirectory();
    }

    @Test
    void removesPartialFilesOnReadFailureAndDoesNotLeakDetails() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "test.csv", "text/csv", "123".getBytes()) {
            @Override public java.io.InputStream getInputStream() throws IOException {
                throw new IOException("private path or source data");
            }
        };
        assertThatThrownBy(() -> service(100).upload(file, 1))
                .isInstanceOf(CoinUploadException.class)
                .hasMessage("Unable to process the Coin upload.").hasNoCause();
        verifyNoInteractions(jobs);
        assertEmptyDirectory();
    }

    @Test
    void reportsBatchAndLaunchFailuresCleansUpAndReleasesTheSlot() throws Exception {
        ZerodhaTransactionUploadService service = service(100);
        JobExecution failed = execution(BatchStatus.FAILED);
        JobExecution completed = execution(BatchStatus.COMPLETED);
        when(jobs.runFile(any(), anyString(), anyLong()))
                .thenReturn(failed)
                .thenThrow(new IllegalStateException("private database row"))
                .thenReturn(completed);
        assertFailure(() -> service.upload(file("test.csv", "csv"), 1), HttpStatus.INTERNAL_SERVER_ERROR);
        assertThatThrownBy(() -> service.upload(file("test.csv", "csv"), 1))
                .isInstanceOf(CoinUploadException.class)
                .hasMessage("Unable to process the Coin upload.").hasNoCause();
        service.upload(file("test.csv", "csv"), 1);
        assertEmptyDirectory();
    }

    @Test
    void rejectsAnotherUploadWhileTheJobStillUsesItsFile() throws Exception {
        ZerodhaTransactionUploadService service = service(100);
        when(jobs.runFile(any(), anyString(), anyLong())).thenAnswer(call -> {
            Path input = call.getArgument(0);
            assertThat(input).exists();
            assertFailure(() -> service.upload(file("second.csv", "csv"), 2), HttpStatus.CONFLICT);
            assertThat(input).exists();
            return execution(BatchStatus.COMPLETED);
        });
        service.upload(file("first.csv", "csv"), 1);
        assertEmptyDirectory();
    }

    private ZerodhaTransactionUploadService service(long maximumBytes) {
        return new ZerodhaTransactionUploadService(directory, DataSize.ofBytes(maximumBytes), jobs);
    }

    private static MockMultipartFile file(String name, String text) {
        return new MockMultipartFile("file", name, "text/csv", text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static JobExecution execution(BatchStatus status) {
        JobExecution execution = mock(JobExecution.class);
        when(execution.getStatus()).thenReturn(status);
        return execution;
    }

    private static void assertFailure(Runnable action, HttpStatus status) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(CoinUploadException.class,
                exception -> assertThat(exception.status()).isEqualTo(status));
    }

    private void assertEmptyDirectory() throws IOException {
        try (Stream<Path> files = Files.list(directory)) { assertThat(files).isEmpty(); }
    }
}
