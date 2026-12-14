package com.dataflow.engine.exception;
/** Base exception for all DataFlow domain errors. */
public class DataFlowException extends RuntimeException {
    public DataFlowException(String message) { super(message); }
    public DataFlowException(String message, Throwable cause) { super(message, cause); }
}
