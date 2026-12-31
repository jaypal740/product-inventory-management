package inventory.dto;

import java.math.BigDecimal;

public interface ProductSummary {

    long getProductCount();

    long getEntryCount();

    BigDecimal getInventoryValue();

    /** Null when there is no stock. */
    BigDecimal getAverageStockAgeDays();
}
