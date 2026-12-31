package inventory.dto;

import java.math.BigDecimal;

public interface ProductSummary {

    long getProductCount();

    long getEntryCount();

    BigDecimal getInventoryValue();

    /**
     * Returns {@code null} when the inventory is empty.
     */
    BigDecimal getAverageStockAgeDays();
}
