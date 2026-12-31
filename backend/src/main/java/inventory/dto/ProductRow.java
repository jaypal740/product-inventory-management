package inventory.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

import inventory.entity.Product;

public record ProductRow(
        long id,
        String sku,
        String name,
        String category,
        LocalDate purchaseDate,
        BigDecimal unitPrice,
        int quantity,
        long stockAgeDays
) {

    public static ProductRow of(Product product, LocalDate today) {
        return new ProductRow(product.getId(), product.getSku(), product.getName(), product.getCategory(),
                product.getPurchaseDate(), product.getUnitPrice(), product.getQuantity(),
                ChronoUnit.DAYS.between(product.getPurchaseDate(), today));
    }
}
