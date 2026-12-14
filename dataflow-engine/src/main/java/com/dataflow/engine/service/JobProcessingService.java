package com.dataflow.engine.service;

import com.dataflow.engine.model.*;
import com.dataflow.engine.observer.JobEventPublisher;
import com.dataflow.engine.repository.IngestionJobRepository;
import com.dataflow.engine.repository.JobLogRepository;
import com.dataflow.engine.service.strategy.IngestionStrategy;
import com.dataflow.engine.service.strategy.IngestionStrategyFactory;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * ============================================================
 * JobProcessingService — The Core Async Worker Engine
 * ============================================================
 *
 * This is the engine that actually does the work.
 * It receives raw job data and processes it asynchronously
 * on a background thread pool.
 *
 * ============================================================
 * THE ASYNC FLOW:
 * ============================================================
 *
 *   HTTP Request Thread (Tomcat):
 *     POST /api/v1/jobs
 *       → JobController.submitJob()
 *         → JobService.createJob()   [saves to DB with PENDING status]
 *           → jobProcessingService.processAsync(job)  ← returns IMMEDIATELY
 *       ← Returns Job ID to client (in ~5ms)
 *
 *   Background Thread (DataFlow-Worker-1):
 *     processAsync(job) runs on a separate thread
 *       → parse records
 *       → validate each record
 *       → log progress
 *       → update DB
 *       → notify observers
 *     [This might take seconds or minutes — client doesn't wait!]
 *
 * ============================================================
 * @Async EXPLAINED:
 * ============================================================
 *
 *   When a method is annotated @Async, Spring wraps the class
 *   in a proxy (using AOP — Aspect Oriented Programming).
 *
 *   When you call processAsync(), you're actually calling the proxy.
 *   The proxy:
 *     1. Takes the method + arguments
 *     2. Submits them as a Callable to our ThreadPoolTaskExecutor
 *     3. Returns IMMEDIATELY (the actual work runs later on a thread)
 *
 *   GOTCHA: @Async doesn't work if you call it from within the SAME class.
 *   (Because internal calls bypass the proxy)
 *   Solution: Always call @Async methods from a DIFFERENT class.
 *
 * ============================================================
 * @Transactional EXPLAINED:
 * ============================================================
 *
 *   Wraps the method in a database transaction.
 *   All DB operations either ALL succeed or ALL roll back.
 *
 *   Example: If we update job status to RUNNING but then crash
 *   before saving the log entry — @Transactional rolls both back.
 *   The DB is left in a consistent state.
 *
 * ============================================================
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class JobProcessingService {

    private final IngestionJobRepository jobRepository;
    private final JobLogRepository jobLogRepository;
    private final IngestionStrategyFactory strategyFactory;
    private final JobEventPublisher eventPublisher;

    /*
     * BATCH SIZE for progress logging.
     * We log progress every N records — not after every single record.
     * Logging after every record would spam the log_table with millions of rows.
     * Every 100 records is a reasonable balance of granularity vs. log volume.
     */
    private static final int PROGRESS_LOG_BATCH_SIZE = 100;

    /**
     * ============================================================
     * THE MAIN ASYNC PROCESSING METHOD
     * ============================================================
     *
     * @Async("jobTaskExecutor") — Run this method on the thread pool
     *   we defined in AsyncConfig. Without the qualifier, Spring
     *   picks any available async executor, which may not be ours.
     *
     * This method does NOT return a value (void).
     * The result is communicated via DB state changes + observer events.
     *
     * @param jobId The ID of the job to process (we re-fetch from DB
     *              to get the latest state and avoid stale data)
     * @param rawContent The raw CSV or JSON string payload
     */
    @Async("jobTaskExecutor")
    public void processAsync(Long jobId, String rawContent) {
        log.info("Worker thread '{}' picked up Job ID: {}",
                Thread.currentThread().getName(), jobId);

        // Re-fetch from DB to ensure we have fresh data
        // (The job was saved by the HTTP request thread; we need the DB-synced copy)
        IngestionJob job = jobRepository.findById(jobId)
                .orElseThrow(() -> new IllegalStateException("Job " + jobId + " not found in DB"));

        try {
            // ──────────────────────────────────────────────
            // STEP 1: Transition to RUNNING state
            // ──────────────────────────────────────────────
            markJobAsRunning(job);

            // ──────────────────────────────────────────────
            // STEP 2: Select the correct parsing strategy
            // ──────────────────────────────────────────────
            IngestionStrategy strategy = strategyFactory.getStrategy(job.getDataType());
            log.debug("Job {}: Using '{}' strategy", jobId, strategy.getStrategyName());

            // ──────────────────────────────────────────────
            // STEP 3: Parse the raw content into records
            // ──────────────────────────────────────────────
            List<Map<String, String>> records = strategy.parse(rawContent);
            log.info("Job {}: Parsed {} records from {} payload",
                    jobId, records.size(), job.getDataType());

            // Update the total record count (now we know it)
            job.setTotalRecords(records.size());
            jobRepository.save(job);

            // Log this milestone for data lineage
            logEvent(job, JobLog.LogLevel.INFO,
                    String.format("Parsing complete: %d records detected in %s payload",
                            records.size(), job.getDataType()),
                    "PARSING", records.size());

            // ──────────────────────────────────────────────
            // STEP 4: Process records one by one
            // ──────────────────────────────────────────────
            processRecords(job, records, strategy);

            // ──────────────────────────────────────────────
            // STEP 5: Mark as COMPLETED and notify observers
            // ──────────────────────────────────────────────
            markJobAsCompleted(job);

        } catch (Exception e) {
            // Any unhandled exception marks the whole job as FAILED
            log.error("Job {} FAILED with exception: {}", jobId, e.getMessage(), e);
            markJobAsFailed(job, e.getMessage());
        }
    }

    /**
     * ============================================================
     * RECORD PROCESSING LOOP
     * ============================================================
     *
     * Iterates through every parsed record, validates it, and
     * updates counters. Progress is logged every PROGRESS_LOG_BATCH_SIZE records.
     *
     * WHY A SEPARATE METHOD?
     *   Single Responsibility: processAsync() orchestrates the overall flow,
     *   processRecords() handles the per-record logic. Easier to test separately.
     *
     * THREAD SAFETY NOTE:
     *   This method runs on a background worker thread.
     *   job.incrementProcessed() / job.incrementFailed() modify in-memory state.
     *   We periodically save to DB to persist progress.
     *   This is safe because only ONE worker thread ever processes a given job.
     */
    private void processRecords(IngestionJob job, List<Map<String, String>> records,
                                IngestionStrategy strategy) {
        int processedSinceLastSave = 0;

        for (int i = 0; i < records.size(); i++) {
            Map<String, String> record = records.get(i);

            // Validate this record against business rules
            IngestionStrategy.ValidationResult validation = strategy.validate(record);

            if (validation.isValid()) {
                job.incrementProcessed();
                // In a real system, you'd persist this record to a destination:
                // dataWarehouseRepository.save(mapToEntity(record));
            } else {
                job.incrementFailed();
                // Log the validation failure with details (but don't fail the whole job)
                logEvent(job, JobLog.LogLevel.WARN,
                        String.format("Record %d validation failed: %s | Record: %s",
                                i + 1, validation.errorMessage(), summarizeRecord(record)),
                        "VALIDATION", i + 1);
            }

            processedSinceLastSave++;

            // Periodically save progress to DB and log a milestone
            if (processedSinceLastSave >= PROGRESS_LOG_BATCH_SIZE) {
                jobRepository.save(job); // Persist current processed/failed counts

                logEvent(job, JobLog.LogLevel.INFO,
                        String.format("Progress: %d/%d records processed (%d failed)",
                                job.getProcessedRecords(), job.getTotalRecords(), job.getFailedRecords()),
                        "PROCESSING", job.getProcessedRecords());

                processedSinceLastSave = 0;
            }
        }

        // Final save to capture any records processed since the last batch save
        jobRepository.save(job);
    }

    /**
     * Transition job to RUNNING state.
     * Updates: status, startedAt timestamp, saves to DB, notifies observers.
     */
    @Transactional
    public void markJobAsRunning(IngestionJob job) {
        job.setStatus(JobStatus.RUNNING);
        job.setStartedAt(LocalDateTime.now());
        jobRepository.save(job);
        eventPublisher.publish(job, JobStatus.RUNNING);
    }

    /**
     * Transition job to COMPLETED state (terminal).
     */
    @Transactional
    public void markJobAsCompleted(IngestionJob job) {
        job.setStatus(JobStatus.COMPLETED);
        job.setCompletedAt(LocalDateTime.now());
        jobRepository.save(job);

        log.info("Job {} COMPLETED: {}/{} processed, {} failed, success rate: {}%",
                job.getId(), job.getProcessedRecords(), job.getTotalRecords(),
                job.getFailedRecords(), String.format("%.1f", job.getSuccessRate()));

        // Notify all observers (logger, notification, etc.)
        eventPublisher.publish(job, JobStatus.COMPLETED);
    }

    /**
     * Transition job to FAILED state (terminal).
     */
    @Transactional
    public void markJobAsFailed(IngestionJob job, String errorMessage) {
        job.setStatus(JobStatus.FAILED);
        job.setCompletedAt(LocalDateTime.now());
        job.setErrorMessage(errorMessage);
        jobRepository.save(job);

        logEvent(job, JobLog.LogLevel.ERROR,
                "Job FAILED: " + errorMessage, "SYSTEM", job.getProcessedRecords());

        eventPublisher.publish(job, JobStatus.FAILED);
    }

    /**
     * Helper: Write a governance/lineage log entry to the database.
     *
     * This is called throughout processing to create a complete audit trail.
     * @Transactional on the outer methods ensures these log writes
     * are part of the same transaction.
     */
    private void logEvent(IngestionJob job, JobLog.LogLevel level,
                          String message, String stage, Integer recordCount) {
        JobLog logEntry = JobLog.builder()
                .job(job)
                .logLevel(level)
                .message(message)
                .stage(stage)
                .recordCount(recordCount)
                .build();
        jobLogRepository.save(logEntry);
    }

    /**
     * Creates a short summary of a record for log messages.
     * We don't log the full record to avoid PII in logs.
     */
    private String summarizeRecord(Map<String, String> record) {
        String txnId = record.getOrDefault("transaction_id", "unknown");
        return "txn_id=" + txnId;
    }
}
