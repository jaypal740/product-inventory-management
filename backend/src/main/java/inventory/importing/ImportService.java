package inventory.importing;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class ImportService {

    private static final String DUPLICATE_COLUMNS = Column.SKU.header + " + " + Column.PURCHASE_DATE.header;

    private final InventorySheetReader reader;
    private final JdbcClient jdbc;

    ImportService(InventorySheetReader reader, JdbcClient jdbc) {
        this.reader = reader;
        this.jdbc = jdbc;
    }

    @Transactional
    public ImportResult importFile(InputStream file) {
        ParsedSheet sheet = reader.read(file);
        List<RowError> errors = new ArrayList<>(sheet.errors());

        List<ProductEntry> unique = withoutRepeats(sheet.entries(), errors);
        int imported = insertNew(unique, errors);

        errors.sort(Comparator.comparingInt(RowError::row));
        return new ImportResult(sheet.totalRows(), imported, sheet.totalRows() - imported, errors);
    }

    private static List<ProductEntry> withoutRepeats(List<ProductEntry> entries, List<RowError> errors) {
        Map<ProductEntry.Key, ProductEntry> firstByKey = new HashMap<>();
        for (ProductEntry entry : entries) {
            ProductEntry first = firstByKey.putIfAbsent(entry.key(), entry);
            if (first != null) {
                errors.add(new RowError(entry.row(), DUPLICATE_COLUMNS,
                        "%s on %s is already in row %d".formatted(entry.sku(), entry.purchaseDate(), first.row())));
            }
        }
        // A fixed order keeps two simultaneous imports of the same products from deadlocking.
        return firstByKey.values().stream()
                .sorted(Comparator.comparing(ProductEntry::sku).thenComparing(ProductEntry::purchaseDate))
                .toList();
    }

    private int insertNew(List<ProductEntry> entries, List<RowError> errors) {
        if (entries.isEmpty()) {
            return 0;
        }
        int[] inserted = jdbc.sql("""
                INSERT INTO product (sku, name, category, purchase_date, unit_price, quantity)
                VALUES (:sku, :name, :category, :purchaseDate, :unitPrice, :quantity)
                ON CONFLICT (sku, purchase_date) DO NOTHING
                """).batch().entries(entries).update();

        for (int i = 0; i < inserted.length; i++) {
            if (inserted[i] == 0) {
                ProductEntry entry = entries.get(i);
                errors.add(new RowError(entry.row(), DUPLICATE_COLUMNS,
                        "%s on %s was imported before".formatted(entry.sku(), entry.purchaseDate())));
            }
        }
        return IntStream.of(inserted).sum();
    }
}
