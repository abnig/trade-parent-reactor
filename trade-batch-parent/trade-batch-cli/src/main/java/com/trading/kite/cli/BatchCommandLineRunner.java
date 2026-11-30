package com.trading.kite.cli;

import java.util.List;
import java.util.function.Supplier;

import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.boot.CommandLineRunner;

/** Wait for asynchronous file jobs so a failed import produces a nonzero CLI exit. */
public class BatchCommandLineRunner implements CommandLineRunner {
    private final Supplier<List<JobExecution>> launch;
    private final JobRepository repository;

    public BatchCommandLineRunner(Supplier<List<JobExecution>> launch, JobRepository repository) {
        this.launch = launch;
        this.repository = repository;
    }

    @Override
    public void run(String... args) throws Exception {
        List<JobExecution> executions = launch.get();
        boolean failed = false;
        for (JobExecution submitted : executions) {
            JobExecution execution;
            do {
                execution = repository.getJobExecution(submitted.getId());
                if (execution == null) {
                    throw new IllegalStateException("Missing batch execution " + submitted.getId());
                }
                if (execution.getStatus().isRunning()) {
                    Thread.sleep(100);
                }
            } while (execution.getStatus().isRunning());
            failed |= execution.getStatus() != BatchStatus.COMPLETED;
        }
        if (failed) {
            throw new IllegalStateException("One or more batch jobs did not complete successfully");
        }
    }
}
