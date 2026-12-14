package com.dataflow.engine;

import com.dataflow.engine.service.strategy.CsvParserStrategy;
import com.dataflow.engine.service.strategy.IngestionStrategy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;

/**
 * ============================================================
 * CsvParserStrategyTest — Unit Tests
 * ============================================================
 *
 * Unit tests for the CsvParserStrategy.
 * "Unit" means we test ONE class in isolation, with no DB,
 * no Spring context, no external dependencies.
 *
 * TESTING FRAMEWORKS USED:
 *   - JUnit 5 (@Test, @BeforeEach): Test runner
 *   - AssertJ (assertThat): Fluent assertions (more readable than JUnit's assertEquals)
 *
 * TEST NAMING CONVENTION: methodName_scenario_expectedOutcome
 *   e.g., parse_validCsv_returnsCorrectRecordCount
 *
 * TEST STRUCTURE: Arrange → Act → Assert (AAA Pattern)
 *   Arrange: Set up test data
 *   Act: Call the method under test
 *   Assert: Verify the outcome
 * ============================================================
 */
class CsvParserStrategyTest {

    private CsvParserStrategy strategy;

    /**
     * @BeforeEach runs before EACH test method.
     * Creates a fresh instance so tests don't share state.
     */
    @BeforeEach
    void setUp() {
        strategy = new CsvParserStrategy();
    }

    // ──────────────────────────────────────────────────────────
    // PARSE TESTS
    // ──────────────────────────────────────────────────────────

    @Test
    void parse_validCsv_returnsCorrectRecordCount() {
        // Arrange
        String csv = """
                transaction_id,product_id,customer_id,price,quantity,category
                TXN001,PROD_A,CUST_001,29.99,2,Electronics
                TXN002,PROD_B,CUST_002,15.00,1,Books
                TXN003,PROD_C,CUST_003,49.99,3,Clothing
                """;

        // Act
        List<Map<String, String>> records = strategy.parse(csv);

        // Assert
        assertThat(records).hasSize(3);
    }

    @Test
    void parse_validCsv_mapsHeadersToValues() {
        // Arrange
        String csv = """
                transaction_id,product_id,customer_id,price,quantity
                TXN001,PROD_A,CUST_001,29.99,2
                """;

        // Act
        List<Map<String, String>> records = strategy.parse(csv);

        // Assert
        Map<String, String> first = records.get(0);
        assertThat(first.get("transaction_id")).isEqualTo("TXN001");
        assertThat(first.get("product_id")).isEqualTo("PROD_A");
        assertThat(first.get("price")).isEqualTo("29.99");
        assertThat(first.get("quantity")).isEqualTo("2");
    }

    @Test
    void parse_emptyCsv_returnsEmptyList() {
        // Arrange
        String csv = "";

        // Act
        List<Map<String, String>> records = strategy.parse(csv);

        // Assert
        assertThat(records).isEmpty();
    }

    @Test
    void parse_headerOnlyCsv_returnsEmptyList() {
        // Arrange — only header row, no data rows
        String csv = "transaction_id,product_id,customer_id,price,quantity\n";

        // Act
        List<Map<String, String>> records = strategy.parse(csv);

        // Assert
        assertThat(records).isEmpty();
    }

    @Test
    void parse_normalizedHeaders_lowercasesAndTrimms() {
        // Arrange — headers with spaces and mixed case
        String csv = "Transaction_ID, Product ID, Price\nT001,P001,9.99";

        // Act
        List<Map<String, String>> records = strategy.parse(csv);

        // Assert — headers normalized to lowercase with underscores
        assertThat(records.get(0)).containsKey("transaction_id");
        assertThat(records.get(0)).containsKey("product_id");
    }

    // ──────────────────────────────────────────────────────────
    // VALIDATION TESTS
    // ──────────────────────────────────────────────────────────

    @Test
    void validate_validRecord_returnsSuccess() {
        // Arrange
        Map<String, String> record = Map.of(
                "transaction_id", "TXN001",
                "product_id",     "PROD_A",
                "customer_id",    "CUST_001",
                "price",          "29.99",
                "quantity",       "2"
        );

        // Act
        IngestionStrategy.ValidationResult result = strategy.validate(record);

        // Assert
        assertThat(result.isValid()).isTrue();
        assertThat(result.errorMessage()).isNull();
    }

    @Test
    void validate_missingRequiredField_returnsFailure() {
        // Arrange — 'price' is missing
        Map<String, String> record = Map.of(
                "transaction_id", "TXN001",
                "product_id",     "PROD_A",
                "customer_id",    "CUST_001",
                "quantity",       "2"
        );

        // Act
        IngestionStrategy.ValidationResult result = strategy.validate(record);

        // Assert
        assertThat(result.isValid()).isFalse();
        assertThat(result.errorMessage()).contains("price");
    }

    @Test
    void validate_negativePrice_returnsFailure() {
        // Arrange
        Map<String, String> record = Map.of(
                "transaction_id", "TXN001",
                "product_id",     "PROD_A",
                "customer_id",    "CUST_001",
                "price",          "-5.00",   // invalid!
                "quantity",       "2"
        );

        // Act
        IngestionStrategy.ValidationResult result = strategy.validate(record);

        // Assert
        assertThat(result.isValid()).isFalse();
        assertThat(result.errorMessage()).contains("negative");
    }

    @Test
    void validate_zeroQuantity_returnsFailure() {
        // Arrange
        Map<String, String> record = Map.of(
                "transaction_id", "TXN001",
                "product_id",     "PROD_A",
                "customer_id",    "CUST_001",
                "price",          "9.99",
                "quantity",       "0"        // must be positive
        );

        // Act
        IngestionStrategy.ValidationResult result = strategy.validate(record);

        // Assert
        assertThat(result.isValid()).isFalse();
        assertThat(result.errorMessage()).containsIgnoringCase("positive");
    }

    @Test
    void validate_nonNumericPrice_returnsFailure() {
        // Arrange
        Map<String, String> record = Map.of(
                "transaction_id", "TXN001",
                "product_id",     "PROD_A",
                "customer_id",    "CUST_001",
                "price",          "twenty-dollars",  // invalid!
                "quantity",       "1"
        );

        // Act
        IngestionStrategy.ValidationResult result = strategy.validate(record);

        // Assert
        assertThat(result.isValid()).isFalse();
        assertThat(result.errorMessage()).containsIgnoringCase("valid number");
    }

    @Test
    void getStrategyName_returnsCsv() {
        assertThat(strategy.getStrategyName()).isEqualTo("CSV");
    }
}
