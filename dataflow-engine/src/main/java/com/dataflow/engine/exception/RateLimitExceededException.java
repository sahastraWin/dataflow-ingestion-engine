package com.dataflow.engine.exception;
/** Thrown when a client exceeds their request quota. Maps to HTTP 429. */
public class RateLimitExceededException extends DataFlowException {
    public RateLimitExceededException(String message) { super(message); }
}
