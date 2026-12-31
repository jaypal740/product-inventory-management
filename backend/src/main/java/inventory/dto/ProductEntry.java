package inventory.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

public record ProductEntry(
        int row,
        String sku,
        String name,
        String category,
        LocalDate purchaseDate,
        BigDecimal unitPrice,
        int quantity
) {

    public Key key() {
        return new Key(sku, purchaseDate);
    }

    public record Key(String sku, LocalDate purchaseDate) {
    }
}
