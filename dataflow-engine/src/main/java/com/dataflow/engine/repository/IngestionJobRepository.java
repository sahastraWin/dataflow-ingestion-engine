package com.dataflow.engine.repository;

import com.dataflow.engine.model.IngestionJob;
import com.dataflow.engine.model.JobStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * ============================================================
 * IngestionJobRepository — The Data Access Layer
 * ============================================================
 *
 * This interface extends JpaRepository, which means Spring Data JPA
 * automatically generates a complete implementation at runtime.
 * We don't write any SQL or JDBC code for basic CRUD operations.
 *
 * JpaRepository<IngestionJob, Long>:
 *   - IngestionJob: The entity type this repo manages
 *   - Long: The type of the primary key (id field)
 *
 * FREE METHODS WE INHERIT (no code needed):
 *   save(entity)         → INSERT or UPDATE
 *   findById(id)         → SELECT WHERE id = ?
 *   findAll()            → SELECT * (use with care on large tables!)
 *   deleteById(id)       → DELETE WHERE id = ?
 *   count()              → SELECT COUNT(*)
 *   existsById(id)       → SELECT 1 WHERE id = ?
 *
 * ============================================================
 * SPRING DATA JPA QUERY METHODS:
 * ============================================================
 * Method names follow a DSL (Domain Specific Language).
 * Spring parses the method name and generates SQL automatically.
 *
 * findByStatus(PENDING) → SELECT * FROM ingestion_jobs WHERE status = 'PENDING'
 * findByStatusOrderBySubmittedAtAsc → adds ORDER BY submitted_at ASC
 *
 * This is called "Query Derivation" and it's one of Spring Data's
 * most powerful features.
 * ============================================================
 */
@Repository  // Marks this as a Spring-managed DAO component
public interface IngestionJobRepository extends JpaRepository<IngestionJob, Long> {

    /**
     * Find all jobs in a specific status.
     * Generated SQL: SELECT * FROM ingestion_jobs WHERE status = ?
     *
     * Used by: Worker thread to find PENDING jobs
     *          Dashboard to show RUNNING jobs
     */
    List<IngestionJob> findByStatus(JobStatus status);

    /**
     * Find jobs by status, ordered oldest first.
     * This is how we implement FIFO (First In, First Out) queue behavior.
     *
     * Generated SQL: SELECT * FROM ingestion_jobs
     *                WHERE status = ?
     *                ORDER BY submitted_at ASC
     */
    List<IngestionJob> findByStatusOrderBySubmittedAtAsc(JobStatus status);

    /**
     * Find jobs submitted by a specific client.
     * Used for rate-limiting checks and client-specific reporting.
     */
    List<IngestionJob> findByClientId(String clientId);

    /**
     * Count jobs in a specific status.
     * Used for: Rate limiting (count PENDING jobs), dashboard metrics.
     *
     * Generated SQL: SELECT COUNT(*) FROM ingestion_jobs WHERE status = ?
     */
    long countByStatus(JobStatus status);

    /**
     * Count pending jobs for a specific client in a time window.
     * Used for rate limiting: "Did this client submit too many jobs recently?"
     *
     * @Query: When the method name DSL gets too complex, we write JPQL directly.
     * JPQL (Java Persistence Query Language) uses entity/field names, not table/column names.
     *
     * NOTE: :clientId and :since are named parameters matched to @Param annotations.
     */
    @Query("SELECT COUNT(j) FROM IngestionJob j WHERE j.clientId = :clientId AND j.submittedAt >= :since")
    long countRecentJobsByClient(@Param("clientId") String clientId,
                                  @Param("since") LocalDateTime since);

    /**
     * Get all jobs submitted in a time range.
     * Used for: Time-windowed reporting, dashboard charts.
     */
    @Query("SELECT j FROM IngestionJob j WHERE j.submittedAt BETWEEN :start AND :end ORDER BY j.submittedAt DESC")
    List<IngestionJob> findJobsInTimeRange(@Param("start") LocalDateTime start,
                                            @Param("end") LocalDateTime end);

    /**
     * Aggregate query: Count jobs grouped by their status.
     *
     * Returns a List of Object[] where:
     *   Object[0] = JobStatus (the GROUP BY key)
     *   Object[1] = Long (the count)
     *
     * We use a "projection" DTO in the service layer to make this type-safe.
     */
    @Query("SELECT j.status, COUNT(j) FROM IngestionJob j GROUP BY j.status")
    List<Object[]> countJobsByStatus();

    /**
     * Calculate the average processing rate across all completed jobs.
     * Rate = processedRecords / durationSeconds
     *
     * NULLIF prevents division by zero — if duration is 0, return null.
     * AVG() ignores null values, so we don't get a division-by-zero error.
     *
     * NOTE: This uses native SQL (nativeQuery = true) because JPQL doesn't
     * support UNIX_TIMESTAMP or TIMESTAMPDIFF functions natively.
     */
    @Query(value = """
        SELECT AVG(processed_records / NULLIF(TIMESTAMPDIFF(SECOND, started_at, completed_at), 0))
        FROM ingestion_jobs
        WHERE status = 'COMPLETED'
        AND started_at IS NOT NULL
        AND completed_at IS NOT NULL
        """, nativeQuery = true)
    Double calculateAverageProcessingRate();

    /**
     * Find the most recent N jobs for a quick status overview.
     * Used by the dashboard to show "recent activity".
     */
    @Query("SELECT j FROM IngestionJob j ORDER BY j.submittedAt DESC LIMIT :limit")
    List<IngestionJob> findRecentJobs(@Param("limit") int limit);

    /**
     * Total records processed across all COMPLETED jobs.
     * Used for the "total throughput" metric on the dashboard.
     */
    @Query("SELECT COALESCE(SUM(j.processedRecords), 0) FROM IngestionJob j WHERE j.status = 'COMPLETED'")
    Long sumTotalProcessedRecords();
}
