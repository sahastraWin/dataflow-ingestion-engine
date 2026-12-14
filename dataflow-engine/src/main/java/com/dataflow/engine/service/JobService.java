package com.dataflow.engine.service;

import com.dataflow.engine.dto.*;
import com.dataflow.engine.exception.JobNotFoundException;
import com.dataflow.engine.exception.RateLimitExceededException;
import com.dataflow.engine.model.*;
import com.dataflow.engine.observer.JobEventPublisher;
import com.dataflow.engine.repository.IngestionJobRepository;
import com.dataflow.engine.repository.JobLogRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * ============================================================
 * JobService — Business Logic Orchestrator
 * ============================================================
 *
 * This is the service layer that sits between the REST controllers
 * and the data/processing layers. It contains the business logic:
 *
 *   Controller  →  JobService  →  Repository (DB)
 *                            →  JobProcessingService (async worker)
 *                            →  RateLimiterService
 *
 * SEPARATION OF CONCERNS:
 *   - Controller: HTTP parsing, request/response mapping
 *   - JobService: Business rules, orchestration
 *   - JobProcessingService: Heavy CPU-bound async work
 *   - Repository: Database access
 *
 * This layering means:
 *   - You can add a new transport (gRPC, Kafka consumer) by
 *     writing a new "controller" that calls the same JobService
 *   - You can change the DB without touching the controller
 *   - Each layer is unit-testable in isolation
 * ============================================================
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class JobService {

    private final IngestionJobRepository jobRepository;
    private final JobLogRepository jobLogRepository;
    private final JobProcessingService jobProcessingService;
    private final RateLimiterService rateLimiterService;
    private final JobEventPublisher eventPublisher;

    /**
     * ============================================================
     * SUBMIT A NEW INGESTION JOB
     * ============================================================
     *
     * This is the critical path for job submission.
     * It must be FAST (< 50ms) because the HTTP thread is blocked
     * during this method. The actual processing is handed off to
     * a background thread via jobProcessingService.processAsync().
     *
     * FLOW:
     *   1. Rate limit check (in-memory, microseconds)
     *   2. Validate request fields
     *   3. Create DB record with PENDING status
     *   4. Fire-and-forget: hand off to async processor
     *   5. Return Job ID to client
     *
     * Deliberately NOT @Transactional: each save commits on its own, so the async
     * worker (another thread, another connection) can always see the job it is given.
     */
    public JobSubmissionResponse submitJob(JobSubmissionRequest request, String clientId) {
        log.info("Job submission from client '{}': name='{}', type={}",
                clientId, request.getJobName(), request.getDataType());

        // ── STEP 1: Rate Limit Check ──
        if (!rateLimiterService.isAllowed(clientId)) {
            RateLimiterService.RateLimitInfo info = rateLimiterService.getRateLimitInfo(clientId);
            throw new RateLimitExceededException(
                    String.format("Rate limit exceeded. Limit: %d/min. Resets in %ds.",
                            info.limit(), info.resetInSeconds())
            );
        }

        // ── STEP 2: Build and Save the Job Entity ──
        IngestionJob job = IngestionJob.builder()
                .jobName(request.getJobName())
                .dataType(request.getDataType())
                .status(JobStatus.PENDING)
                .clientId(clientId)
                .totalRecords(0)
                .processedRecords(0)
                .failedRecords(0)
                .priority(request.getPriority() != null ? request.getPriority() : 1)
                .build();

        job = jobRepository.save(job); // After save, job.getId() is populated by DB
        final Long jobId = job.getId();

        log.info("Job created with ID: {} for client: {}", jobId, clientId);

        // Notify observers of PENDING state (triggers audit log entry)
        eventPublisher.publish(job, JobStatus.PENDING);

        // ── STEP 3: Fire-and-Forget Async Processing ──
        // This line returns IMMEDIATELY. The actual work runs on a background thread.
        // We pass the raw content string (not the entity) to avoid LazyLoading issues
        // across thread boundaries.
        final String rawContent = request.getRawContent();
        jobProcessingService.processAsync(jobId, rawContent);

        log.debug("Job {} dispatched to async processor. HTTP thread is now FREE.", jobId);

        // ── STEP 4: Return Response Immediately ──
        return JobSubmissionResponse.builder()
                .jobId(jobId)
                .jobName(job.getJobName())
                .status(JobStatus.PENDING)
                .message("Job accepted and queued for processing. Use the jobId to track status.")
                .submittedAt(job.getSubmittedAt())
                .build();
    }

    /**
     * Get the current status and details of a specific job.
     * Throws JobNotFoundException if the ID doesn't exist.
     */
    @Transactional(readOnly = true)
    public JobStatusResponse getJobStatus(Long jobId) {
        IngestionJob job = findJobOrThrow(jobId);
        return mapToStatusResponse(job);
    }

    /**
     * Get all jobs, optionally filtered by status.
     *
     * @param status If non-null, only return jobs with this status
     */
    @Transactional(readOnly = true)
    public List<JobStatusResponse> getAllJobs(JobStatus status) {
        List<IngestionJob> jobs;

        if (status != null) {
            jobs = jobRepository.findByStatusOrderBySubmittedAtAsc(status);
        } else {
            // findAll() on large tables is expensive. In production,
            // you'd add pagination: findAll(PageRequest.of(page, size))
            jobs = jobRepository.findAll();
        }

        return jobs.stream()
                .map(this::mapToStatusResponse)
                .toList();
    }

    /**
     * Cancel a PENDING job before it starts processing.
     * Only PENDING jobs can be cancelled — RUNNING jobs cannot be
     * interrupted mid-flight without complex thread interruption logic.
     *
     * @throws JobNotFoundException if job doesn't exist
     * @throws IllegalStateException if job is not in PENDING state
     */
    @Transactional
    public JobStatusResponse cancelJob(Long jobId, String clientId) {
        IngestionJob job = findJobOrThrow(jobId);

        if (job.getStatus() != JobStatus.PENDING) {
            throw new IllegalStateException(
                    String.format("Cannot cancel job %d: current status is %s. Only PENDING jobs can be cancelled.",
                            jobId, job.getStatus())
            );
        }

        job.setStatus(JobStatus.CANCELLED);
        job = jobRepository.save(job);

        eventPublisher.publish(job, JobStatus.CANCELLED);
        log.info("Job {} cancelled by client '{}'", jobId, clientId);

        return mapToStatusResponse(job);
    }

    /**
     * Get the complete audit log (lineage trail) for a job.
     * Ordered chronologically (oldest first).
     */
    @Transactional(readOnly = true)
    public List<JobLogResponse> getJobLogs(Long jobId) {
        findJobOrThrow(jobId); // Validate job exists
        List<JobLog> logs = jobLogRepository.findByJobIdOrderByCreatedAtAsc(jobId);
        return logs.stream().map(this::mapToLogResponse).toList();
    }

    /**
     * Get recent N log entries for a job (for tail-following behavior).
     */
    @Transactional(readOnly = true)
    public List<JobLogResponse> getRecentJobLogs(Long jobId, int limit) {
        findJobOrThrow(jobId);
        List<JobLog> logs = jobLogRepository.findRecentLogsForJob(jobId, Math.min(limit, 100));
        return logs.stream().map(this::mapToLogResponse).toList();
    }

    // ============================================================
    // PRIVATE HELPERS
    // ============================================================

    private IngestionJob findJobOrThrow(Long jobId) {
        return jobRepository.findById(jobId)
                .orElseThrow(() -> new JobNotFoundException("Job not found with ID: " + jobId));
    }

    /**
     * Map IngestionJob entity → JobStatusResponse DTO.
     *
     * DTOs (Data Transfer Objects) are what we expose via the API.
     * We never expose raw JPA entities to avoid:
     *   - Leaking internal fields
     *   - Triggering lazy-loading outside a transaction
     *   - Tight coupling between API contract and DB schema
     */
    private JobStatusResponse mapToStatusResponse(IngestionJob job) {
        return JobStatusResponse.builder()
                .jobId(job.getId())
                .jobName(job.getJobName())
                .dataType(job.getDataType())
                .status(job.getStatus())
                .clientId(job.getClientId())
                .totalRecords(job.getTotalRecords())
                .processedRecords(job.getProcessedRecords())
                .failedRecords(job.getFailedRecords())
                .successRate(job.getSuccessRate())
                .errorMessage(job.getErrorMessage())
                .submittedAt(job.getSubmittedAt())
                .startedAt(job.getStartedAt())
                .completedAt(job.getCompletedAt())
                .durationSeconds(job.getDurationSeconds())
                .build();
    }

    private JobLogResponse mapToLogResponse(JobLog log) {
        return JobLogResponse.builder()
                .id(log.getId())
                .logLevel(log.getLogLevel())
                .message(log.getMessage())
                .stage(log.getStage())
                .recordCount(log.getRecordCount())
                .createdAt(log.getCreatedAt())
                .build();
    }
}
