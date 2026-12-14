package com.dataflow.engine.exception;
/** Thrown when a job ID doesn't exist in the database. Maps to HTTP 404. */
public class JobNotFoundException extends DataFlowException {
    public JobNotFoundException(String message) { super(message); }
}
