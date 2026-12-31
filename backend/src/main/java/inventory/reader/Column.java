package inventory.reader;

public enum Column {

    SKU("Product SKU"),
    NAME("Product Name"),
    CATEGORY("Category"),
    PURCHASE_DATE("Purchase Date"),
    UNIT_PRICE("Unit Price"),
    QUANTITY("Quantity");

    public final String header;

    Column(String header) {
        this.header = header;
    }

    boolean matches(String text) {
        return CellReader.normaliseSpaces(text).equalsIgnoreCase(header);
    }
}
