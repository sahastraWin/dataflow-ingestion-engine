package com.dataflow.engine.controller;

import com.dataflow.engine.dto.JobEfficiencyMetrics;
import com.dataflow.engine.dto.SystemHealthMetrics;
import com.dataflow.engine.service.MetricsService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * ============================================================
 * MetricsController — Analytics & Operational Dashboard API
 * ============================================================
 *
 * Exposes pre-aggregated operational metrics for dashboards,
 * monitoring systems, and SRE tooling.
 *
 * BASE PATH: /api/v1/metrics
 *
 * ENDPOINTS:
 *   GET /api/v1/metrics/job-efficiency  → KPIs (success rates, throughput)
 *   GET /api/v1/metrics/system-health   → JVM, queue depth, health status
 *   GET /api/v1/metrics/jobs-over-time  → Time-range query for trend charts
 *
 * ============================================================
 * HOW THIS CONNECTS TO POSTMAN TESTING:
 * ============================================================
 *   1. Run the app
 *   2. Open Postman
 *   3. GET http://localhost:8080/api/v1/metrics/job-efficiency
 *   → You'll see: total jobs, success rate, avg throughput, etc.
 *
 *   This is what you'd wire to a Grafana/Kibana dashboard in production.
 * ============================================================
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/metrics")
@RequiredArgsConstructor
public class MetricsController {

    private final MetricsService metricsService;

    /**
     * ────────────────────────────────────────────────────
     * GET /api/v1/metrics/job-efficiency
     * Core operational KPIs for the analytics dashboard
     * ────────────────────────────────────────────────────
     *
     * Returns:
     *   - Total / completed / failed / pending / running job counts
     *   - Overall success rate (%)
     *   - Average records processed per second
     *   - Total records ingested across all time
     *
     * Interview talking point:
     *   "This endpoint powers the executive dashboard. By pre-aggregating
     *    these metrics at query time (vs. materializing them in a separate
     *    table), we accept a small query cost per refresh but avoid the
     *    complexity of materialized view maintenance."
     */
    @GetMapping("/job-efficiency")
    public ResponseEntity<JobEfficiencyMetrics> getJobEfficiency() {
        log.debug("Job efficiency metrics requested");
        return ResponseEntity.ok(metricsService.getJobEfficiencyMetrics());
    }

    /**
     * ────────────────────────────────────────────────────
     * GET /api/v1/metrics/system-health
     * Real-time system health snapshot
     * ────────────────────────────────────────────────────
     *
     * Returns:
     *   - healthStatus: HEALTHY / DEGRADED / CRITICAL
     *   - queueDepth: how many jobs are waiting
     *   - JVM memory stats
     *   - Active thread count
     *
     * This endpoint is what you'd poll from a monitoring tool
     * like Datadog, New Relic, or Prometheus.
     *
     * The /actuator/health endpoint (from Spring Actuator) provides
     * DB connectivity health. This endpoint provides application-level
     * business health.
     */
    @GetMapping("/system-health")
    public ResponseEntity<SystemHealthMetrics> getSystemHealth() {
        log.debug("System health metrics requested");
        SystemHealthMetrics metrics = metricsService.getSystemHealthMetrics();

        // Return 200 even if DEGRADED — the health status is IN the body.
        // The HTTP status reflects the API call result, not the system state.
        // (Though some teams prefer 503 for CRITICAL — both are valid.)
        return ResponseEntity.ok(metrics);
    }

    /**
     * ────────────────────────────────────────────────────
     * GET /api/v1/metrics/jobs-over-time
     * Time-windowed job summary for trend analysis
     * ────────────────────────────────────────────────────
     *
     * Examples:
     *   GET /api/v1/metrics/jobs-over-time?from=2024-01-01T00:00:00&to=2024-01-31T23:59:59
     *   → Returns job stats for January 2024
     *
     * @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME):
     *   Tells Spring to parse the query param as ISO 8601 format.
     *   e.g., "2024-01-15T10:30:00"
     *
     * Defaults: last 24 hours if no params provided.
     */
    @GetMapping("/jobs-over-time")
    public ResponseEntity<Map<String, Object>> getJobsOverTime(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,

            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to) {

        // Default: last 24 hours
        LocalDateTime effectiveFrom = (from != null) ? from : LocalDateTime.now().minusHours(24);
        LocalDateTime effectiveTo   = (to != null)   ? to   : LocalDateTime.now();

        log.debug("Jobs over time request: {} to {}", effectiveFrom, effectiveTo);

        Map<String, Object> result = metricsService.getJobsInRange(effectiveFrom, effectiveTo);
        return ResponseEntity.ok(result);
    }

    /**
     * ────────────────────────────────────────────────────
     * GET /api/v1/metrics/summary
     * Combined snapshot for the main dashboard widget
     * ────────────────────────────────────────────────────
     *
     * Returns both efficiency and health in one call.
     * Useful for dashboard pages that need all metrics at once
     * (avoids 2 round trips).
     */
    @GetMapping("/summary")
    public ResponseEntity<Map<String, Object>> getSummary() {
        log.debug("Full metrics summary requested");

        JobEfficiencyMetrics efficiency = metricsService.getJobEfficiencyMetrics();
        SystemHealthMetrics health = metricsService.getSystemHealthMetrics();

        Map<String, Object> summary = Map.of(
                "efficiency", efficiency,
                "health", health
        );

        return ResponseEntity.ok(summary);
    }
}
