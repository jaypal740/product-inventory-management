package inventory.product;

import java.math.BigDecimal;
import java.time.LocalDate;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.PagingAndSortingRepository;

interface ProductRepository extends PagingAndSortingRepository<Product, Long> {

    @Query(nativeQuery = true, value = """
            SELECT count(DISTINCT sku)                               AS "productCount",
                   count(*)                                          AS "entryCount",
                   coalesce(sum(unit_price * quantity), 0)           AS "inventoryValue",
                   round(avg(CAST(:today AS date) - purchase_date), 1) AS "averageStockAgeDays"
            FROM product
            """)
    Summary summarise(LocalDate today);

    interface Summary {

        long getProductCount();

        long getEntryCount();

        BigDecimal getInventoryValue();

        /** Null when there is no stock. */
        BigDecimal getAverageStockAgeDays();
    }
}
