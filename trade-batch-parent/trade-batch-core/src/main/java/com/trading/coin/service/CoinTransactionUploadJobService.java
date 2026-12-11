package com.trading.coin.service;

import java.nio.file.Files;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.DigestInputStream;
import java.util.HexFormat;
import com.trading.coin.batch.CoinImportSession;
import com.trading.model.coin.CoinUploadAttempt;
import com.trading.repository.CoinUploadRepository;
import com.trading.repository.CoinUploadStateException;
import com.trading.repository.impl.JdbcCoinUploadRepository;
import org.springframework.batch.core.BatchStatus;
import java.nio.file.Path;

import javax.sql.DataSource;
import com.trading.repository.market.MutualFundCandleService;

import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.batch.core.launch.JobExecutionAlreadyRunningException;
import org.springframework.batch.core.launch.JobInstanceAlreadyCompleteException;
import org.springframework.batch.core.launch.JobRestartException;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import com.trading.coin.batch.config.CoinBatchConfiguration;
import com.trading.repository.UserPortfolioRepositoryFactory;

/** Explicit host entry point; Coin infrastructure lives only for this synchronous invocation. */
public class CoinTransactionUploadJobService {
    private final CoinUploadRepository uploads;
    private final DataSource dataSource;
    private final MutualFundCandleService candles;
    private final UserPortfolioRepositoryFactory repositories;

    public CoinTransactionUploadJobService(DataSource dataSource, UserPortfolioRepositoryFactory repositories, MutualFundCandleService candles) {
        this(dataSource, repositories, candles, new JdbcCoinUploadRepository(dataSource));
    }

    public CoinTransactionUploadJobService(DataSource dataSource, UserPortfolioRepositoryFactory repositories,
            MutualFundCandleService candles, CoinUploadRepository uploads) {
        this.uploads = uploads;
        this.dataSource = dataSource;
        this.candles = candles;
        this.repositories = repositories;
    }

    public JobExecution runFile(Path inputFile, long ownerUserId) {
        return runFile(inputFile, inputFile == null || inputFile.getFileName() == null
                ? null : inputFile.getFileName().toString(), ownerUserId);
    }

    public JobExecution runFile(Path inputFile, String originalFilename, long ownerUserId) {
        if (ownerUserId <= 0) throw new IllegalArgumentException("An authenticated owner is required");
        if (inputFile == null || !Files.isRegularFile(inputFile) || !Files.isReadable(inputFile))
            throw new IllegalArgumentException("Input file must be a readable regular file");
        String filename = normalizeFilename(originalFilename);
        CoinUploadAttempt attempt;
        try {
            attempt = uploads.reserve(ownerUserId, filename, sha256(inputFile));
        } catch (CoinUploadStateException conflict) {
            throw new CoinUploadConflictException(conflict.getMessage());
        }

        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            // No parent/component scan: do not inherit CLI runners or request-scoped REST proxies.
            // Registering the shared datasource as a singleton leaves its lifecycle with the host.
            ConfigurableListableBeanFactory beans = context.getBeanFactory();
            beans.registerSingleton("dataSource", dataSource);
            beans.registerSingleton("coinImportSession", new CoinImportSession(uploads, ownerUserId, attempt));
            beans.registerSingleton("mutualFundCandleService", candles);
            beans.registerSingleton("mutualFundBrokerAccountRepository", repositories.brokers(ownerUserId));
            beans.registerSingleton("mutualFundRepository", repositories.funds(ownerUserId));
            beans.registerSingleton("mutualFundTxnRepository", repositories.transactions(ownerUserId));
            context.register(CoinBatchConfiguration.class);
            context.refresh();
            JobParameters parameters = new JobParametersBuilder()
                    .addString("filename", filename, true)
                    .addLong("LOGGED_IN_USER", ownerUserId, true)
                    .addLong("uploadId", attempt.uploadId(), true)
                    .addString("inputFile", inputFile.toAbsolutePath().normalize().toString(), false)
                    .toJobParameters();
            JobExecution execution = context.getBean(JobOperator.class).start(
                    context.getBean(CoinBatchConfiguration.JOB_NAME, Job.class), parameters);
            boolean rolledBack = (execution.getStatus() == BatchStatus.FAILED || execution.getStatus() == BatchStatus.STOPPED)
                    && execution.getStepExecutions().stream().noneMatch(step -> step.getStatus() == BatchStatus.UNKNOWN);
            uploads.finishAttempt(ownerUserId, attempt, execution.getJobInstance().getId(), execution.getId(), rolledBack);
            return execution;
        } catch (JobInstanceAlreadyCompleteException failure) {
            uploads.finishAttempt(ownerUserId, attempt, null, null, false);
            throw new CoinUploadConflictException("A Coin upload with this filename has already completed.");
        } catch (JobExecutionAlreadyRunningException failure) {
            uploads.finishAttempt(ownerUserId, attempt, null, null, false);
            throw new CoinUploadConflictException("A Coin upload with this filename is already running.");
        } catch (JobRestartException failure) {
            uploads.finishAttempt(ownerUserId, attempt, null, null, false);
            throw new CoinUploadConflictException("The previous Coin upload requires review before retrying.");
        } catch (Exception failure) {
            uploads.finishAttempt(ownerUserId, attempt, null, null, false);
            // Do not carry private source/database details into REST logs or responses.
            throw new IllegalStateException("Unable to launch the Coin upload job");
        }
    }

    public boolean wasCommitted(JobExecution execution, long owner) {
        Long uploadId = execution.getJobParameters().getLong("uploadId");
        return uploadId != null && "COMPLETED".equals(uploads.find(owner, uploadId).status());
    }

    private String sha256(Path input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream stream = new DigestInputStream(Files.newInputStream(input), digest)) {
                stream.transferTo(java.io.OutputStream.nullOutputStream());
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (Exception failure) {
            throw new IllegalStateException("Unable to read Coin upload");
        }
    }

    /** Client path components never form part of the identity or the staging path. */
    public static String normalizeFilename(String originalFilename) {
        if (originalFilename == null) throw new IllegalArgumentException("A valid upload filename is required");
        String path = originalFilename.replace('\\', '/');
        String filename = path.substring(path.lastIndexOf('/') + 1);
        if (filename.isBlank() || filename.length() > 255 || filename.equals(".") || filename.equals("..")
                || filename.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("A valid upload filename is required");
        }
        return filename;
    }
}
