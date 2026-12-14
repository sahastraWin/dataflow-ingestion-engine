package com.dataflow.engine.observer;

import com.dataflow.engine.model.IngestionJob;
import com.dataflow.engine.model.JobStatus;

/**
 * ============================================================
 * JobEventListener — The Observer Pattern Interface
 * ============================================================
 *
 * THE OBSERVER PATTERN (a.k.a. Publish-Subscribe):
 *   Define a one-to-many dependency between objects so that when
 *   one object (the Subject/Publisher) changes state, all its
 *   dependents (Observers/Listeners) are notified automatically.
 *
 * REAL-WORLD ANALOGY:
 *   YouTube subscriptions:
 *     - Channel (Subject) uploads a video
 *     - All subscribers (Observers) get notified
 *     - The channel doesn't know anything about individual subscribers
 *
 * OUR USE CASE:
 *   When a job completes or fails, we want to:
 *     1. Log it to the database
 *     2. Send an email/Slack notification (future feature)
 *     3. Update dashboard metrics
 *     4. Trigger downstream jobs (future feature)
 *
 *   Without Observer:
 *     jobCompleted() {
 *         logToDb();
 *         sendEmail();     // JobProcessingService now knows about email!
 *         updateMetrics(); // And metrics! Tight coupling!
 *     }
 *
 *   With Observer:
 *     jobCompleted() {
 *         listeners.forEach(l -> l.onJobEvent(job, status));
 *         // JobProcessingService knows NOTHING about downstream effects
 *     }
 *
 * BENEFITS:
 *   - Loose coupling: Subject doesn't know its observers
 *   - Open/Closed: Add new reactions without touching the subject
 *   - Testability: Mock observers in unit tests
 * ============================================================
 */
public interface JobEventListener {

    /**
     * Called when a significant job event occurs.
     *
     * @param job    The job that triggered the event
     * @param status The new status the job transitioned to
     */
    void onJobEvent(IngestionJob job, JobStatus status);

    /**
     * The priority of this listener.
     * Lower number = higher priority = runs first.
     * Default = 100 (medium priority)
     */
    default int getPriority() {
        return 100;
    }
}
