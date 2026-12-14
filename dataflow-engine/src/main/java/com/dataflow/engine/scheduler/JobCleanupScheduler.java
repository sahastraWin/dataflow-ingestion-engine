package com.dataflow.engine.scheduler;

import com.dataflow.engine.model.JobStatus;
import com.dataflow.engine.repository.IngestionJobRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class JobCleanupScheduler {

    private final IngestionJobRepository jobRepository;

    /**
     * Maximum time a job can be in RUNNING state.
     * Jobs running longer than this are considered "stuck" (zombie jobs).
     * For our demo: 30 minutes. In production, this depends on expected job duration.
     */
    private static final int MAX_RUNNING_MINUTES = 30;

    /**
     * ──────────────────────────────────────────────────────────────
     * TASK 1: Detect and fail zombie jobs
     * Runs every 5 minutes
     * ──────────────────────────────────────────────────────────────
     *
     * WHY ZOMBIE JOBS HAPPEN:
     *   - The worker thread processing the job threw an OOM error
     *   - The JVM was killed mid-job
     *   - A network partition cut the thread off from the DB
     *
     * Without this task:
     *   - The job sits in RUNNING state forever
     *   - Dashboard shows "X jobs running" that are actually dead
     *   - No retry or notification ever triggers
     *
     * With this task:
     *   - After 30 minutes, the zombie is detected and marked FAILED
     *   - Observers fire → notification sent → someone investigates
     */
    @Scheduled(fixedRate = 300_000, initialDelay = 60_000) // Every 5 minutes
    @Transactional
    public void detectAndFailZombieJobs() {
        LocalDateTime stuckThreshold = LocalDateTime.now().minusMinutes(MAX_RUNNING_MINUTES);

        // Find all RUNNING jobs that started more than MAX_RUNNING_MINUTES ago
        List<com.dataflow.engine.model.IngestionJob> stuckJobs =
                jobRepository.findByStatus(JobStatus.RUNNING)
                        .stream()
                        .filter(job -> job.getStartedAt() != null &&
                                       job.getStartedAt().isBefore(stuckThreshold))
                        .toList();

        if (stuckJobs.isEmpty()) {
            log.debug("Zombie job check: No stuck jobs found.");
            return;
        }

        log.warn("Zombie job detection: Found {} stuck RUNNING jobs (running > {}min)",
                stuckJobs.size(), MAX_RUNNING_MINUTES);

        for (var job : stuckJobs) {
            job.setStatus(JobStatus.FAILED);
            job.setCompletedAt(LocalDateTime.now());
            job.setErrorMessage(
                String.format("Job timed out after %d minutes in RUNNING state. " +
                              "Worker thread may have crashed. Job auto-failed by cleanup scheduler.",
                              MAX_RUNNING_MINUTES)
            );
            jobRepository.save(job);

            log.error("Job {} auto-failed: was RUNNING since {} ({}min ago)",
                    job.getId(), job.getStartedAt(), MAX_RUNNING_MINUTES);
        }
    }

    /**
     * ──────────────────────────────────────────────────────────────
     * TASK 2: Log queue depth statistics
     * Runs every 1 minute
     * ──────────────────────────────────────────────────────────────
     *
     * Logs current queue depth and running job counts.
     * This data appears in the log file, which monitoring tools
     * (like ELK, Datadog) can parse for alerting.
     *
     * Example alert: "If PENDING > 400 for 5 minutes → PagerDuty alert"
     */
    @Scheduled(fixedRate = 60_000, initialDelay = 30_000)
    public void logQueueDepthMetrics() {
        long pending   = jobRepository.countByStatus(JobStatus.PENDING);
        long running   = jobRepository.countByStatus(JobStatus.RUNNING);
        long completed = jobRepository.countByStatus(JobStatus.COMPLETED);
        long failed    = jobRepository.countByStatus(JobStatus.FAILED);

        // Structured log — monitoring tools can parse key=value pairs
        log.info("QUEUE_METRICS pending={} running={} completed={} failed={}",
                pending, running, completed, failed);

        // Warn if queue is getting deep
        if (pending > 200) {
            log.warn("HIGH QUEUE DEPTH: {} jobs pending. Consider scaling workers.", pending);
        }
    }
}
