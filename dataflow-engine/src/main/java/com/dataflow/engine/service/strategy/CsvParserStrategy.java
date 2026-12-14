package com.dataflow.engine.service.strategy;

import com.dataflow.engine.exception.ParsingException;
import com.opencsv.CSVReader;
import com.opencsv.exceptions.CsvException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.StringReader;
import java.util.*;

/**
 * ============================================================
 * CsvParserStrategy — Concrete Strategy for CSV Data
 * ============================================================
 *
 * This class is one concrete implementation of the IngestionStrategy
 * interface. It knows everything about parsing and validating CSV data.
 *
 * @Component: Tells Spring to instantiate this class as a Bean
 *             and make it available for injection.
 *
 * @Slf4j: Lombok annotation that injects a Logger.
 *   Equivalent to: private static final Logger log = LoggerFactory.getLogger(...)
 *
 * ============================================================
 * CSV FORMAT EXPECTED:
 * ============================================================
 *   Row 0  (header): transaction_id,product_id,customer_id,price,quantity,category
 *   Row 1+ (data):   TXN001,PROD_A,CUST_123,29.99,2,Electronics
 *   ...
 *
 * ============================================================
 * WHY OPENCSV INSTEAD OF String.split(",")?
 * ============================================================
 *   Simple split(",") breaks on:
 *     "Smith, John",Electronics   <- comma inside a quoted field
 *     "Say ""hello""",Greeting    <- escaped quotes inside field
 *
 *   OpenCSV handles RFC 4180 (the CSV standard) correctly.
 * ============================================================
 */
@Slf4j
@Component  // Registered as a Spring Bean so it can be injected
public class CsvParserStrategy implements IngestionStrategy {

    /**
     * Required fields for an e-commerce transaction record.
     * Any record missing these fields will fail validation.
     * Made static final so it's computed once, not on every call.
     */
    private static final Set<String> REQUIRED_FIELDS = Set.of(
            "transaction_id", "product_id", "customer_id", "price", "quantity"
    );

    /**
     * Fields that must be parseable as numeric values.
     */
    private static final Set<String> NUMERIC_FIELDS = Set.of("price", "quantity");

    /**
     * ============================================================
     * PARSE METHOD — Core CSV Parsing Logic
     * ============================================================
     *
     * ALGORITHM:
     *   1. Use OpenCSV to read all rows into a List<String[]>
     *   2. Extract Row 0 as the header → defines column names
     *   3. For each subsequent row, zip header + row into a Map
     *   4. Return the list of maps
     *
     * TIME COMPLEXITY: O(n * m) where n = rows, m = columns
     * SPACE COMPLEXITY: O(n * m) — we hold all records in memory
     *
     * PRODUCTION NOTE: For truly massive files (100GB+), you'd use
     * a streaming parser instead of loading everything at once.
     * Apache Commons CSV supports streaming. We use batch here
     * because our max-file-size is 100MB.
     */
    @Override
    public List<Map<String, String>> parse(String rawContent) {
        log.debug("Starting CSV parsing, content length: {} chars", rawContent.length());

        List<Map<String, String>> records = new ArrayList<>();

        try (CSVReader csvReader = new CSVReader(new StringReader(rawContent))) {

            // Read ALL rows at once into memory.
            // Each element of allRows is a String[] representing one CSV row.
            List<String[]> allRows = csvReader.readAll();

            if (allRows == null || allRows.isEmpty()) {
                log.warn("CSV content is empty — no rows found");
                return records; // Return empty list, not an error
            }

            // Row 0 is the HEADER row. It defines column names.
            // We lowercase and trim all header names for normalization.
            String[] headers = allRows.get(0);
            List<String> normalizedHeaders = Arrays.stream(headers)
                    .map(h -> h.trim().toLowerCase().replace(" ", "_"))
                    .toList();

            log.debug("CSV headers detected: {}", normalizedHeaders);

            // Process data rows (skip index 0 which is the header)
            for (int rowIndex = 1; rowIndex < allRows.size(); rowIndex++) {
                String[] row = allRows.get(rowIndex);

                // Skip completely blank rows (happens at end of files often)
                if (isBlankRow(row)) {
                    log.debug("Skipping blank row at index {}", rowIndex);
                    continue;
                }

                // Build a Map: columnName → value
                // Example: {"transaction_id": "TXN001", "price": "29.99"}
                Map<String, String> record = new LinkedHashMap<>(); // LinkedHashMap preserves insertion order

                for (int colIndex = 0; colIndex < normalizedHeaders.size(); colIndex++) {
                    // Guard: row might have fewer columns than header (malformed CSV)
                    String value = (colIndex < row.length) ? row[colIndex].trim() : "";
                    record.put(normalizedHeaders.get(colIndex), value);
                }

                records.add(record);
            }

            log.debug("CSV parsing complete: {} records extracted", records.size());
            return records;

        } catch (CsvException | java.io.IOException e) {
            // Convert library-specific exception to our domain exception
            throw new ParsingException("Failed to parse CSV content: " + e.getMessage(), e);
        }
    }

    /**
     * ============================================================
     * VALIDATE METHOD — Business Rule Validation
     * ============================================================
     *
     * Validates one record against our e-commerce data rules.
     * Returns a ValidationResult (success or failure with reason).
     *
     * This runs PER RECORD inside the worker thread during processing.
     *
     * VALIDATION RULES:
     *   1. All required fields must be present and non-empty
     *   2. Numeric fields (price, quantity) must be parseable as numbers
     *   3. Price must be >= 0
     *   4. Quantity must be a positive integer
     *   5. transaction_id must not exceed 50 characters
     */
    @Override
    public ValidationResult validate(Map<String, String> record) {

        // ----- RULE 1: Required fields must be present and non-empty -----
        for (String requiredField : REQUIRED_FIELDS) {
            String value = record.get(requiredField);
            if (value == null || value.isBlank()) {
                return ValidationResult.failure(
                        "Required field '" + requiredField + "' is missing or empty"
                );
            }
        }

        // ----- RULE 2 & 3: Price must be a non-negative number -----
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

        // ----- RULE 4: Quantity must be a positive integer -----
        String quantityStr = record.get("quantity");
        if (quantityStr != null && !quantityStr.isBlank()) {
            try {
                int quantity = Integer.parseInt(quantityStr.trim());
                if (quantity <= 0) {
                    return ValidationResult.failure("Quantity must be positive, got: " + quantity);
                }
            } catch (NumberFormatException e) {
                return ValidationResult.failure("Quantity is not a valid integer: '" + quantityStr + "'");
            }
        }

        // ----- RULE 5: transaction_id length check -----
        String txnId = record.get("transaction_id");
        if (txnId != null && txnId.length() > 50) {
            return ValidationResult.failure(
                    "transaction_id exceeds max length of 50 chars: length=" + txnId.length()
            );
        }

        return ValidationResult.success();
    }

    @Override
    public String getStrategyName() {
        return "CSV";
    }

    /**
     * Helper: Check if a CSV row is entirely blank.
     * Some CSV files have trailing empty lines.
     */
    private boolean isBlankRow(String[] row) {
        if (row == null || row.length == 0) return true;
        for (String cell : row) {
            if (cell != null && !cell.isBlank()) return false;
        }
        return true;
    }
}
