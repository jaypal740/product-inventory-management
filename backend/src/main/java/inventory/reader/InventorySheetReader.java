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

import inventory.dto.ParsedSheet;
import inventory.dto.ProductEntry;
import inventory.dto.RowError;
import inventory.exception.InvalidCellException;
import inventory.exception.InvalidFileException;

import org.apache.poi.EncryptedDocumentException;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.InputStreamSource;
import org.springframework.stereotype.Component;

@Component
public class InventorySheetReader {

    private static final long UNZIPPED_BYTES_PER_ROW = 1_000;
    private static final long MIN_UNZIPPED_LIMIT = 10_000_000;
    private static final String UNREADABLE = "The file is not a readable Excel workbook (.xlsx or .xls)";

    private final Clock clock;
    private final int maxRows;

    InventorySheetReader(Clock clock, @Value("${inventory.import.max-rows}") int maxRows) {
        this.clock = clock;
        this.maxRows = maxRows;
    }

    /** Synchronized because an open workbook takes hundreds of megabytes, so several at once could exhaust the heap. */
    public synchronized ParsedSheet read(InputStreamSource file) {
        requireModestSize(file);
        try (InputStream content = file.getInputStream(); Workbook workbook = open(content)) {
            if (workbook.getNumberOfSheets() == 0) {
                throw new InvalidFileException("The workbook has no sheets");
            }
            return parse(workbook.getSheetAt(0), new CellReader(workbook));
        } catch (IOException e) {
            throw new InvalidFileException("The file could not be read", e);
        }
    }

    /** An .xlsx is a zip file, so a small upload can expand to far more than fits in memory. */
    private void requireModestSize(InputStreamSource file) {
        long limit = Math.max(MIN_UNZIPPED_LIMIT, maxRows * UNZIPPED_BYTES_PER_ROW);
        long unzipped = 0;
        try (var zip = new ZipInputStream(file.getInputStream())) {
            while (zip.getNextEntry() != null) {
                var buffer = new byte[8192];
                for (int read = zip.read(buffer); read != -1; read = zip.read(buffer)) {
                    unzipped += read;
                    if (unzipped > limit) {
                        throw new InvalidFileException(
                                "The workbook holds more than %d MB of content. Remove pictures or import fewer rows"
                                        .formatted(limit / 1_000_000));
                    }
                }
            }
        } catch (IOException e) {
            throw new InvalidFileException(UNREADABLE, e);
        }
    }

    private static Workbook open(InputStream file) {
        try {
            return WorkbookFactory.create(file);
        } catch (EncryptedDocumentException e) {
            throw new InvalidFileException("The file is password-protected. Remove the password and try again", e);
        } catch (IOException | RuntimeException e) {
            // POI reports damaged or foreign files through several unrelated runtime exceptions.
            throw new InvalidFileException(UNREADABLE, e);
        }
    }

    private ParsedSheet parse(Sheet sheet, CellReader cells) {
        LocalDate today = LocalDate.now(clock);
        Map<Column, Integer> positions = null;
        int totalRows = 0;
        List<ProductEntry> entries = new ArrayList<>();
        List<RowError> errors = new ArrayList<>();

        for (Row row : sheet) {
            if (positions == null) {
                if (!isBlank(row, cells)) {
                    positions = findColumns(row, cells);
                }
                continue;
            }
            if (positions.values().stream().allMatch(position -> cells.isBlank(row.getCell(position)))) {
                continue;
            }
            if (++totalRows > maxRows) {
                throw new InvalidFileException(
                        "The workbook is too large. Import at most %,d rows at a time".formatted(maxRows));
            }
            var parser = new RowParser(row, positions, cells);
            ProductEntry entry = parser.parse(today);
            if (parser.errors.isEmpty()) {
                entries.add(entry);
            } else {
                errors.addAll(parser.errors);
            }
        }

        if (positions == null) {
            throw new InvalidFileException("The first sheet is empty");
        }
        if (totalRows == 0) {
            throw new InvalidFileException("The first sheet has headers but no data rows");
        }
        return new ParsedSheet(totalRows, entries, errors);
    }

    private static boolean isBlank(Row row, CellReader cells) {
        for (Cell cell : row) {
            if (!cells.isBlank(cell)) {
                return false;
            }
        }
        return true;
    }

    private static Map<Column, Integer> findColumns(Row header, CellReader cells) {
        Map<Column, Integer> positions = new EnumMap<>(Column.class);
        for (Cell cell : header) {
            String text = cells.displayed(cell);
            for (Column column : Column.values()) {
                if (column.matches(text) && positions.put(column, cell.getColumnIndex()) != null) {
                    throw new InvalidFileException("Column '%s' appears more than once".formatted(column.header));
                }
            }
        }
        String missing = Arrays.stream(Column.values())
                .filter(column -> !positions.containsKey(column))
                .map(column -> column.header)
                .collect(Collectors.joining(", "));
        if (!missing.isEmpty()) {
            throw new InvalidFileException("Missing columns in row %d: %s".formatted(header.getRowNum() + 1, missing));
        }
        return positions;
    }

    private static class RowParser {

        private final Row row;
        private final Map<Column, Integer> positions;
        private final CellReader cells;
        private final List<RowError> errors = new ArrayList<>();

        RowParser(Row row, Map<Column, Integer> positions, CellReader cells) {
            this.row = row;
            this.positions = positions;
            this.cells = cells;
        }

        /** Every column is read even after a failure, so the user sees all problems of a row at once. */
        ProductEntry parse(LocalDate today) {
            String sku = read(Column.SKU, cell -> cells.text(cell, 64));
            String name = read(Column.NAME, cell -> cells.text(cell, 255));
            String category = read(Column.CATEGORY, cell -> cells.text(cell, 100));
            LocalDate purchaseDate = read(Column.PURCHASE_DATE, cell -> cells.pastDate(cell, today));
            BigDecimal unitPrice = read(Column.UNIT_PRICE, cells::price);
            Integer quantity = read(Column.QUANTITY, cells::quantity);
            return errors.isEmpty()
                    ? new ProductEntry(row.getRowNum() + 1, sku, name, category, purchaseDate, unitPrice, quantity)
                    : null;
        }

        private <T> T read(Column column, CellParser<T> parser) {
            try {
                return parser.parse(row.getCell(positions.get(column)));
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
