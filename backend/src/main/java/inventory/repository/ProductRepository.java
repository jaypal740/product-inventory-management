package inventory.repository;

import java.time.LocalDate;
import java.util.List;

import inventory.dto.ProductEntry;
import inventory.dto.ProductSummary;
import inventory.entity.Product;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface ProductRepository extends JpaRepository<Product, Long> {

    @Modifying
    @Query(value = "LOCK TABLE product IN SHARE ROW EXCLUSIVE MODE", nativeQuery = true)
    void lockForImport();

    List<ProductEntry.Key> findBySkuIn(List<String> skus);

    /**
     * An empty search or category matches everything. LOCATE, unlike LIKE, has no wildcards to escape.
     */
    @Query("""
            SELECT p FROM Product p
            WHERE (locate(lower(:search), lower(p.sku)) > 0 OR locate(lower(:search), lower(p.name)) > 0)
              AND (:category = '' OR p.category = :category)
            """)
    Page<Product> searchProducts(String search, String category, Pageable page);

    @Query("SELECT DISTINCT p.category FROM Product p ORDER BY p.category")
    List<String> findDistinctCategories();

    @Query(nativeQuery = true, value = """
            SELECT count(DISTINCT sku)                                 AS "productCount",
                   count(*)                                            AS "entryCount",
                   coalesce(sum(unit_price * quantity), 0)             AS "inventoryValue",
                   round(avg(CAST(:today AS date) - purchase_date), 1) AS "averageStockAgeDays"
            FROM product
            """)
    ProductSummary getInventorySummary(LocalDate today);
}
