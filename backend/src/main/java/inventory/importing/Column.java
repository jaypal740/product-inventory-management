package inventory.importing;

import java.util.Locale;

enum Column {

    SKU("Product SKU"),
    NAME("Product Name"),
    CATEGORY("Category"),
    PURCHASE_DATE("Purchase Date"),
    UNIT_PRICE("Unit Price"),
    QUANTITY("Quantity");

    final String header;

    Column(String header) {
        this.header = header;
    }

    boolean matches(String text) {
        return text.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT).equals(header.toLowerCase(Locale.ROOT));
    }
}
