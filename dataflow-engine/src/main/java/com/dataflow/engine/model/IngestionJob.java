package com.dataflow.engine.model;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * ============================================================
 * IngestionJob — The Core Domain Entity
 * ============================================================
 *
 * This class is the heart of our data model. It represents
 * ONE data ingestion job submitted by a client.
 *
 * @Entity tells JPA: "Map this class to a database table."
 * @Table(name = "ingestion_jobs") sets the exact table name.
 *
 * Each field annotated with @Column becomes a column in that table.
 * JPA (via Hibernate) auto-generates the DDL SQL on startup
 * based on these annotations.
 *
 * ============================================================
 * JOB LIFECYCLE (State Machine):
 * ============================================================
 *
 *   [PENDING] ──► [RUNNING] ──► [COMPLETED]
 *                    │
 *                    └──────► [FAILED]
 *
 *   PENDING   : Job submitted, sitting in queue
 *   RUNNING   : A worker thread has picked it up
 *   COMPLETED : All records processed successfully
 *   FAILED    : An unrecoverable error occurred
 *   CANCELLED : Client cancelled before completion
 *
 * ============================================================
 * LOMBOK ANNOTATIONS EXPLAINED:
 * ============================================================
 *   @Data       = @Getter + @Setter + @ToString + @EqualsAndHashCode
 *   @Builder    = Builder pattern: IngestionJob.builder().jobName("x").build()
 *   @NoArgsConstructor = Default constructor (required by JPA)
 *   @AllArgsConstructor = Constructor with all fields (used by @Builder)
 * ============================================================
 */
@Entity
@Table(
        name = "ingestion_jobs",
        indexes = {
                // Database indexes speed up WHERE clause lookups.
                // Without index, MySQL does a full table scan (slow for millions of rows).
                // With index, it uses a B-Tree lookup (O(log n) instead of O(n)).
                @Index(name = "idx_status", columnList = "status"),
                @Index(name = "idx_submitted_at", columnList = "submitted_at"),
                @Index(name = "idx_client_id", columnList = "client_id")
        }
)
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class IngestionJob {

    /**
     * Primary Key — auto-incremented by MySQL.
     * GenerationType.IDENTITY: MySQL handles the auto-increment.
     * This is the most efficient strategy for MySQL specifically.
     */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * A human-readable name for the job.
     * @Column constraints become CHECK constraints in the DDL.
     */
    @Column(name = "job_name", nullable = false, length = 255)
    private String jobName;

    /**
     * The type of data being ingested: CSV or JSON.
     * Stored as a VARCHAR string matching the enum name.
     *
     * EnumType.STRING is safer than ORDINAL because:
     *   - ORDINAL stores 0,1,2... If you reorder the enum, data is corrupted.
     *   - STRING stores "CSV","JSON"... Reordering is safe.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "data_type", nullable = false, length = 20)
    private DataType dataType;

    /**
     * Current state in the job lifecycle state machine.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private JobStatus status;

    /**
     * The IP or identifier of who submitted the job.
     * Used for rate-limiting and audit trails.
     */
    @Column(name = "client_id", length = 100)
    private String clientId;

    /**
     * Total records found in the submitted payload.
     * Set during parsing before processing begins.
     */
    @Column(name = "total_records")
    private Integer totalRecords;

    /**
     * Records successfully validated and processed.
     */
    @Column(name = "processed_records")
    @Builder.Default
    private Integer processedRecords = 0;

    /**
     * Records that failed validation (missing fields, wrong types, etc.)
     */
    @Column(name = "failed_records")
    @Builder.Default
    private Integer failedRecords = 0;

    /**
     * Human-readable error message if the whole job failed.
     * columnDefinition = "TEXT" for longer error messages.
     */
    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;

    /**
     * When the client submitted the job.
     * @CreationTimestamp: Hibernate sets this automatically on INSERT.
     * updatable = false: This field never changes after creation.
     */
    @CreationTimestamp
    @Column(name = "submitted_at", nullable = false, updatable = false)
    private LocalDateTime submittedAt;

    /**
     * When a worker thread picked up the job.
     */
    @Column(name = "started_at")
    private LocalDateTime startedAt;

    /**
     * When the job reached a terminal state (COMPLETED or FAILED).
     */
    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    /**
     * @UpdateTimestamp: Hibernate sets this on every UPDATE operation.
     * Useful for auditing — "when was this record last touched?"
     */
    @UpdateTimestamp
    @Column(name = "last_updated_at")
    private LocalDateTime lastUpdatedAt;

    /**
     * ONE Job has MANY log entries.
     * This is a one-to-many relationship.
     *
     * cascade = ALL: When we save/delete a job, save/delete its logs too.
     * orphanRemoval = true: If a log entry is removed from this list,
     *                       delete it from the DB too.
     * fetch = LAZY: Don't load logs from DB unless explicitly accessed.
     *               (Performance: avoids loading thousands of logs for
     *                every job list query)
     */
    @OneToMany(mappedBy = "job", cascade = CascadeType.ALL,
               orphanRemoval = true, fetch = FetchType.LAZY)
    @Builder.Default
    private List<JobLog> logs = new ArrayList<>();

    /**
     * Priority level for queue ordering.
     * Higher number = higher priority.
     * Default 1 = normal. Can be elevated for urgent jobs.
     */
    @Column(name = "priority")
    @Builder.Default
    private Integer priority = 1;

    // ============================================================
    // HELPER METHODS — Business logic that belongs on the entity
    // ============================================================

    /**
     * Calculates the success rate of this job as a percentage.
     * Guard against division by zero when totalRecords is 0.
     */
    public double getSuccessRate() {
        if (totalRecords == null || totalRecords == 0) return 0.0;
        return ((double) processedRecords / totalRecords) * 100.0;
    }

    /**
     * Duration in seconds from start to completion.
     * Returns -1 if the job hasn't finished yet.
     */
    public long getDurationSeconds() {
        if (startedAt == null || completedAt == null) return -1L;
        return java.time.Duration.between(startedAt, completedAt).getSeconds();
    }

    /**
     * Increments the processed record counter.
     * Called by worker threads as they process each record.
     * Note: The @Transactional boundary on the service layer
     * ensures this is thread-safe at the DB level.
     */
    public void incrementProcessed() {
        this.processedRecords = (this.processedRecords == null ? 0 : this.processedRecords) + 1;
    }

    /**
     * Increments the failed record counter.
     */
    public void incrementFailed() {
        this.failedRecords = (this.failedRecords == null ? 0 : this.failedRecords) + 1;
    }
}
