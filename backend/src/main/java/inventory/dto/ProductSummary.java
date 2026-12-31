package inventory.dto;

import java.math.BigDecimal;

/**
 * @param averageStockAgeDays null when the inventory is empty
 */
public record ProductSummary(
        long productCount,
        long entryCount,
        BigDecimal inventoryValue,
        BigDecimal averageStockAgeDays
) {
}
