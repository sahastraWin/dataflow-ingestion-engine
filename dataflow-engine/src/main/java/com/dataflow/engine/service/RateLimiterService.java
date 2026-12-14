package com.dataflow.engine.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * ============================================================
 * RateLimiterService — Workload Throttling
 * ============================================================
 *
 * Prevents any single client from overwhelming the system by
 * submitting too many jobs in a short time window.
 *
 * ============================================================
 * ALGORITHM: Sliding Window Rate Limiter
 * ============================================================
 *
 * We use a "Fixed Window" approach here (simpler, still effective):
 *   - For each client, track how many requests they've made
 *   - Track when their current window started
 *   - If within 60 seconds AND count >= limit → REJECT
 *   - If window expired → reset count
 *
 * More advanced alternatives:
 *   - Token Bucket: More burst-friendly (Google Guava's RateLimiter)
 *   - Sliding Window Log: Precise but memory-heavy
 *   - Leaky Bucket: Smoothes out bursts
 *
 * ============================================================
 * CONCURRENCY SAFETY:
 * ============================================================
 *
 * ConcurrentHashMap: Thread-safe Map. Multiple threads can read/write
 * without explicit synchronization. Uses segment-level locking internally.
 *
 * AtomicInteger: Provides thread-safe increment without synchronized blocks.
 * atomic.incrementAndGet() is a single CPU instruction (CAS — Compare-And-Swap).
 *
 * WHY NOT synchronized Map?
 *   synchronized puts a global lock on the entire map for EVERY operation.
 *   ConcurrentHashMap locks only the bucket being accessed.
 *   ConcurrentHashMap is ~10x faster under high concurrency.
 *
 * ============================================================
 */
@Slf4j
@Service
public class RateLimiterService {

    @Value("${dataflow.rate-limit.max-requests-per-minute:100}")
    private int maxRequestsPerMinute;

    private static final long WINDOW_DURATION_MS = 60_000L; // 60 seconds in milliseconds

    /**
     * Tracks request count per client.
     * Key = clientId (IP address or user identifier)
     * Value = RequestWindow (count + window start time)
     *
     * ConcurrentHashMap is thread-safe for concurrent reads/writes.
     * We never use Collections.synchronizedMap() — it's a global lock.
     */
    private final ConcurrentHashMap<String, RequestWindow> clientWindows = new ConcurrentHashMap<>();

    /**
     * ============================================================
     * CHECK: Is this client allowed to submit a job right now?
     * ============================================================
     *
     * Returns true if allowed, false if rate limit exceeded.
     *
     * THREAD SAFETY:
     * computeIfAbsent() is atomic — thread-safe without locks.
     * We get or create a window for this client atomically.
     *
     * @param clientId The identifier of the requesting client
     * @return true if request is allowed, false if rate-limited
     */
    public boolean isAllowed(String clientId) {
        long now = Instant.now().toEpochMilli();

        // computeIfAbsent: atomically get existing window OR create new one
        RequestWindow window = clientWindows.computeIfAbsent(clientId,
                id -> new RequestWindow(now));

        synchronized (window) {
            // If the window has expired, reset it
            if (now - window.windowStart > WINDOW_DURATION_MS) {
                window.windowStart = now;
                window.requestCount.set(0);
                log.debug("Rate limit window reset for client: {}", clientId);
            }

            int currentCount = window.requestCount.get();

            if (currentCount >= maxRequestsPerMinute) {
                long resetInSeconds = (WINDOW_DURATION_MS - (now - window.windowStart)) / 1000;
                log.warn("Rate limit EXCEEDED for client '{}': {}/{} requests. Resets in {}s",
                        clientId, currentCount, maxRequestsPerMinute, resetInSeconds);
                return false;
            }

            // Atomically increment and allow
            window.requestCount.incrementAndGet();
            log.debug("Client '{}' request {}/{}", clientId, currentCount + 1, maxRequestsPerMinute);
            return true;
        }
    }

    /**
     * Get current usage stats for a client.
     * Used for the X-RateLimit headers in HTTP responses.
     *
     * @return RateLimitInfo with current count and reset time
     */
    public RateLimitInfo getRateLimitInfo(String clientId) {
        RequestWindow window = clientWindows.get(clientId);
        if (window == null) {
            return new RateLimitInfo(maxRequestsPerMinute, maxRequestsPerMinute, 60);
        }

        long now = Instant.now().toEpochMilli();
        int remaining = Math.max(0, maxRequestsPerMinute - window.requestCount.get());
        long resetInSeconds = Math.max(0, (WINDOW_DURATION_MS - (now - window.windowStart)) / 1000);

        return new RateLimitInfo(maxRequestsPerMinute, remaining, resetInSeconds);
    }

    // ============================================================
    // INNER CLASSES — Data structures for rate tracking
    // ============================================================

    /**
     * Tracks the request count and window start time for one client.
     * AtomicInteger ensures thread-safe increment without synchronized.
     */
    private static class RequestWindow {
        volatile long windowStart;         // volatile: ensures visibility across threads
        AtomicInteger requestCount;         // Atomic: CAS-based thread-safe increment

        RequestWindow(long windowStart) {
            this.windowStart = windowStart;
            this.requestCount = new AtomicInteger(0);
        }
    }

    /**
     * DTO for rate limit headers returned in HTTP responses.
     * Standard HTTP headers: X-RateLimit-Limit, X-RateLimit-Remaining, X-RateLimit-Reset
     */
    public record RateLimitInfo(int limit, int remaining, long resetInSeconds) {}
}
