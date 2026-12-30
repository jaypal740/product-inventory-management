package inventory.importing;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import inventory.importing.ImportResult.KnownRow;

import org.springframework.core.io.InputStreamSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class ImportService {

    private static final String DUPLICATE_COLUMNS = Column.SKU.header + " + " + Column.PURCHASE_DATE.header;

    private final InventorySheetReader reader;
    private final JdbcClient jdbc;
    private final TransactionTemplate transactions;

    ImportService(InventorySheetReader reader, JdbcClient jdbc, TransactionTemplate transactions) {
        this.reader = reader;
        this.jdbc = jdbc;
        this.transactions = transactions;
    }

    public ImportResult importFile(InputStreamSource file) {
        // Read before the transaction starts, so a slow file does not hold a database connection.
        ParsedSheet sheet = reader.read(file);
        List<RowError> errors = new ArrayList<>(sheet.errors());

        List<ProductEntry> unique = withoutRepeats(sheet.entries(), errors);
        List<KnownRow> alreadyImported = transactions.execute(status -> insertNew(unique));

        errors.sort(Comparator.comparingInt(RowError::row));
        int imported = unique.size() - alreadyImported.size();
        return new ImportResult(
                sheet.totalRows(), imported, sheet.totalRows() - unique.size(), alreadyImported, errors);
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

    /** Returns the rows that were not inserted because an earlier import stored them. */
    private List<KnownRow> insertNew(List<ProductEntry> entries) {
        if (entries.isEmpty()) {
            return List.of();
        }
        int[] inserted = jdbc.sql("""
                INSERT INTO product (sku, name, category, purchase_date, unit_price, quantity)
                VALUES (:sku, :name, :category, :purchaseDate, :unitPrice, :quantity)
                ON CONFLICT (sku, purchase_date) DO NOTHING
                """).batch().entries(entries).update();

        return IntStream.range(0, inserted.length)
                .filter(i -> inserted[i] == 0)
                .mapToObj(entries::get)
                .map(entry -> new KnownRow(entry.row(), entry.sku(), entry.purchaseDate()))
                .sorted(Comparator.comparingInt(KnownRow::row))
                .toList();
    }
}
