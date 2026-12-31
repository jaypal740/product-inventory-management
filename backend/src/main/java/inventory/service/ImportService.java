package inventory.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import inventory.dto.ImportResult;
import inventory.dto.ImportResult.KnownRow;
import inventory.dto.ParsedSheet;
import inventory.dto.ProductEntry;
import inventory.dto.RowError;
import inventory.reader.Column;
import inventory.reader.InventorySheetReader;
import inventory.repository.ImportRepository;

import org.springframework.core.io.InputStreamSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class ImportService {

    private static final String DUPLICATE_COLUMNS = Column.SKU.header + " + " + Column.PURCHASE_DATE.header;

    private final InventorySheetReader reader;
    private final ImportRepository repository;
    private final TransactionTemplate transactions;

    ImportService(InventorySheetReader reader, ImportRepository repository, TransactionTemplate transactions) {
        this.reader = reader;
        this.repository = repository;
        this.transactions = transactions;
    }

    public ImportResult importFile(InputStreamSource file) {
        // Read before the transaction starts, so a slow file does not hold a database connection.
        ParsedSheet sheet = reader.read(file);
        List<RowError> errors = new ArrayList<>(sheet.errors());

        List<ProductEntry> unique = withoutRepeats(sheet.entries(), errors);
        List<KnownRow> alreadyImported = transactions.execute(status -> repository.insertNew(unique));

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
}
