package com.dataflow.engine.model;

/**
 * ============================================================
 * JobStatus — The State Machine States
 * ============================================================
 *
 * An enum in Java is a fixed set of named constants.
 * These represent every possible state a job can be in.
 *
 * WHY USE AN ENUM INSTEAD OF A STRING?
 *   - Type safety: You can't accidentally set status = "RUNING" (typo)
 *   - IDE autocompletion
 *   - Can add methods to each state
 *   - switch() statements are exhaustive (compiler warns if you miss a case)
 *
 * STATE TRANSITION RULES (what's allowed → what's next):
 *   PENDING   → RUNNING, CANCELLED
 *   RUNNING   → COMPLETED, FAILED
 *   COMPLETED → (terminal, no further transitions)
 *   FAILED    → (terminal, no further transitions)
 *   CANCELLED → (terminal, no further transitions)
 * ============================================================
 */
public enum JobStatus {

    /**
     * Job has been accepted and is waiting in the queue.
     * It has not been assigned to any worker thread yet.
     */
    PENDING,

    /**
     * A worker thread has dequeued this job and is actively processing it.
     * The job will remain in this state until all records are handled.
     */
    RUNNING,

    /**
     * All records have been processed (some may have failed validation,
     * but the job itself ran to completion without system errors).
     */
    COMPLETED,

    /**
     * The job encountered an unrecoverable system error.
     * Could be: DB connection lost, parsing error, OOM, etc.
     */
    FAILED,

    /**
     * The client requested cancellation before the job could run.
     * Only possible when status is PENDING.
     */
    CANCELLED;

    /**
     * Returns true if no further processing can happen.
     * Terminal states are: COMPLETED, FAILED, CANCELLED.
     * This is used to guard against updating completed jobs.
     */
    public boolean isTerminal() {
        return this == COMPLETED || this == FAILED || this == CANCELLED;
    }
}
