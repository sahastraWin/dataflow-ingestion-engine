package com.dataflow.engine.exception;
/** Thrown when CSV/JSON content cannot be parsed. Maps to HTTP 400. */
public class ParsingException extends DataFlowException {
    public ParsingException(String message) { super(message); }
    public ParsingException(String message, Throwable cause) { super(message, cause); }
}
