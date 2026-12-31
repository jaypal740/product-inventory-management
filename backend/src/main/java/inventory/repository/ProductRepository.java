package inventory.repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import inventory.dto.ProductSummary;
import inventory.entity.Product;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ProductRepository extends JpaRepository<Product, Long> {

    /**
     * Returns the zero-based positions of inserted purchases in the original list.
     */
    default Set<Integer> insertNewPurchases(List<Product> products) {
        return insertPurchaseBatch(
                products.stream().map(Product::getSku).toArray(String[]::new),
                products.stream().map(Product::getName).toArray(String[]::new),
                products.stream().map(Product::getCategory).toArray(String[]::new),
                products.stream().map(Product::getPurchaseDate).toArray(LocalDate[]::new),
                products.stream().map(Product::getUnitPrice).toArray(BigDecimal[]::new),
                products.stream().map(Product::getQuantity).toArray(Integer[]::new));
    }

    // Insert in key order so overlapping imports acquire conflicting keys in the same order.
    @Query(nativeQuery = true, value = """
            WITH incoming AS (
                SELECT * FROM unnest(:skus, :names, :categories, :dates, :prices, :quantities)
                WITH ORDINALITY AS items(sku, name, category, purchase_date, unit_price, quantity, pos)
            ), inserted AS (
                INSERT INTO product (sku, name, category, purchase_date, unit_price, quantity)
                SELECT sku, name, category, purchase_date, unit_price, quantity
                FROM incoming ORDER BY sku COLLATE "C", purchase_date, pos
                ON CONFLICT (sku, purchase_date) DO NOTHING
                RETURNING sku, purchase_date
            )
            SELECT CAST(min(pos) - 1 AS integer)
            FROM incoming JOIN inserted USING (sku, purchase_date)
            GROUP BY sku, purchase_date
            """)
    Set<Integer> insertPurchaseBatch(
            String[] skus,
            String[] names,
            String[] categories,
            LocalDate[] dates,
            BigDecimal[] prices,
            Integer[] quantities
    );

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
