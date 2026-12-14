package com.dataflow.engine.model;

/**
 * ============================================================
 * DataType — Supported Ingestion Formats
 * ============================================================
 *
 * This enum drives the Strategy Pattern selection.
 * When a job is submitted, the client specifies the dataType.
 * The JobProcessingService uses this to select the correct
 * parser strategy: CsvParserStrategy or JsonParserStrategy.
 *
 * Adding a new format (e.g., PARQUET, XML) is as simple as:
 *   1. Add the enum constant here
 *   2. Implement the IngestionStrategy interface
 *   3. Register it in the StrategyFactory
 *   No other code needs to change — this is the Open/Closed Principle.
 * ============================================================
 */
public enum DataType {

    /**
     * Comma-Separated Values format.
     * Expected: First row is header, remaining rows are data.
     * Parsed by: CsvParserStrategy
     */
    CSV,

    /**
     * JavaScript Object Notation format.
     * Expected: A JSON array of objects, or newline-delimited JSON.
     * Parsed by: JsonParserStrategy
     */
    JSON
}
