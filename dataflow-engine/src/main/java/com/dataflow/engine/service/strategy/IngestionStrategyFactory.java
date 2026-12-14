package com.dataflow.engine.service.strategy;

import com.dataflow.engine.model.DataType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * ============================================================
 * IngestionStrategyFactory — The Strategy Selector
 * ============================================================
 *
 * This factory is responsible for returning the right
 * IngestionStrategy based on the DataType of a job.
 *
 * FACTORY PATTERN:
 *   Encapsulates the creation/selection logic.
 *   The caller (JobProcessingService) doesn't need to know
 *   which concrete strategy to use — it just asks the factory.
 *
 * HOW IT WORKS:
 *   Instead of a big if-else block, we use a Map<DataType, Strategy>.
 *   Looking up a strategy is O(1) instead of O(n) for if-else chains.
 *
 *   strategies.get(DataType.CSV) → CsvParserStrategy
 *   strategies.get(DataType.JSON) → JsonParserStrategy
 *
 * WHY MAP OVER IF-ELSE?
 *   if (type == CSV) return csvStrategy;
 *   else if (type == JSON) return jsonStrategy;
 *   // Adding XML requires modifying this method — BAD
 *
 *   vs Map<DataType, Strategy>:
 *   // Adding XML means adding one entry to the map — GOOD
 *   // Open/Closed Principle respected
 *
 * @RequiredArgsConstructor: Spring injects BOTH strategy beans.
 *   Spring sees CsvParserStrategy and JsonParserStrategy are @Component,
 *   so it creates them and injects them here automatically.
 * ============================================================
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class IngestionStrategyFactory {

    private final CsvParserStrategy csvParserStrategy;
    private final JsonParserStrategy jsonParserStrategy;

    /**
     * Returns the appropriate parsing strategy for the given data type.
     *
     * The Map is built lazily (on first call) via a private method.
     * This avoids recreating the map on every call.
     *
     * @param dataType The DataType enum (CSV or JSON)
     * @return The correct IngestionStrategy implementation
     * @throws IllegalArgumentException if no strategy exists for the type
     */
    public IngestionStrategy getStrategy(DataType dataType) {
        IngestionStrategy strategy = buildStrategyMap().get(dataType);

        if (strategy == null) {
            throw new IllegalArgumentException(
                    "No ingestion strategy found for data type: " + dataType +
                    ". Supported types: " + buildStrategyMap().keySet()
            );
        }

        log.debug("Selected strategy '{}' for data type '{}'", strategy.getStrategyName(), dataType);
        return strategy;
    }

    /**
     * Builds the lookup map.
     * In production, this could be cached as a field initialized in @PostConstruct.
     * Kept as a method for readability here.
     */
    private Map<DataType, IngestionStrategy> buildStrategyMap() {
        return Map.of(
                DataType.CSV,  csvParserStrategy,
                DataType.JSON, jsonParserStrategy
        );
    }
}
