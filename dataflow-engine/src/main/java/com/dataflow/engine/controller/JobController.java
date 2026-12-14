package com.dataflow.engine.controller;

import com.dataflow.engine.dto.*;
import com.dataflow.engine.model.JobStatus;
import com.dataflow.engine.service.JobService;
import com.dataflow.engine.service.RateLimiterService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * ============================================================
 * JobController — REST API Layer for Job Management
 * ============================================================
 *
 * This class exposes the job management API over HTTP.
 * It is the entry point for all client requests.
 *
 * @RestController = @Controller + @ResponseBody
 *   - @Controller: Registers this class as a Spring MVC controller
 *   - @ResponseBody: All return values are serialized to JSON
 *                    (instead of resolving a view template)
 *
 * @RequestMapping("/api/v1/jobs"): All endpoints in this class
 *   are prefixed with /api/v1/jobs. This is REST API versioning —
 *   v1 lets us introduce v2 later without breaking existing clients.
 *
 * ============================================================
 * REST API DESIGN PRINCIPLES USED HERE:
 * ============================================================
 *
 *   METHOD   PATH                 MEANING
 *   ──────   ──────────────────   ───────────────────────────
 *   POST     /api/v1/jobs         Create (submit) a new job
 *   GET      /api/v1/jobs         List all jobs (with filter)
 *   GET      /api/v1/jobs/{id}    Get one job's status
 *   DELETE   /api/v1/jobs/{id}    Cancel a pending job
 *   GET      /api/v1/jobs/{id}/logs  Get the audit trail
 *
 * HTTP status codes used:
 *   201 CREATED     → Job successfully submitted
 *   200 OK          → Successful GET
 *   204 NO CONTENT  → Successful action with no body to return
 *   400 BAD REQUEST → Invalid input
 *   404 NOT FOUND   → Job ID doesn't exist
 *   429 TOO MANY    → Rate limit exceeded
 *
 * CONTROLLER RESPONSIBILITY:
 *   The controller should be THIN — minimal logic here.
 *   It only handles: HTTP parsing, calling services, HTTP response building.
 *   All business logic lives in JobService.
 * ============================================================
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/jobs")
@RequiredArgsConstructor
public class JobController {

    private final JobService jobService;
    private final RateLimiterService rateLimiterService;

    /**
     * ────────────────────────────────────────────────────
     * POST /api/v1/jobs
     * Submit a new data ingestion job
     * ────────────────────────────────────────────────────
     *
     * @Valid: Triggers Bean Validation on the request body.
     *         If any @NotBlank/@Size etc. fails, Spring throws
     *         MethodArgumentNotValidException BEFORE this method runs.
     *         GlobalExceptionHandler catches it and returns 400.
     *
     * @RequestBody: Deserializes the JSON request body into
     *               JobSubmissionRequest using Jackson.
     *
     * HttpServletRequest: We extract the client's IP address
     *   for rate limiting and audit logging.
     *
     * Returns: 202 ACCEPTED (not 201 CREATED) because the job
     *          is accepted but NOT yet processed. It's async!
     *          202 is the correct HTTP status for async operations.
     */
    @PostMapping
    public ResponseEntity<JobSubmissionResponse> submitJob(
            @Valid @RequestBody JobSubmissionRequest request,
            HttpServletRequest httpRequest) {

        String clientId = extractClientId(httpRequest);
        log.info("Job submission request from client: {}", clientId);

        JobSubmissionResponse response = jobService.submitJob(request, clientId);

        // Add rate limit info headers so clients can self-throttle
        RateLimiterService.RateLimitInfo rlInfo = rateLimiterService.getRateLimitInfo(clientId);

        return ResponseEntity
                .status(HttpStatus.ACCEPTED)           // 202: Accepted for async processing
                .header("X-RateLimit-Limit",           String.valueOf(rlInfo.limit()))
                .header("X-RateLimit-Remaining",       String.valueOf(rlInfo.remaining()))
                .header("X-RateLimit-Reset",           String.valueOf(rlInfo.resetInSeconds()))
                .header("Location", "/api/v1/jobs/" + response.getJobId()) // REST: where to find the resource
                .body(response);
    }

    /**
     * ────────────────────────────────────────────────────
     * GET /api/v1/jobs/{id}
     * Get status of a specific job (polling endpoint)
     * ────────────────────────────────────────────────────
     *
     * Clients use this to poll for job completion:
     *   1. Submit job → get jobId
     *   2. Poll GET /api/v1/jobs/{jobId} every few seconds
     *   3. When status = COMPLETED or FAILED → stop polling
     *
     * In production, you'd replace polling with WebSockets
     * or Server-Sent Events (SSE) for real-time push.
     * But polling is simpler and works fine for most cases.
     *
     * @PathVariable: Extracts {id} from the URL path.
     */
    @GetMapping("/{id}")
    public ResponseEntity<JobStatusResponse> getJobStatus(@PathVariable Long id) {
        log.debug("Status request for job ID: {}", id);
        JobStatusResponse response = jobService.getJobStatus(id);
        return ResponseEntity.ok(response);
    }

    /**
     * ────────────────────────────────────────────────────
     * GET /api/v1/jobs
     * List all jobs, optionally filtered by status
     * ────────────────────────────────────────────────────
     *
     * Examples:
     *   GET /api/v1/jobs              → all jobs
     *   GET /api/v1/jobs?status=PENDING   → only pending
     *   GET /api/v1/jobs?status=COMPLETED → only completed
     *
     * @RequestParam(required = false): The ?status= query param
     *   is optional. If absent, status = null → return all jobs.
     *
     * PRODUCTION NOTE: This should have pagination:
     *   GET /api/v1/jobs?page=0&size=20
     *   We skip it here for simplicity.
     */
    @GetMapping
    public ResponseEntity<List<JobStatusResponse>> getAllJobs(
            @RequestParam(required = false) JobStatus status) {

        log.debug("List jobs request, filter: {}", status);
        List<JobStatusResponse> jobs = jobService.getAllJobs(status);
        return ResponseEntity.ok(jobs);
    }

    /**
     * ────────────────────────────────────────────────────
     * DELETE /api/v1/jobs/{id}
     * Cancel a pending job
     * ────────────────────────────────────────────────────
     *
     * Only PENDING jobs can be cancelled.
     * If the job is already RUNNING/COMPLETED, returns 409 CONFLICT.
     *
     * We use DELETE because we're removing the job from the
     * active queue (terminating it). PATCH /cancel would also
     * be acceptable REST design.
     */
    @DeleteMapping("/{id}")
    public ResponseEntity<JobStatusResponse> cancelJob(
            @PathVariable Long id,
            HttpServletRequest httpRequest) {

        String clientId = extractClientId(httpRequest);
        log.info("Cancel request for job ID: {} from client: {}", id, clientId);

        JobStatusResponse response = jobService.cancelJob(id, clientId);
        return ResponseEntity.ok(response);
    }

    /**
     * ────────────────────────────────────────────────────
     * GET /api/v1/jobs/{id}/logs
     * Get the complete data lineage / audit trail for a job
     * ────────────────────────────────────────────────────
     *
     * Returns every significant event that happened during
     * the job's lifecycle, in chronological order.
     *
     * Optional ?limit=N parameter for "tail" behavior:
     *   GET /api/v1/jobs/123/logs?limit=20 → last 20 entries
     */
    @GetMapping("/{id}/logs")
    public ResponseEntity<List<JobLogResponse>> getJobLogs(
            @PathVariable Long id,
            @RequestParam(required = false) Integer limit) {

        log.debug("Log request for job ID: {}, limit: {}", id, limit);

        List<JobLogResponse> logs = (limit != null)
                ? jobService.getRecentJobLogs(id, limit)
                : jobService.getJobLogs(id);

        return ResponseEntity.ok(logs);
    }

    // ============================================================
    // PRIVATE HELPERS
    // ============================================================

    /**
     * Extract the real client IP address.
     *
     * Why not just httpRequest.getRemoteAddr()?
     * Because in production, traffic goes through load balancers
     * and reverse proxies (Nginx, AWS ALB). The "remote addr" is
     * the proxy's IP, not the client's real IP.
     *
     * The real IP is forwarded in the X-Forwarded-For header.
     * We check that first, fall back to X-Real-IP, then remoteAddr.
     *
     * This is a standard pattern in any production web service.
     */
    private String extractClientId(HttpServletRequest request) {
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            // X-Forwarded-For can be a chain: "client, proxy1, proxy2"
            // The leftmost value is the real client IP.
            return xff.split(",")[0].trim();
        }

        String xRealIp = request.getHeader("X-Real-IP");
        if (xRealIp != null && !xRealIp.isBlank()) {
            return xRealIp.trim();
        }

        return request.getRemoteAddr(); // Fallback: direct connection IP
    }
}
