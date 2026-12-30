package inventory.product;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface ProductRepository extends Repository<Product, Long> {

    /** An empty search or category matches everything. LOCATE, unlike LIKE, has no wildcards to escape. */
    @Query("""
            SELECT p FROM Product p
            WHERE (locate(lower(:search), lower(p.sku)) > 0 OR locate(lower(:search), lower(p.name)) > 0)
              AND (:category = '' OR p.category = :category)
            """)
    Page<Product> find(String search, String category, Pageable page);

    @Query("SELECT DISTINCT p.category FROM Product p ORDER BY p.category")
    List<String> categories();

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
