package inventory.importing;

import java.math.BigDecimal;
import java.time.LocalDate;

record ProductEntry(int row, String sku, String name, String category, LocalDate purchaseDate,
                    BigDecimal unitPrice, int quantity) {

    Key key() {
        return new Key(sku, purchaseDate);
    }

    record Key(String sku, LocalDate purchaseDate) {
    }
}
