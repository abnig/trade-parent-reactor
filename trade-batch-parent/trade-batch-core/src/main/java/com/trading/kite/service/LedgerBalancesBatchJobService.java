package com.trading.kite.service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.support.TaskExecutorJobOperator;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class LedgerBalancesBatchJobService {
    private final TaskExecutorJobOperator operator;
    private final Job job;
    private final String inputFilePath;
    private final boolean truncateFlag;
    private final boolean recursiveFlag;

    public LedgerBalancesBatchJobService(
            @Qualifier("ledgerTaskExecutorJobOperator") TaskExecutorJobOperator operator,
            @Qualifier("ledgerCsvProcessingJob") Job job,
            @Value("${batch.csv.ledger-input-file-path:}") String inputFilePath,
            @Value("${batch.ledger-truncate-flag:false}") boolean truncateFlag,
            @Value("${batch.ledger-recursive-flag:false}") boolean recursiveFlag) {
        this.operator = operator;
        this.job = job;
        this.inputFilePath = inputFilePath;
        this.truncateFlag = truncateFlag;
        this.recursiveFlag = recursiveFlag;
    }

    /** Directory-based CLI compatibility; returned executions may still be running. */
    public List<JobExecution> runCsvProcessingJob() {
        List<JobExecution> executions = new ArrayList<>();
        for (Path path : listTradeFiles()) {
            executions.add(runFile(path, truncateFlag));
        }
        return List.copyOf(executions);
    }

    /** Explicit invocation for a host service; never runs during context startup. */
    public JobExecution runFile(Path path, boolean truncate) {
        if (path == null || !Files.isRegularFile(path) || !Files.isReadable(path)) {
            throw new IllegalArgumentException("Input file must be a readable regular file");
        }
        try {
            return operator.start(job, jobParameters(truncate, path));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to launch CSV processing job", e);
        }
    }

    public JobParameters jobParameters(Boolean truncate, Path path) {
        return new JobParametersBuilder()
                .addJobParameter("truncateFlag", truncate, Boolean.class)
                .addString("inputFile", path.toAbsolutePath().toString())
                .addLong("timestamp", System.currentTimeMillis())
                .toJobParameters();
    }

    public List<Path> listTradeFiles() {
        if (inputFilePath.isBlank() || !Files.isDirectory(Path.of(inputFilePath))) {
            throw new IllegalArgumentException("Not a configured input directory: " + inputFilePath);
        }
        Path directory = Path.of(inputFilePath);
        try (Stream<Path> paths = recursiveFlag ? Files.walk(directory) : Files.list(directory)) {
            return paths.filter(Files::isRegularFile)
                    .filter(path -> path.toString().endsWith(".csv")).toList();
        } catch (java.io.IOException e) {
            throw new IllegalStateException("Error listing files", e);
        }
    }
}
