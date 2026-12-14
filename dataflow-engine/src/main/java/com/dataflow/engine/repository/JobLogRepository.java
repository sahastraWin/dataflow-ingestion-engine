package com.dataflow.engine.repository;

import com.dataflow.engine.model.JobLog;
import com.dataflow.engine.model.JobLog.LogLevel;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * ============================================================
 * JobLogRepository — Data Access for the Audit/Lineage Trail
 * ============================================================
 *
 * This repository manages JobLog entities — the detailed event
 * log for each job. It supports the Data Governance feature.
 *
 * KEY DESIGN DECISION: We keep logs in the relational database
 * (not a file or log aggregator like ELK) because:
 *   1. Queryable: "Show me all WARN logs for job 123"
 *   2. Relational: Each log entry is linked to its job via FK
 *   3. Persisted: Log files get rotated; DB records persist
 *
 * In a true production system, you'd additionally ship logs to
 * ELK Stack (Elasticsearch + Kibana) for full-text search.
 * ============================================================
 */
@Repository
public interface JobLogRepository extends JpaRepository<JobLog, Long> {

    /**
     * Get all log entries for a specific job, in chronological order.
     * This powers the "View Job Logs" endpoint.
     *
     * Generated SQL:
     *   SELECT * FROM job_logs
     *   WHERE job_id = ?
     *   ORDER BY created_at ASC
     */
    List<JobLog> findByJobIdOrderByCreatedAtAsc(Long jobId);

    /**
     * Filter logs for a job by severity level.
     * Use case: "Show me only ERRORs for this job"
     */
    List<JobLog> findByJobIdAndLogLevelOrderByCreatedAtAsc(Long jobId, LogLevel logLevel);

    /**
     * Count total log entries for a job.
     * Used to gauge job complexity/verbosity.
     */
    long countByJobId(Long jobId);

    /**
     * Get the N most recent log entries for a job.
     * Used for "tail" view — show what's happening right now.
     *
     * Note: JPQL supports LIMIT via JPA 3.2+, or we use @Query.
     */
    @Query("SELECT l FROM JobLog l WHERE l.job.id = :jobId ORDER BY l.createdAt DESC LIMIT :limit")
    List<JobLog> findRecentLogsForJob(@Param("jobId") Long jobId, @Param("limit") int limit);

    /**
     * Count ERROR logs for a job.
     * If this count > 0, the job had issues even if overall status = COMPLETED.
     */
    @Query("SELECT COUNT(l) FROM JobLog l WHERE l.job.id = :jobId AND l.logLevel = 'ERROR'")
    long countErrorsForJob(@Param("jobId") Long jobId);
}
