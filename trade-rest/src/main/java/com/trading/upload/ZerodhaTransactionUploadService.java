package com.trading.upload;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Semaphore;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.unit.DataSize;
import org.springframework.web.multipart.MultipartFile;

import com.trading.coin.service.CoinTransactionUploadJobService;
import com.trading.coin.service.CoinUploadConflictException;

/** Stages a request file for the synchronous Coin job and removes it on completion. */
@Service
public class ZerodhaTransactionUploadService {
    private static final Logger logger = LoggerFactory.getLogger(ZerodhaTransactionUploadService.class);
    private final Path stagingDirectory;
    private final long maximumBytes;
    private final CoinTransactionUploadJobService jobService;
    private final Semaphore importSlot = new Semaphore(1);

    public ZerodhaTransactionUploadService(
            @Value("${app.upload.zerodha-transactions-directory}") Path stagingDirectory,
            @Value("${spring.servlet.multipart.max-file-size:10MB}") DataSize maximumSize,
            CoinTransactionUploadJobService jobService) {
        this.stagingDirectory = stagingDirectory.toAbsolutePath().normalize();
        this.maximumBytes = maximumSize.toBytes();
        this.jobService = jobService;
        if (maximumBytes < 1 || maximumBytes > 100 * 1024 * 1024)
            throw new IllegalArgumentException("Upload limit must be between 1 byte and 100 MiB");
    }

    public void upload(MultipartFile file, long ownerUserId) {
        if (ownerUserId <= 0) throw failure(HttpStatus.UNAUTHORIZED, "Login required.");
        if (file == null || file.isEmpty()) throw failure(HttpStatus.BAD_REQUEST, "Select a non-empty CSV file.");
        if (file.getSize() > maximumBytes) throw tooLarge();
        final String filename;
        try {
            filename = CoinTransactionUploadJobService.normalizeFilename(file.getOriginalFilename());
        } catch (IllegalArgumentException invalidFilename) {
            throw failure(HttpStatus.BAD_REQUEST, "Provide a valid CSV filename.");
        }
        if (!importSlot.tryAcquire())
            throw failure(HttpStatus.CONFLICT, "A Coin upload is already running. Try again when it finishes.");

        Path stagedFile = null;
        try {
            Files.createDirectories(stagingDirectory);
            // Never resolve the client filename into a server path.
            stagedFile = Files.createTempFile(stagingDirectory, "coin-", ".csv");
            copyBounded(file, stagedFile);
            JobExecution execution = jobService.runFile(stagedFile, filename, ownerUserId);
            if (execution.getStatus() != BatchStatus.COMPLETED && !jobService.wasCommitted(execution, ownerUserId))
                throw failure(HttpStatus.INTERNAL_SERVER_ERROR, "The Coin upload job did not complete.");
        } catch (CoinUploadConflictException exception) {
            throw failure(HttpStatus.CONFLICT, exception.getMessage());
        } catch (CoinUploadException exception) {
            throw exception;
        } catch (IOException | RuntimeException exception) {
            // File paths, source rows and database details must not enter HTTP diagnostics.
            throw failure(HttpStatus.INTERNAL_SERVER_ERROR, "Unable to process the Coin upload.");
        } finally {
            if (stagedFile != null) {
                try {
                    Files.deleteIfExists(stagedFile);
                } catch (IOException exception) {
                    logger.warn("Unable to remove a staged Coin upload file.");
                }
            }
            importSlot.release();
        }
    }

    private void copyBounded(MultipartFile file, Path destination) throws IOException {
        try (InputStream input = file.getInputStream(); OutputStream output = Files.newOutputStream(destination)) {
            byte[] buffer = new byte[8192];
            long count = 0;
            int read;
            while ((read = input.read(buffer)) != -1) {
                count += read;
                if (count > maximumBytes) throw tooLarge();
                output.write(buffer, 0, read);
            }
            if (count == 0) throw failure(HttpStatus.BAD_REQUEST, "Select a non-empty CSV file.");
        }
    }

    private static CoinUploadException tooLarge() {
        return failure(HttpStatus.CONTENT_TOO_LARGE, "The upload exceeds the configured size limit.");
    }

    private static CoinUploadException failure(HttpStatus status, String message) {
        return new CoinUploadException(status, message, List.of());
    }
}
