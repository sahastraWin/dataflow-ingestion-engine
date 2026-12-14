package com.dataflow.engine.exception;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

/**
 * ============================================================
 * GlobalExceptionHandler — Centralized Error Handling
 * ============================================================
 *
 * @RestControllerAdvice: A special Spring component that intercepts
 * exceptions thrown by ANY @RestController across the whole application.
 *
 * Without this: Unhandled exceptions → Spring's default white-label error page
 *               (ugly HTML, leaks stack traces to API clients — BAD)
 *
 * With this: Every exception maps to a clean JSON error response:
 * {
 *   "status": 404,
 *   "error": "NOT_FOUND",
 *   "message": "Job not found with ID: 99",
 *   "timestamp": "2024-01-15T10:30:00"
 * }
 *
 * ============================================================
 * HOW IT WORKS (AOP Mechanism):
 * ============================================================
 *   1. Controller method throws Exception
 *   2. Spring's DispatcherServlet catches it
 *   3. Spring looks for an @ExceptionHandler that matches the type
 *   4. Routes to the matching handler method here
 *   5. This method returns a ResponseEntity with proper HTTP status
 *
 * The @ExceptionHandler methods are matched by exception type.
 * Most-specific match wins (subclass beats superclass).
 * ============================================================
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    /**
     * Handle 404: Job not found.
     * HTTP 404 NOT_FOUND
     */
    @ExceptionHandler(JobNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleJobNotFound(JobNotFoundException ex) {
        log.warn("Job not found: {}", ex.getMessage());
        return ResponseEntity
                .status(HttpStatus.NOT_FOUND)
                .body(new ErrorResponse(404, "NOT_FOUND", ex.getMessage()));
    }

    /**
     * Handle 429: Rate limit exceeded.
     * HTTP 429 TOO_MANY_REQUESTS
     *
     * We also include the Retry-After header as per RFC 6585.
     * This tells clients how long to wait before retrying.
     */
    @ExceptionHandler(RateLimitExceededException.class)
    public ResponseEntity<ErrorResponse> handleRateLimit(RateLimitExceededException ex) {
        log.warn("Rate limit exceeded: {}", ex.getMessage());
        return ResponseEntity
                .status(HttpStatus.TOO_MANY_REQUESTS)
                .header("Retry-After", "60")
                .body(new ErrorResponse(429, "RATE_LIMIT_EXCEEDED", ex.getMessage()));
    }

    /**
     * Handle 400: Parsing/format errors in submitted data.
     * HTTP 400 BAD_REQUEST
     */
    @ExceptionHandler(ParsingException.class)
    public ResponseEntity<ErrorResponse> handleParsing(ParsingException ex) {
        log.warn("Parsing error: {}", ex.getMessage());
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(new ErrorResponse(400, "PARSING_ERROR", ex.getMessage()));
    }

    /**
     * Handle 400: Bean Validation failures (@NotBlank, @Size, etc.)
     *
     * When @Valid fails in a controller, Spring throws
     * MethodArgumentNotValidException with a list of FieldErrors.
     * We extract all field errors into a readable map.
     *
     * Example response:
     * {
     *   "status": 400,
     *   "error": "VALIDATION_FAILED",
     *   "message": "Request validation failed",
     *   "fieldErrors": {
     *     "jobName": "jobName is required and cannot be blank",
     *     "dataType": "dataType is required (CSV or JSON)"
     *   }
     * }
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleValidation(MethodArgumentNotValidException ex) {
        Map<String, String> fieldErrors = new HashMap<>();
        for (FieldError fieldError : ex.getBindingResult().getFieldErrors()) {
            fieldErrors.put(fieldError.getField(), fieldError.getDefaultMessage());
        }
        log.warn("Validation failed: {}", fieldErrors);

        ErrorResponse response = new ErrorResponse(400, "VALIDATION_FAILED",
                "Request validation failed");
        response.setFieldErrors(fieldErrors);

        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
    }

    /**
     * Handle 409: Illegal state transitions (e.g., cancelling a running job).
     * HTTP 409 CONFLICT
     */
    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ErrorResponse> handleIllegalState(IllegalStateException ex) {
        log.warn("Illegal state: {}", ex.getMessage());
        return ResponseEntity
                .status(HttpStatus.CONFLICT)
                .body(new ErrorResponse(409, "ILLEGAL_STATE", ex.getMessage()));
    }

    /**
     * Handle 404 for missing static resources or unmapped routes.
     * Prevents NoResourceFoundException from being logged as a full stack trace error.
     */
    @ExceptionHandler(org.springframework.web.servlet.resource.NoResourceFoundException.class)
    public ResponseEntity<ErrorResponse> handleNoResourceFound(org.springframework.web.servlet.resource.NoResourceFoundException ex) {
        log.warn("Resource not found: {}", ex.getMessage());
        return ResponseEntity
                .status(HttpStatus.NOT_FOUND)
                .body(new ErrorResponse(404, "NOT_FOUND", "Resource not found"));
    }

    /**
     * Catch-all: Any unhandled exception → 500 Internal Server Error.
     * We log the full stack trace but return a generic message to the client
     * (never leak internal details like stack traces to API consumers).
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleGeneric(Exception ex) {
        log.error("Unhandled exception: {}", ex.getMessage(), ex);
        return ResponseEntity
                .status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ErrorResponse(500, "INTERNAL_SERVER_ERROR",
                        "An unexpected error occurred. Please contact support."));
    }

    // ============================================================
    // ERROR RESPONSE DTO
    // ============================================================

    /**
     * The standard error response format returned to API clients.
     * All errors look the same — clients only need one parser.
     */
    @lombok.Data
    @lombok.NoArgsConstructor
    @lombok.AllArgsConstructor
    public static class ErrorResponse {
        private int status;
        private String error;
        private String message;
        private LocalDateTime timestamp = LocalDateTime.now();
        private Map<String, String> fieldErrors; // Only set for validation errors

        public ErrorResponse(int status, String error, String message) {
            this.status = status;
            this.error = error;
            this.message = message;
            this.timestamp = LocalDateTime.now();
        }
    }
}
