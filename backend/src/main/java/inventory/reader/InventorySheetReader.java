package inventory.reader;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.zip.ZipInputStream;

import inventory.config.ImportProperties;
import inventory.dto.ParsedSheet;
import inventory.dto.ProductEntry;
import inventory.dto.RowError;
import inventory.entity.Product;
import inventory.exception.InvalidCellException;
import inventory.exception.InvalidFileException;

import org.apache.poi.EncryptedDocumentException;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.springframework.core.io.InputStreamSource;
import org.springframework.stereotype.Component;

@Component
public class InventorySheetReader {

    private static final long UNZIPPED_BYTES_PER_ROW = 1_000;
    private static final long BYTES_PER_MB = 1_000_000;
    private static final long MIN_UNZIPPED_LIMIT = 10 * BYTES_PER_MB;
    private static final String UNREADABLE = "The file is not a readable Excel workbook (.xlsx or .xls)";

    private final Clock clock;
    private final int maxRows;

    public InventorySheetReader(Clock clock, ImportProperties importProperties) {
        this.clock = clock;
        this.maxRows = importProperties.maxRows();
    }

    /**
     * Reads one workbook at a time to limit peak memory usage.
     */
    public synchronized ParsedSheet read(InputStreamSource file) {
        validateUncompressedSize(file);
        try (InputStream content = file.getInputStream(); Workbook workbook = openWorkbook(content)) {
            if (workbook.getNumberOfSheets() == 0) {
                throw new InvalidFileException("The workbook has no sheets");
            }
            return parseSheet(workbook.getSheetAt(0), new CellReader(workbook));
        } catch (IOException e) {
            throw new InvalidFileException("The file could not be read", e);
        }
    }

    /**
     * An .xlsx is a zip file, so a small upload can expand to far more than fits in memory.
     */
    private void validateUncompressedSize(InputStreamSource file) {
        long maxUncompressedBytes = Math.max(MIN_UNZIPPED_LIMIT, maxRows * UNZIPPED_BYTES_PER_ROW);
        long uncompressedBytes = 0;
        try (var zip = new ZipInputStream(file.getInputStream())) {
            while (zip.getNextEntry() != null) {
                var buffer = new byte[8192];
                for (int bytesRead = zip.read(buffer); bytesRead != -1; bytesRead = zip.read(buffer)) {
                    uncompressedBytes += bytesRead;
                    if (uncompressedBytes > maxUncompressedBytes) {
                        throw new InvalidFileException(
                                "The workbook holds more than %d MB of content. Remove pictures or import fewer rows"
                                        .formatted(maxUncompressedBytes / BYTES_PER_MB));
                    }
                }
            }
        } catch (IOException e) {
            throw new InvalidFileException(UNREADABLE, e);
        }
    }

    private static Workbook openWorkbook(InputStream file) {
        try {
            return WorkbookFactory.create(file);
        } catch (EncryptedDocumentException e) {
            throw new InvalidFileException("The file is password-protected. Remove the password and try again", e);
        } catch (IOException | RuntimeException e) {
            // POI reports damaged or foreign files through several unrelated runtime exceptions.
            throw new InvalidFileException(UNREADABLE, e);
        }
    }

    private ParsedSheet parseSheet(Sheet sheet, CellReader cellReader) {
        LocalDate today = LocalDate.now(clock);
        Map<Column, Integer> columnIndexes = null;
        int totalRows = 0;
        List<ProductEntry> entries = new ArrayList<>();
        List<RowError> errors = new ArrayList<>();

        for (Row row : sheet) {
            if (columnIndexes == null) {
                if (!isBlank(row, cellReader)) {
                    columnIndexes = mapHeaderColumns(row, cellReader);
                }
                continue;
            }
            if (columnIndexes.values().stream().allMatch(position -> cellReader.isBlank(row.getCell(position)))) {
                continue;
            }
            if (++totalRows > maxRows) {
                throw new InvalidFileException(
                        "The workbook is too large. Import at most %,d rows at a time".formatted(maxRows));
            }
            var rowParser = new RowParser(row, columnIndexes, cellReader);
            ProductEntry entry = rowParser.parse(today);
            if (rowParser.errors.isEmpty()) {
                entries.add(entry);
            } else {
                errors.addAll(rowParser.errors);
            }
        }

        if (columnIndexes == null) {
            throw new InvalidFileException("The first sheet is empty");
        }
        if (totalRows == 0) {
            throw new InvalidFileException("The first sheet has headers but no data rows");
        }
        return new ParsedSheet(totalRows, entries, errors);
    }

    private static boolean isBlank(Row row, CellReader cellReader) {
        for (Cell cell : row) {
            if (!cellReader.isBlank(cell)) {
                return false;
            }
        }
        return true;
    }

    private static Map<Column, Integer> mapHeaderColumns(Row header, CellReader cellReader) {
        Map<Column, Integer> columnIndexes = new EnumMap<>(Column.class);
        for (Cell cell : header) {
            String text = cellReader.getDisplayedText(cell);
            for (Column column : Column.values()) {
                if (column.matches(text) && columnIndexes.put(column, cell.getColumnIndex()) != null) {
                    throw new InvalidFileException("Column '%s' appears more than once".formatted(column.header));
                }
            }
        }
        String missingHeaders = Arrays.stream(Column.values())
                .filter(column -> !columnIndexes.containsKey(column))
                .map(column -> column.header)
                .collect(Collectors.joining(", "));
        if (!missingHeaders.isEmpty()) {
            throw new InvalidFileException("Missing columns in row %d: %s"
                    .formatted(header.getRowNum() + 1, missingHeaders));
        }
        return columnIndexes;
    }

    private static class RowParser {

        private final Row row;
        private final Map<Column, Integer> columnIndexes;
        private final CellReader cellReader;
        private final List<RowError> errors = new ArrayList<>();

        RowParser(Row row, Map<Column, Integer> columnIndexes, CellReader cellReader) {
            this.row = row;
            this.columnIndexes = columnIndexes;
            this.cellReader = cellReader;
        }

        /**
         * Every column is read even after a failure, so the user sees all problems of a row at once.
         */
        ProductEntry parse(LocalDate today) {
            String sku = readCell(Column.SKU, cell -> cellReader.readText(cell, Product.SKU_MAX_LENGTH));
            String name = readCell(Column.NAME, cell -> cellReader.readText(cell, Product.NAME_MAX_LENGTH));
            String category = readCell(Column.CATEGORY, cell -> cellReader.readText(cell, Product.CATEGORY_MAX_LENGTH));
            LocalDate purchaseDate = readCell(Column.PURCHASE_DATE, cell -> cellReader.readPurchaseDate(cell, today));
            BigDecimal unitPrice = readCell(Column.UNIT_PRICE, cellReader::readUnitPrice);
            Integer quantity = readCell(Column.QUANTITY, cellReader::readQuantity);
            return errors.isEmpty()
                    ? new ProductEntry(row.getRowNum() + 1, sku, name, category, purchaseDate, unitPrice, quantity)
                    : null;
        }

        private <T> T readCell(Column column, CellParser<T> cellParser) {
            try {
                return cellParser.parse(row.getCell(columnIndexes.get(column)));
            } catch (InvalidCellException e) {
                errors.add(new RowError(row.getRowNum() + 1, column.header, e.getMessage()));
                return null;
            }
        }
    }

    private interface CellParser<T> {
        T parse(Cell cell) throws InvalidCellException;
    }
}
