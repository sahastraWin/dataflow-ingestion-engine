package com.dataflow.engine.model;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

/**
 * ============================================================
 * JobLog — The Data Governance / Lineage Tracker
 * ============================================================
 *
 * Every significant event during job processing is recorded here.
 * This table implements "Data Lineage" — a complete audit trail
 * of what happened, when, and at what stage.
 *
 * WHY IS THIS IMPORTANT FOR INTERVIEWS?
 * Data governance is a core concern in enterprise analytics:
 *   - Regulators (GDPR, SOX) require audit trails
 *   - Data engineers need to debug failures
 *   - SREs need to understand system behavior over time
 *
 * EXAMPLE LOG ENTRIES FOR ONE JOB:
 *   [INFO]  Job started - 10,000 records detected
 *   [INFO]  500 records processed successfully
 *   [WARN]  Record 231: field 'email' failed validation
 *   [INFO]  1000 records processed successfully
 *   [ERROR] Job completed with 12 failed records
 *
 * ============================================================
 * DB RELATIONSHIP:
 *   ingestion_jobs (1) ←── (many) job_logs
 *   Each log entry belongs to exactly one job.
 * ============================================================
 */
@Entity
@Table(
        name = "job_logs",
        indexes = {
                // We frequently query "all logs for job X ordered by time"
                // This compound index makes that query extremely fast.
                @Index(name = "idx_job_id_created", columnList = "job_id, created_at")
        }
)
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class JobLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * The job this log entry belongs to.
     *
     * @ManyToOne: Many logs → One job
     * LAZY fetch: Don't load the full job when querying logs
     * @JoinColumn: The FK column in job_logs table that references
     *              the primary key of ingestion_jobs
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "job_id", nullable = false)
    private IngestionJob job;

    /**
     * Severity level of this log entry.
     * Mirrors standard logging levels: INFO, WARN, ERROR, DEBUG.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "log_level", nullable = false, length = 10)
    private LogLevel logLevel;

    /**
     * The actual log message describing what happened.
     */
    @Column(name = "message", nullable = false, columnDefinition = "TEXT")
    private String message;

    /**
     * Which stage of processing generated this log.
     * E.g., "VALIDATION", "PARSING", "PERSISTENCE", "AGGREGATION"
     */
    @Column(name = "stage", length = 50)
    private String stage;

    /**
     * Number of records processed at this point.
     * Useful for progress tracking.
     */
    @Column(name = "record_count")
    private Integer recordCount;

    /**
     * Automatically set by Hibernate when this log row is inserted.
     * This is the "when did this event happen" timestamp.
     */
    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    // ============================================================
    // LOG LEVELS ENUM — Nested for cohesion
    // ============================================================
    public enum LogLevel {
        /**
         * Normal processing milestones (job started, batch completed, etc.)
         */
        INFO,

        /**
         * Non-fatal issues (a record failed validation but job continues)
         */
        WARN,

        /**
         * System-level errors (job failed, DB error, parse exception)
         */
        ERROR,

        /**
         * Verbose developer details (only logged in debug mode)
         */
        DEBUG
    }
}
