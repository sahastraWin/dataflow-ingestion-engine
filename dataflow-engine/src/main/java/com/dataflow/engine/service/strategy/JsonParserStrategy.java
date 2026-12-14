package com.dataflow.engine.service.strategy;

import com.dataflow.engine.exception.ParsingException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * ============================================================
 * JsonParserStrategy — Concrete Strategy for JSON Data
 * ============================================================
 *
 * This is the second concrete implementation of IngestionStrategy.
 * It handles JSON formatted payloads containing e-commerce records.
 *
 * @RequiredArgsConstructor: Lombok generates a constructor that
 *   injects all 'final' fields. Spring uses this for Dependency Injection.
 *   ObjectMapper is Spring's built-in Jackson bean for JSON processing.
 *
 * ============================================================
 * SUPPORTED JSON FORMATS:
 * ============================================================
 *
 * FORMAT 1 — JSON Array (most common):
 * [
 *   {"transaction_id": "T001", "product_id": "P001", "price": 29.99},
 *   {"transaction_id": "T002", "product_id": "P002", "price": 15.00}
 * ]
 *
 * FORMAT 2 — Newline-Delimited JSON (NDJSON / JSON Lines):
 * {"transaction_id": "T001", "product_id": "P001", "price": 29.99}
 * {"transaction_id": "T002", "product_id": "P002", "price": 15.00}
 * (Common in log streaming, Kafka, and big data pipelines)
 *
 * ============================================================
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JsonParserStrategy implements IngestionStrategy {

    /**
     * ObjectMapper is Jackson's main class for parsing JSON.
     * It's thread-safe and expensive to create, so Spring manages
     * it as a singleton bean — we inject it rather than create it.
     */
    private final ObjectMapper objectMapper;

    /**
     * ============================================================
     * PARSE METHOD — JSON Parsing Logic
     * ============================================================
     *
     * We detect whether the content is a JSON array or NDJSON
     * by checking if it starts with '['.
     *
     * TypeReference<List<Map<String, Object>>>:
     *   Jackson's way to handle generic types at runtime.
     *   At compile time, Java erases generic types (type erasure).
     *   TypeReference is a workaround that preserves the type info.
     *
     * We parse all values as Object then convert to String to keep
     * the interface consistent (both CSV and JSON return Map<String,String>).
     *
     * TIME COMPLEXITY: O(n * m) — n records, m fields per record
     * SPACE COMPLEXITY: O(n * m)
     */
    @Override
    public List<Map<String, String>> parse(String rawContent) {
        log.debug("Starting JSON parsing, content length: {} chars", rawContent.length());

        String trimmed = rawContent.trim();

        try {
            List<Map<String, String>> result = new ArrayList<>();

            if (trimmed.startsWith("[")) {
                // ---------- FORMAT 1: JSON Array ----------
                // TypeReference preserves generic type info for Jackson deserialization
                List<Map<String, Object>> rawList = objectMapper.readValue(
                        trimmed,
                        new TypeReference<List<Map<String, Object>>>() {}
                );

                for (Map<String, Object> rawRecord : rawList) {
                    result.add(convertValuesToString(rawRecord));
                }

            } else {
                // ---------- FORMAT 2: Newline-Delimited JSON (NDJSON) ----------
                // Split on newlines, parse each line individually
                String[] lines = trimmed.split("\n");
                for (int i = 0; i < lines.length; i++) {
                    String line = lines[i].trim();
                    if (line.isEmpty()) continue; // skip blank lines

                    try {
                        Map<String, Object> rawRecord = objectMapper.readValue(
                                line,
                                new TypeReference<Map<String, Object>>() {}
                        );
                        result.add(convertValuesToString(rawRecord));
                    } catch (JsonProcessingException e) {
                        // Log the bad line but continue processing others
                        log.warn("Skipping malformed JSON at line {}: {}", i + 1, e.getMessage());
                    }
                }
            }

            log.debug("JSON parsing complete: {} records extracted", result.size());
            return result;

        } catch (JsonProcessingException e) {
            throw new ParsingException("Failed to parse JSON content: " + e.getMessage(), e);
        }
    }

    /**
     * ============================================================
     * VALIDATE METHOD — Business Rules for JSON records
     * ============================================================
     *
     * Same business rules as CSV (they're the same domain model),
     * but JSON may have different type representations.
     *
     * Note: By the time this runs, all values are already Strings
     * (converted in parse()), so validation logic is identical to CSV.
     */
    @Override
    public ValidationResult validate(Map<String, String> record) {
        // Required field validation
        String[] required = {"transaction_id", "product_id", "customer_id", "price", "quantity"};
        for (String field : required) {
            String value = record.get(field);
            if (value == null || value.isBlank()) {
                return ValidationResult.failure("Required field '" + field + "' is missing or empty");
            }
        }

        // Price validation
        String priceStr = record.get("price");
        if (priceStr != null && !priceStr.isBlank()) {
            try {
                double price = Double.parseDouble(priceStr);
                if (price < 0) {
                    return ValidationResult.failure("Price cannot be negative: " + priceStr);
                }
            } catch (NumberFormatException e) {
                return ValidationResult.failure("Price is not a valid number: '" + priceStr + "'");
            }
        }

        // Quantity validation
        String quantityStr = record.get("quantity");
        if (quantityStr != null && !quantityStr.isBlank()) {
            try {
                int quantity = Integer.parseInt(quantityStr.trim());
                if (quantity <= 0) {
                    return ValidationResult.failure("Quantity must be positive, got: " + quantity);
                }
            } catch (NumberFormatException e) {
                return ValidationResult.failure("Quantity is not valid integer: '" + quantityStr + "'");
            }
        }

        return ValidationResult.success();
    }

    @Override
    public String getStrategyName() {
        return "JSON";
    }

    /**
     * ============================================================
     * HELPER: Convert Object values to String
     * ============================================================
     *
     * Jackson deserializes JSON numbers as Integer/Long/Double,
     * booleans as Boolean, etc. We convert all to String for
     * consistency with the CSV parser output.
     *
     * Example: {"price": 29.99} → {"price": "29.99"}
     *
     * We use null-safe toString() to handle null JSON values gracefully.
     */
    private Map<String, String> convertValuesToString(Map<String, Object> rawRecord) {
        Map<String, String> result = new java.util.LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : rawRecord.entrySet()) {
            String key = entry.getKey().trim().toLowerCase().replace(" ", "_");
            String value = (entry.getValue() == null) ? "" : entry.getValue().toString();
            result.put(key, value);
        }
        return result;
    }
}
