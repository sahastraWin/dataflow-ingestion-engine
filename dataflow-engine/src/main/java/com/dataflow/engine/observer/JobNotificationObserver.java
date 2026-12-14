package com.dataflow.engine.observer;

import com.dataflow.engine.model.IngestionJob;
import com.dataflow.engine.model.JobStatus;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * ============================================================
 * JobNotificationObserver — Observer #2: Notification System
 * ============================================================
 *
 * This observer handles notifications when jobs reach terminal states.
 * Currently it logs to console, but in production this would:
 *   - Send email via JavaMailSender / SendGrid
 *   - Post to Slack via Webhook
 *   - Push to a WebSocket for real-time dashboard updates
 *   - Publish to a message broker (Kafka/RabbitMQ)
 *
 * Priority = 50 — runs after the audit logger.
 *
 * WHY SEPARATE FROM THE LOGGER?
 *   Single Responsibility Principle (SRP):
 *   - JobCompletionLogger handles: "Record what happened"
 *   - JobNotificationObserver handles: "Tell someone it happened"
 *   These are different responsibilities with different failure modes.
 *
 *   If email sending fails, it should NOT affect the audit log.
 *   Each observer fails independently.
 * ============================================================
 */
@Slf4j
@Component
public class JobNotificationObserver implements JobEventListener {

    @Override
    public void onJobEvent(IngestionJob job, JobStatus status) {
        // Only notify on terminal states (no point notifying "job is now RUNNING")
        if (!status.isTerminal()) {
            return;
        }

        switch (status) {
            case COMPLETED -> notifySuccess(job);
            case FAILED    -> notifyFailure(job);
            case CANCELLED -> notifyCancellation(job);
            default        -> {} // No notification for other states
        }
    }

    private void notifySuccess(IngestionJob job) {
        // In production: send this data to email/Slack
        log.info("""
                ✅ [NOTIFICATION] JOB COMPLETED SUCCESSFULLY
                   Job ID   : {}
                   Job Name : {}
                   Records  : {}/{} processed ({} failed)
                   Duration : {}s
                   Client   : {}
                """,
                job.getId(), job.getJobName(),
                job.getProcessedRecords(), job.getTotalRecords(),
                job.getFailedRecords(), job.getDurationSeconds(),
                job.getClientId()
        );
        // TODO: emailService.send(job.getClientEmail(), buildSuccessTemplate(job));
        // TODO: slackWebhook.post(buildSlackPayload(job, "success"));
    }

    private void notifyFailure(IngestionJob job) {
        log.warn("""
                ❌ [NOTIFICATION] JOB FAILED - IMMEDIATE ATTENTION REQUIRED
                   Job ID   : {}
                   Job Name : {}
                   Error    : {}
                   Client   : {}
                """,
                job.getId(), job.getJobName(),
                job.getErrorMessage(), job.getClientId()
        );
        // TODO: alertService.raiseIncident(job);
        // TODO: emailService.sendUrgent(ops_team_email, buildFailureAlert(job));
    }

    private void notifyCancellation(IngestionJob job) {
        log.info("⚠️ [NOTIFICATION] Job '{}' (ID: {}) was cancelled by client '{}'",
                job.getJobName(), job.getId(), job.getClientId());
    }

    @Override
    public int getPriority() {
        return 50; // Medium priority — after logging, before metrics updates
    }
}
