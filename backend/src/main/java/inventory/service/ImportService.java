package inventory.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import inventory.dto.ImportResult;
import inventory.dto.ImportResult.KnownRow;
import inventory.dto.ParsedSheet;
import inventory.dto.ProductEntry;
import inventory.dto.RowError;
import inventory.reader.Column;
import inventory.reader.InventorySheetReader;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.InputStreamSource;
import org.springframework.stereotype.Service;

@Service
public class ImportService {

    private static final Logger log = LoggerFactory.getLogger(ImportService.class);
    private static final String DUPLICATE_COLUMNS = Column.SKU.header + " + " + Column.PURCHASE_DATE.header;

    private final InventorySheetReader inventorySheetReader;
    private final ProductService productService;

    ImportService(InventorySheetReader inventorySheetReader, ProductService productService) {
        this.inventorySheetReader = inventorySheetReader;
        this.productService = productService;
    }

    public ImportResult importWorkbook(InputStreamSource file) {
        long startedAt = System.nanoTime();
        // Parse before opening the database transaction.
        ParsedSheet parsedSheet = inventorySheetReader.read(file);
        List<RowError> errors = new ArrayList<>(parsedSheet.errors());

        List<ProductEntry> uniqueEntries = collectUniqueEntries(parsedSheet.entries(), errors);
        List<KnownRow> alreadyImported = productService.saveNewProducts(uniqueEntries);

        errors.sort(Comparator.comparingInt(RowError::row));
        int importedCount = uniqueEntries.size() - alreadyImported.size();
        int rejectedCount = parsedSheet.totalRows() - uniqueEntries.size();
        log.info("Workbook processed rows={} imported={} rejected={} existing={} durationMs={}",
                parsedSheet.totalRows(), importedCount, rejectedCount, alreadyImported.size(),
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt));
        return new ImportResult(parsedSheet.totalRows(), importedCount, rejectedCount, alreadyImported, errors);
    }

    private static List<ProductEntry> collectUniqueEntries(List<ProductEntry> entries, List<RowError> errors) {
        Map<ProductEntry.Key, ProductEntry> firstEntryByKey = new LinkedHashMap<>();
        for (ProductEntry entry : entries) {
            ProductEntry firstEntry = firstEntryByKey.putIfAbsent(entry.key(), entry);
            if (firstEntry != null) {
                errors.add(new RowError(entry.row(), DUPLICATE_COLUMNS,
                        "%s on %s is already in row %d"
                                .formatted(entry.sku(), entry.purchaseDate(), firstEntry.row())));
            }
        }
        return List.copyOf(firstEntryByKey.values());
    }
}
