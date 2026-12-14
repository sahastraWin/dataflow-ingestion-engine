package com.dataflow.engine.service;

import com.dataflow.engine.dto.JobEfficiencyMetrics;
import com.dataflow.engine.dto.SystemHealthMetrics;
import com.dataflow.engine.model.JobStatus;
import com.dataflow.engine.repository.IngestionJobRepository;
import com.dataflow.engine.repository.JobLogRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * ============================================================
 * MetricsService — Analytics Aggregation Engine
 * ============================================================
 *
 * This service computes and serves pre-aggregated operational metrics.
 * These metrics are what you'd display on an executive dashboard:
 *   - Job throughput (records/second)
 *   - Success rate across all jobs
 *   - Queue depth (PENDING jobs backlog)
 *   - Error rates
 *
 * ============================================================
 * WHY "PRE-AGGREGATED"?
 * ============================================================
 *
 * Option A (Bad): COUNT(*) and AVG() on millions of rows per dashboard refresh
 *   → Every dashboard view triggers expensive full-table scans
 *   → Under load: dashboard queries fight production queries for DB resources
 *
 * Option B (Our approach): Run aggregation queries and cache/serve results
 *   → Queries run on DB indexes (fast)
 *   → Results could be cached (future: Redis @Cacheable)
 *   → Dashboard is snappy even under load
 *
 * Option C (Production): Materialized views or a dedicated analytics DB
 *   → Pre-computed views refreshed on a schedule
 *   → Zero query cost at read time
 *
 * ============================================================
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MetricsService {

    private final IngestionJobRepository jobRepository;
    private final JobLogRepository jobLogRepository;

    /**
     * ============================================================
     * GET JOB EFFICIENCY METRICS
     * ============================================================
     *
     * Computes the core operational KPIs:
     *   - Total jobs submitted / completed / failed / pending
     *   - Overall success rate (%)
     *   - Average processing rate (records/second)
     *   - Total records processed across all time
     *
     * @return JobEfficiencyMetrics DTO with all KPI values
     */
    @Transactional(readOnly = true)
    public JobEfficiencyMetrics getJobEfficiencyMetrics() {
        log.debug("Computing job efficiency metrics");

        // Count jobs in each status (single query using GROUP BY)
        Map<JobStatus, Long> countsByStatus = getCountsByStatus();

        long totalJobs     = countsByStatus.values().stream().mapToLong(Long::longValue).sum();
        long completedJobs = countsByStatus.getOrDefault(JobStatus.COMPLETED, 0L);
        long failedJobs    = countsByStatus.getOrDefault(JobStatus.FAILED, 0L);
        long pendingJobs   = countsByStatus.getOrDefault(JobStatus.PENDING, 0L);
        long runningJobs   = countsByStatus.getOrDefault(JobStatus.RUNNING, 0L);
        long cancelledJobs = countsByStatus.getOrDefault(JobStatus.CANCELLED, 0L);

        // Overall success rate: completed / (completed + failed) * 100
        double overallSuccessRate = 0.0;
        long terminalJobs = completedJobs + failedJobs;
        if (terminalJobs > 0) {
            overallSuccessRate = ((double) completedJobs / terminalJobs) * 100.0;
        }

        // Average records processed per second across all completed jobs
        // This query uses SQL AVG() — computed in the DB for efficiency
        Double avgProcessingRate = jobRepository.calculateAverageProcessingRate();
        if (avgProcessingRate == null) avgProcessingRate = 0.0;

        // Total records ingested across all time
        Long totalRecordsProcessed = jobRepository.sumTotalProcessedRecords();
        if (totalRecordsProcessed == null) totalRecordsProcessed = 0L;

        return JobEfficiencyMetrics.builder()
                .totalJobs(totalJobs)
                .completedJobs(completedJobs)
                .failedJobs(failedJobs)
                .pendingJobs(pendingJobs)
                .runningJobs(runningJobs)
                .cancelledJobs(cancelledJobs)
                .overallSuccessRate(Math.round(overallSuccessRate * 100.0) / 100.0)
                .averageProcessingRatePerSecond(Math.round(avgProcessingRate * 100.0) / 100.0)
                .totalRecordsProcessed(totalRecordsProcessed)
                .computedAt(LocalDateTime.now())
                .build();
    }

    /**
     * ============================================================
     * GET SYSTEM HEALTH METRICS
     * ============================================================
     *
     * Returns live system health information:
     *   - Current queue depth (PENDING jobs)
     *   - Active jobs (RUNNING)
     *   - JVM memory usage
     *   - Error rate in the last hour
     *
     * This is what an SRE/DevOps person would look at.
     */
    @Transactional(readOnly = true)
    public SystemHealthMetrics getSystemHealthMetrics() {
        log.debug("Computing system health metrics");

        long pendingJobs  = jobRepository.countByStatus(JobStatus.PENDING);
        long runningJobs  = jobRepository.countByStatus(JobStatus.RUNNING);
        long failedJobs   = jobRepository.countByStatus(JobStatus.FAILED);
        long completedJobs= jobRepository.countByStatus(JobStatus.COMPLETED);

        // JVM Memory stats (useful for diagnosing memory pressure)
        Runtime runtime = Runtime.getRuntime();
        long maxMemoryMb  = runtime.maxMemory()  / (1024 * 1024);
        long usedMemoryMb = (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024);
        double memoryUsagePct = ((double) usedMemoryMb / maxMemoryMb) * 100.0;

        // Total and active thread count in the JVM
        int activeThreads = Thread.activeCount();

        // Jobs failed in last hour (for recent error rate calculation)
        LocalDateTime oneHourAgo = LocalDateTime.now().minusHours(1);
        long recentFailed = jobRepository.findJobsInTimeRange(oneHourAgo, LocalDateTime.now())
                .stream()
                .filter(j -> j.getStatus() == JobStatus.FAILED)
                .count();

        // System health status determination
        String healthStatus = determineHealthStatus(pendingJobs, runningJobs, failedJobs, memoryUsagePct);

        return SystemHealthMetrics.builder()
                .healthStatus(healthStatus)
                .queueDepth(pendingJobs)
                .activeJobs(runningJobs)
                .failedJobsTotal(failedJobs)
                .completedJobsTotal(completedJobs)
                .recentFailuresLastHour(recentFailed)
                .jvmMaxMemoryMb(maxMemoryMb)
                .jvmUsedMemoryMb(usedMemoryMb)
                .jvmMemoryUsagePercent(Math.round(memoryUsagePct * 10.0) / 10.0)
                .activeThreadCount(activeThreads)
                .timestamp(LocalDateTime.now())
                .build();
    }

    /**
     * Get jobs submitted in a custom time range for trend analysis.
     * Used to build time-series charts on the dashboard.
     *
     * @param from Start of time window
     * @param to   End of time window
     */
    @Transactional(readOnly = true)
    public Map<String, Object> getJobsInRange(LocalDateTime from, LocalDateTime to) {
        var jobs = jobRepository.findJobsInTimeRange(from, to);

        long completed = jobs.stream().filter(j -> j.getStatus() == JobStatus.COMPLETED).count();
        long failed    = jobs.stream().filter(j -> j.getStatus() == JobStatus.FAILED).count();
        long total     = jobs.size();

        Map<String, Object> result = new HashMap<>();
        result.put("from", from);
        result.put("to", to);
        result.put("totalJobs", total);
        result.put("completedJobs", completed);
        result.put("failedJobs", failed);
        result.put("successRate", total > 0 ? (completed * 100.0 / total) : 0.0);
        result.put("recentJobs", jobs.stream()
                .limit(10)
                .map(j -> Map.of(
                        "id", j.getId(),
                        "name", j.getJobName(),
                        "status", j.getStatus(),
                        "processedRecords", j.getProcessedRecords()
                ))
                .toList());

        return result;
    }

    // ============================================================
    // PRIVATE HELPERS
    // ============================================================

    /**
     * Execute the GROUP BY query and convert Object[] results to a Map.
     * countJobsByStatus() returns List<Object[]> where:
     *   [0] = JobStatus enum value
     *   [1] = Long count
     */
    private Map<JobStatus, Long> getCountsByStatus() {
        Map<JobStatus, Long> result = new HashMap<>();
        List<Object[]> raw = jobRepository.countJobsByStatus();
        for (Object[] row : raw) {
            JobStatus status = (JobStatus) row[0];
            Long count = (Long) row[1];
            result.put(status, count);
        }
        return result;
    }

    /**
     * Determine overall system health based on key metrics.
     * Returns: "HEALTHY", "DEGRADED", or "CRITICAL"
     *
     * This logic could feed into a monitoring alerting system.
     * In production: integrate with PagerDuty, Datadog, Prometheus.
     */
    private String determineHealthStatus(long pendingJobs, long runningJobs,
                                          long failedJobs, double memoryPct) {
        // CRITICAL: Memory pressure OR very high queue depth
        if (memoryPct > 90.0 || pendingJobs > 400) {
            return "CRITICAL";
        }
        // DEGRADED: Moderate queue buildup OR significant failures OR medium memory
        if (memoryPct > 75.0 || pendingJobs > 200 || failedJobs > 10) {
            return "DEGRADED";
        }
        return "HEALTHY";
    }
}
