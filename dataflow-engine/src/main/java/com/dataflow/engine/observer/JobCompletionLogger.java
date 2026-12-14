package com.dataflow.engine.observer;

import com.dataflow.engine.model.IngestionJob;
import com.dataflow.engine.model.JobLog;
import com.dataflow.engine.model.JobStatus;
import com.dataflow.engine.repository.JobLogRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * ============================================================
 * JobCompletionLogger — Observer #1: DB Audit Logger
 * ============================================================
 *
 * This observer reacts to EVERY job status transition and
 * writes a corresponding log entry to the job_logs table.
 *
 * This is the Data Governance / Lineage component.
 * Every state change is recorded with a timestamp, creating
 * a complete audit trail of the job's lifecycle.
 *
 * Priority = 10 (HIGHEST) — runs before other listeners.
 * We want the audit log written first, before any notification.
 * ============================================================
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JobCompletionLogger implements JobEventListener {

    private final JobLogRepository jobLogRepository;

    @Override
    public void onJobEvent(IngestionJob job, JobStatus status) {
        // Build the log message based on what status was reached
        String message = buildMessage(job, status);
        JobLog.LogLevel level = resolveLogLevel(status);

        // Create and persist the log entry
        JobLog logEntry = JobLog.builder()
                .job(job)
                .logLevel(level)
                .message(message)
                .stage("LIFECYCLE")
                .recordCount(job.getProcessedRecords())
                .build();

        jobLogRepository.save(logEntry);

        // Also log to the application log (SLF4J → Logback → log file)
        log.info("[JOB-{}] Status transition → {} | {}", job.getId(), status, message);
    }

    private String buildMessage(IngestionJob job, JobStatus status) {
        return switch (status) {
            case PENDING   -> String.format("Job '%s' submitted and queued for processing", job.getJobName());
            case RUNNING   -> String.format("Job '%s' started processing %d records",
                                            job.getJobName(), job.getTotalRecords());
            case COMPLETED -> String.format("Job '%s' completed: %d/%d records processed (%.1f%% success, %d failed)",
                                            job.getJobName(), job.getProcessedRecords(),
                                            job.getTotalRecords(), job.getSuccessRate(),
                                            job.getFailedRecords());
            case FAILED    -> String.format("Job '%s' FAILED: %s", job.getJobName(), job.getErrorMessage());
            case CANCELLED -> String.format("Job '%s' was cancelled before processing", job.getJobName());
        };
    }

    private JobLog.LogLevel resolveLogLevel(JobStatus status) {
        return switch (status) {
            case COMPLETED -> JobLog.LogLevel.INFO;
            case FAILED    -> JobLog.LogLevel.ERROR;
            case CANCELLED -> JobLog.LogLevel.WARN;
            default        -> JobLog.LogLevel.INFO;
        };
    }

    @Override
    public int getPriority() {
        return 10; // Run first — audit log has highest priority
    }
}
