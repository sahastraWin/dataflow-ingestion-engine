package com.dataflow.engine.observer;

import com.dataflow.engine.model.IngestionJob;
import com.dataflow.engine.model.JobStatus;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;

/**
 * ============================================================
 * JobEventPublisher — The Subject/Publisher in Observer Pattern
 * ============================================================
 *
 * This is the "Subject" in the Observer pattern.
 * It maintains the list of listeners and notifies them all
 * when a job event occurs.
 *
 * ============================================================
 * HOW SPRING INJECTS ALL OBSERVERS AUTOMATICALLY:
 * ============================================================
 *
 * When the constructor takes a List<JobEventListener>, Spring:
 *   1. Scans all @Component classes
 *   2. Finds ALL beans that implement JobEventListener
 *   3. Creates a list of them
 *   4. Injects the list into this constructor
 *
 * This means adding a new observer requires ZERO changes here.
 * Just create a new @Component that implements JobEventListener.
 * Spring automatically adds it to the list. Pure Open/Closed!
 *
 * ============================================================
 * LISTENER ORDERING:
 * ============================================================
 *   Listeners are sorted by getPriority() (ascending).
 *   Lower number = higher priority = fires first.
 *   JobCompletionLogger (10) fires before JobNotificationObserver (50).
 * ============================================================
 */
@Slf4j
@Component
public class JobEventPublisher {

    /**
     * The list of all registered observers.
     * Spring populates this automatically at startup.
     */
    private final List<JobEventListener> listeners;

    /**
     * Constructor injection — Spring collects all JobEventListener beans.
     * Sort them by priority so high-priority listeners fire first.
     */
    public JobEventPublisher(List<JobEventListener> listeners) {
        // Sort ascending by priority (lower number = higher priority)
        this.listeners = listeners.stream()
                .sorted(Comparator.comparingInt(JobEventListener::getPriority))
                .toList();

        log.info("JobEventPublisher initialized with {} listeners: {}",
                this.listeners.size(),
                this.listeners.stream().map(l -> l.getClass().getSimpleName()).toList());
    }

    /**
     * Notify all registered listeners of a job status change.
     *
     * IMPORTANT: We catch exceptions from individual listeners
     * so that one failing listener doesn't block the others.
     * (e.g., if email notification fails, audit log still runs)
     *
     * This is the "fire-and-collect-errors" pattern.
     *
     * @param job    The job that changed state
     * @param status The new status
     */
    public void publish(IngestionJob job, JobStatus status) {
        log.debug("Publishing event: Job {} → {}, notifying {} listeners",
                job.getId(), status, listeners.size());

        for (JobEventListener listener : listeners) {
            try {
                listener.onJobEvent(job, status);
            } catch (Exception e) {
                // Log the failure but DON'T rethrow — other listeners must still run
                log.error("Listener '{}' threw an exception for Job {} event {}. Error: {}",
                        listener.getClass().getSimpleName(), job.getId(), status, e.getMessage(), e);
            }
        }
    }
}
