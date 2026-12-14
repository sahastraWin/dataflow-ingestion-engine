package com.dataflow.engine.service.strategy;

import java.util.List;
import java.util.Map;

/**
 * ============================================================
 * IngestionStrategy — The Strategy Pattern Interface
 * ============================================================
 *
 * THE STRATEGY PATTERN:
 *   Define a family of algorithms (parsing strategies), encapsulate
 *   each one, and make them interchangeable. Strategy lets the
 *   algorithm vary independently from clients that use it.
 *
 * REAL-WORLD ANALOGY:
 *   Think of sorting algorithms. You might have BubbleSort,
 *   QuickSort, MergeSort. They all "sort" things, but differently.
 *   The Strategy Pattern lets you swap them at runtime.
 *
 * OUR USE CASE:
 *   We support CSV and JSON data formats. Both need to be:
 *     1. Parsed into a list of records (Map<String, String>)
 *     2. Validated field-by-field
 *
 *   Without Strategy Pattern:
 *     if (dataType == CSV) { ... 50 lines of CSV logic ... }
 *     else if (dataType == JSON) { ... 50 lines of JSON logic ... }
 *     // Adding XML means modifying this class — violates Open/Closed!
 *
 *   With Strategy Pattern:
 *     strategy.parse(data) // works for ANY format
 *     // Adding XML = write XmlParserStrategy, register it. Done.
 *
 * ============================================================
 * OPEN/CLOSED PRINCIPLE (from SOLID):
 * ============================================================
 *   Classes should be OPEN for extension, CLOSED for modification.
 *   Adding a new format requires ZERO changes to existing code.
 *   Just implement this interface and register it.
 * ============================================================
 *
 * Each strategy returns a List of records, where each record is
 * a Map<String, String> — fieldName → fieldValue.
 * Example: {"product_id": "P001", "price": "29.99", "qty": "5"}
 */
public interface IngestionStrategy {

    /**
     * Parse raw string content into a list of records.
     *
     * Each record is a Map where:
     *   Key   = field/column name (e.g., "product_id", "price")
     *   Value = field value as a string (we validate type later)
     *
     * @param rawContent The raw string content (CSV text or JSON text)
     * @return List of records, each as a Map of field → value
     * @throws com.dataflow.engine.exception.ParsingException if content is malformed
     */
    List<Map<String, String>> parse(String rawContent);

    /**
     * Validate a single record against business rules.
     *
     * Rules checked (for e-commerce transactions):
     *   - Required fields must not be null or blank
     *   - Numeric fields must be parseable as numbers
     *   - Price must be >= 0
     *   - Quantity must be a positive integer
     *
     * @param record A single parsed record
     * @return ValidationResult with isValid flag and any error messages
     */
    ValidationResult validate(Map<String, String> record);

    /**
     * Returns the name of this strategy for logging purposes.
     * Example: "CSV", "JSON"
     */
    String getStrategyName();

    // ============================================================
    // NESTED CLASS: ValidationResult
    // ============================================================
    // A value object that bundles the validation outcome.
    // We use a record here (Java 16+) for immutability and brevity.
    // A record auto-generates constructor, getters, equals, hashCode.
    record ValidationResult(boolean isValid, String errorMessage) {

        /**
         * Factory method for a successful validation.
         */
        public static ValidationResult success() {
            return new ValidationResult(true, null);
        }

        /**
         * Factory method for a failed validation with a reason.
         */
        public static ValidationResult failure(String reason) {
            return new ValidationResult(false, reason);
        }
    }
}
