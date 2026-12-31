package inventory.unit.reader;

import static inventory.Workbooks.headers;
import static inventory.Workbooks.row;
import static inventory.Workbooks.sheet;
import static inventory.Workbooks.withRows;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.stream.IntStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import inventory.config.ImportProperties;
import inventory.dto.ProductEntry;
import inventory.dto.RowError;
import inventory.exception.InvalidFileException;
import inventory.reader.InventorySheetReader;

import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.poifs.crypt.EncryptionInfo;
import org.apache.poi.poifs.crypt.EncryptionMode;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;
import org.apache.poi.ss.usermodel.FormulaError;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.InputStreamSource;

class InventorySheetReaderTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-06-15T10:00:00Z"), ZoneOffset.UTC);

    private final InventorySheetReader inventorySheetReader =
            new InventorySheetReader(FIXED_CLOCK, new ImportProperties(50_000));

    @Test
    @DisplayName("Maps a valid row to a product entry")
    void read__validRow__mapsProductFields() {
        // GIVEN a row with padded text
        var workbook = withRows(
                row(" LAP-001", "ThinkPad", "Laptops", "2026-01-31", 1299.5, 4));

        // WHEN the first sheet is parsed
        var sheet = inventorySheetReader.read(workbook);

        // THEN text is trimmed and values retain their types
        assertThat(sheet.errors()).isEmpty();
        assertThat(sheet.entries()).containsExactly(new ProductEntry(
                2, "LAP-001", "ThinkPad", "Laptops", LocalDate.of(2026, 1, 31), new BigDecimal("1299.50"), 4));
    }

    @Test
    @DisplayName("Reads legacy XLS files")
    void read__legacyXls__readsFirstSheet() {
        // GIVEN a binary XLS workbook
        var workbook = sheet(new HSSFWorkbook(), headers(),
                row("A", "B", "C", "2026-01-31", 1, 1));

        // WHEN the legacy sheet is read
        var sheet = inventorySheetReader.read(workbook);

        // THEN one purchase is returned
        assertThat(sheet.entries()).hasSize(1);
    }

    @Test
    @DisplayName("Accepts headers in any order and case")
    void read__reorderedHeaders__matchesColumnsByName() {
        // GIVEN reordered headers with mixed case
        var workbook = sheet(new XSSFWorkbook(),
                row("QUANTITY", "unit  price", "Notes", "Purchase Date", "Category", "Product Name", " product sku "),
                row(7, 2.5, "ignored", "2026-01-31", "Cables", "HDMI", "CAB-1"));

        // WHEN the columns are matched by name
        var sheet = inventorySheetReader.read(workbook);

        // THEN the SKU and quantity use the right columns
        assertThat(sheet.entries()).singleElement().satisfies(entry -> {
            assertThat(entry.sku()).isEqualTo("CAB-1");
            assertThat(entry.quantity()).isEqualTo(7);
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-04-03", "03/04/2026", "3/4/2026", "03-04-2026", "03-Apr-2026", "03-APR-2026"})
    @DisplayName("Parses ISO and day-first dates")
    void read__textDate__acceptsSupportedFormats(String date) {
        // GIVEN a supported text date
        var workbook = workbookWithRow("SKU", date, 1, 1);

        // WHEN the purchase date is parsed
        var entry = readSingle(workbook);

        // THEN the day and month are preserved
        assertThat(entry.purchaseDate()).isEqualTo(LocalDate.of(2026, 4, 3));
    }

    @Test
    @DisplayName("Accepts real Excel dates")
    void read__excelDate__preservesCalendarDate() {
        // GIVEN a date-formatted numeric cell
        var date = LocalDate.of(2026, 4, 3);
        var workbook = workbookWithRow("SKU", date, 1, 1);

        // WHEN Excel dates are converted
        var entry = readSingle(workbook);

        // THEN the calendar date is unchanged
        assertThat(entry.purchaseDate()).isEqualTo(date);
    }

    @ParameterizedTest
    @CsvSource({
            "2026-02-31, is not a valid date",
            "2026-01-0101/01/2026, is not a valid date",
            "01/01/202601-Jan-2026, is not a valid date",
            "04/13/2026, is not a valid date",
            "yesterday, is not a valid date",
            "03/04/26, is not a valid date",
            "2026-06-16, is in the future",
            "0001-01-01, is before 1900",
            "-2025-01-01, is before 1900"})
    @DisplayName("Rejects bad dates")
    void read__invalidDate__reportsPurchaseDateError(String date, String message) {
        // GIVEN an invalid purchase date
        var workbook = workbookWithRow("SKU", date, 1, 1);

        // WHEN the row is validated
        var rowError = errorFor(workbook);

        // THEN the error names the date column and reason
        assertThat(rowError).satisfies(error -> {
            assertThat(error.column()).isEqualTo("Purchase Date");
            assertThat(error.message()).contains(message);
        });
    }

    @Test
    @DisplayName("Rejects plain numbers as dates")
    void read__plainNumber__rejectsDate() {
        // GIVEN a number without date formatting
        var workbook = workbookWithRow("SKU", 46000, 1, 1);

        // WHEN the date cell is read
        var rowError = errorFor(workbook);

        // THEN the numeric value appears in the error
        assertThat(rowError.message()).isEqualTo("46000 is not a date");
    }

    @Test
    @DisplayName("Keeps all digits of numeric SKUs")
    void read__numericSku__preservesAllDigits() {
        // GIVEN a long numeric barcode
        var workbook = workbookWithRow(4006381333931L, "2026-01-31", 1, 1);

        // WHEN the SKU is converted to text
        var entry = readSingle(workbook);

        // THEN no digits are lost
        assertThat(entry.sku()).isEqualTo("4006381333931");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"$1,200.50|1200.50", "1200.5|1200.50", "$ 12|12.00", "0|0.00", "9.995|10.00"})
    @DisplayName("Reads prices stored as text")
    void read__textPrice__parsesAndRoundsAmount(String text, BigDecimal expected) {
        // GIVEN a price stored as text
        var workbook = workbookWithRow("SKU", "2026-01-31", text, 1);

        // WHEN the amount is parsed
        var entry = readSingle(workbook);

        // THEN the result has the expected cent value
        assertThat(entry.unitPrice()).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "-5|must be zero or more, found -5",
            "-$5|must be zero or more, found -5",
            "-0.001|must be zero or more, found -0.001",
            "€ 12|must be in US dollars, found € 12",
            "₹1,200.50|must be in US dollars, found ₹1,200.50",
            "12,50|'12,50' is not a number",
            "free|'free' is not a number",
            "10000000000|must not exceed 9999999999.99"})
    @DisplayName("Rejects bad prices")
    void read__invalidPrice__reportsPriceError(String price, String message) {
        // GIVEN an invalid amount
        var workbook = workbookWithRow("SKU", "2026-01-31", price, 1);

        // WHEN the price cell is validated
        var rowError = errorFor(workbook);

        // THEN the row error identifies the price
        assertThat(rowError).isEqualTo(new RowError(2, "Unit Price", message));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "[$₹-4009]#,##0.00|₹1,200.00",
            "#,##0.00 [$€-407]|1,200.00 €",
            "\"£\"#,##0.00|£1,200.00",
            "[$CHF-807] #,##0.00|CHF 1,200.00"})
    @DisplayName("Rejects prices formatted in another currency")
    void read__foreignCurrency__rejectsAmount(String format, String shown) throws IOException {
        // GIVEN a non-dollar currency format
        var workbook = priceWithFormat(format);

        // WHEN the workbook is parsed
        var sheet = inventorySheetReader.read(workbook);

        // THEN the error includes the displayed currency
        assertThat(sheet.errors())
                .containsExactly(new RowError(2, "Unit Price", "must be in US dollars, found " + shown));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "General", "#,##0.00", "$#,##0.00", "[$-409]#,##0.00", "[$-409]#,##0.00", "[$USD] #,##0.00",
            "_($* #,##0.00_);_($* (#,##0.00);_($* \"-\"??_);_(@_)"})
    @DisplayName("Accepts prices formatted in dollars or without currency")
    void read__dollarOrPlainFormat__acceptsAmount(String format) throws IOException {
        // GIVEN a supported price format
        var workbook = priceWithFormat(format);

        // WHEN the amount is read
        var sheet = inventorySheetReader.read(workbook);

        // THEN the numeric value is preserved
        assertThat(sheet.entries()).singleElement()
                .satisfies(entry -> assertThat(entry.unitPrice()).isEqualTo("1200.00"));
    }

    private static InputStreamSource priceWithFormat(String format) throws IOException {
        var source = withRows(row("SKU", "Name", "Category", "2026-01-31", 1200, 1));
        try (var workbook = new XSSFWorkbook(source.getInputStream()); var output = new ByteArrayOutputStream()) {
            var style = workbook.createCellStyle();
            style.setDataFormat(workbook.createDataFormat().getFormat(format));
            workbook.getSheetAt(0).getRow(1).getCell(4).setCellStyle(style);
            workbook.write(output);
            return new ByteArrayResource(output.toByteArray());
        }
    }

    @Test
    @DisplayName("Reports a negative price as it was typed")
    void read__negativePrice__showsOriginalValue() {
        // GIVEN a negative unit price
        var workbook = workbookWithRow("SKU", "2026-01-31", -1, 1);

        // WHEN the amount is validated
        var rowError = errorFor(workbook);

        // THEN the message retains the original value
        assertThat(rowError.message()).isEqualTo("must be zero or more, found -1");
    }

    @ParameterizedTest
    @CsvSource({
            "0.0000000001, 'must be a whole number, found 0.0000000001'",
            "2.5, 'must be a whole number, found 2.5'",
            "-1, 'must be zero or more, found -1'",
            "3000000000, must not exceed 2147483647"})
    @DisplayName("Rejects bad quantities")
    void read__invalidQuantity__reportsQuantityError(double quantity, String message) {
        // GIVEN an invalid numeric quantity
        var workbook = workbookWithRow("SKU", "2026-01-31", 1, quantity);

        // WHEN the quantity is validated
        var rowError = errorFor(workbook);

        // THEN the reason is reported for the quantity column
        assertThat(rowError).isEqualTo(new RowError(2, "Quantity", message));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "$10|'$10' is not a number", "-2|must be zero or more, found -2"})
    @DisplayName("Rejects bad quantities stored as text")
    void read__invalidTextQuantity__reportsQuantityError(String quantity, String message) {
        // GIVEN an invalid quantity string
        var workbook = workbookWithRow("SKU", "2026-01-31", 1, quantity);

        // WHEN the cell is parsed
        var rowError = errorFor(workbook);

        // THEN the error includes the invalid value or range
        assertThat(rowError).isEqualTo(new RowError(2, "Quantity", message));
    }

    @Test
    @DisplayName("Reads quantities stored as text")
    void read__textQuantity__parsesThousandsSeparator() {
        // GIVEN a quantity with thousands separators
        var workbook = workbookWithRow("SKU", "2026-01-31", 1, "1,200");

        // WHEN the text is converted
        var entry = readSingle(workbook);

        // THEN the quantity is a whole number
        assertThat(entry.quantity()).isEqualTo(1200);
    }

    @Test
    @DisplayName("Evaluates formulas")
    void read__formulas__evaluatesCellValues() {
        // GIVEN formulas across multiple columns
        var workbook = workbookWithRow(
                "=\"LAP-\"&1", "=TEXT(DATE(2026,1,31),\"yyyy-mm-dd\")", "=ROUND(100/3,2)", "=SUM(1,2)*2");

        // WHEN the row is evaluated
        var entry = readSingle(workbook);

        // THEN all computed values match the expected types
        assertThat(entry.sku()).isEqualTo("LAP-1");
        assertThat(entry.purchaseDate()).isEqualTo(LocalDate.of(2026, 1, 31));
        assertThat(entry.unitPrice()).isEqualTo("33.33");
        assertThat(entry.quantity()).isEqualTo(6);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "=1/0|E2: formula returns #DIV/0!",
            "=VLOOKUP(\"x\",A1:B1,2,FALSE)|E2: formula returns #N/A",
            "=E2+1|E2: formula refers to itself",
            "=\"\"|E2: formula returns nothing",
            "=[1]Sheet1!A1|E2: formula cannot be evaluated",
            "=CUBEVALUE(\"a\")|E2: formula uses a function that is not supported (CUBEVALUE(\"a\"))"})
    @DisplayName("Reports formulas that fail")
    void read__failedFormula__reportsCellError(String formula, String message) {
        // GIVEN a failing price formula
        var workbook = workbookWithRow("SKU", "2026-01-31", formula, 1);

        // WHEN the formula is evaluated
        var rowError = errorFor(workbook);

        // THEN the error identifies the affected price cell
        assertThat(rowError).isEqualTo(new RowError(2, "Unit Price", message));
    }

    @Test
    @DisplayName("Ignores invisible differences in text")
    void read__invisibleWhitespace__normalizesText() {
        // GIVEN unusual whitespace in product fields
        var workbook = withRows(
                row("A-1\u00a0", "Mouse\nblack", "Input", "\u00a02026-01-31", "12\u00a0", 1),
                row("A-2", "\u00a0", "Input", "2026-01-31", 1, 1));

        // WHEN the reader normalizes the text
        var sheet = inventorySheetReader.read(workbook);

        // THEN visible values are preserved and empty names rejected
        assertThat(sheet.entries()).singleElement().satisfies(entry -> {
            assertThat(entry.sku()).isEqualTo("A-1");
            assertThat(entry.name()).isEqualTo("Mouse black");
            assertThat(entry.unitPrice()).isEqualTo("12.00");
        });
        assertThat(sheet.errors()).containsExactly(new RowError(3, "Product Name", "is empty"));
    }

    @Test
    @DisplayName("Rejects control characters")
    void read__controlCharacters__rejectsSku() {
        // GIVEN control characters from formulas and escaped text
        var formula = workbookWithRow("=\"A\"&CHAR(1)", "2026-01-31", 1, 1);
        var escaped = workbookWithRow("A_x0000_1", "2026-01-31", 1, 1);

        // WHEN both SKUs are read
        var formulaError = errorFor(formula);
        var escapedError = errorFor(escaped);

        // THEN both errors explain the invalid character
        assertThat(formulaError.message()).isEqualTo("contains an unprintable character");
        assertThat(escapedError.message()).isEqualTo("contains an unprintable character");
    }

    @Test
    @DisplayName("Accepts non-breaking spaces in headers")
    void read__nonBreakingSpaces__matchesHeaders() {
        // GIVEN headers with non-breaking spaces
        var workbook = sheet(new XSSFWorkbook(),
                row("Product\u00a0SKU", "Product Name\u00a0", "Category", "Purchase Date", "Unit Price", "Quantity"),
                row("A", "B", "C", "2026-01-31", 1, 1));

        // WHEN the header row is matched
        var sheet = inventorySheetReader.read(workbook);

        // THEN the data row is accepted
        assertThat(sheet.entries()).hasSize(1);
    }

    @Test
    @DisplayName("Keeps all digits of numbers in text-formatted cells")
    void read__textFormattedNumber__preservesSkuDigits() throws IOException {
        // GIVEN a numeric SKU formatted as text
        try (var workbook = new XSSFWorkbook(withRows(
                    row(4006381333931L, "B", "C", "2026-01-31", 1, 1)).getInputStream());
                var output = new ByteArrayOutputStream()) {
            var text = workbook.createCellStyle();
            text.setDataFormat(workbook.createDataFormat().getFormat("@"));
            workbook.getSheetAt(0).getRow(1).getCell(0).setCellStyle(text);
            workbook.write(output);

            // WHEN the saved workbook is read
            var sheet = inventorySheetReader.read(new ByteArrayResource(output.toByteArray()));

            // THEN the SKU retains every digit
            assertThat(sheet.entries().getFirst().sku())
                    .isEqualTo("4006381333931");
        }
    }

    @Test
    @DisplayName("Rejects date formulas that point at an empty cell")
    void read__emptyDateReference__rejectsZeroDate() throws IOException {
        // GIVEN a date formula pointing to an empty cell
        try (var workbook = new XSSFWorkbook(withRows(
                    row("A", "B", "C", LocalDate.of(2026, 1, 31), 1, 1)).getInputStream());
                var output = new ByteArrayOutputStream()) {
            workbook.getSheetAt(0).getRow(1).getCell(3).setCellFormula("Z50");
            workbook.write(output);

            // WHEN the reference evaluates to zero
            var sheet = inventorySheetReader.read(new ByteArrayResource(output.toByteArray()));

            // THEN the date is rejected
            assertThat(sheet.errors())
                    .containsExactly(new RowError(2, "Purchase Date", "0 is not a date"));
        }
    }

    @Test
    @DisplayName("Rejects formulas in workbooks with the 1904 date system")
    void read__dateSystem1904__rejectsUnsupportedFormulas() throws IOException {
        // GIVEN a formula in a workbook using the 1904 calendar
        try (var workbook = new XSSFWorkbook(withRows(
                    row("A", "B", "C", "2026-01-31", 1, "=YEAR(DATE(2025,3,1))"),
                    row("D", "E", "F", "2026-01-31", 1, 1),
                    row("=1+2", "Mouse", "USB", "2026-01-31", 1, 1)).getInputStream());
                var output = new ByteArrayOutputStream()) {
            workbook.getCTWorkbook().getWorkbookPr().setDate1904(true);
            workbook.write(output);

            // WHEN the reader evaluates each row
            var sheet = inventorySheetReader.read(new ByteArrayResource(output.toByteArray()));

            // THEN both formula rows fail and the plain row survives
            assertThat(sheet.entries()).hasSize(1);
            String reason = "formulas cannot be evaluated in a workbook that uses the 1904 date system";
            assertThat(sheet.errors()).containsExactly(
                    new RowError(2, "Quantity", "F2: " + reason),
                    new RowError(4, "Product SKU", "A4: " + reason));
        }
    }

    @Test
    @DisplayName("Rejects formula chains that are too long")
    void read__deepFormulaChain__rejectsWorkbook() {
        // GIVEN a long chain of dependent formulas
        Object[][] rows = IntStream.rangeClosed(2, 20_001)
                .mapToObj(n -> row("SKU-" + n, "Name", "Category", "2026-01-31", 1, "=F" + (n + 1) + "+0"))
                .toArray(Object[][]::new);
        var workbook = withRows(rows);

        // WHEN the reader follows the references
        var workbookFailure = catchThrowable(() -> inventorySheetReader.read(workbook));

        // THEN the workbook is rejected with the affected cell
        assertThat(workbookFailure).isInstanceOf(InvalidFileException.class)
                .hasMessage("F2: formula depends on too many other cells");
    }

    @Test
    @DisplayName("Rejects more rows than the limit")
    void read__tooManyRows__enforcesDefaultLimit() {
        // GIVEN one row above the default limit
        Object[][] rows = new Object[50_001][];
        Arrays.fill(rows, row("A", "B", "C", "2026-01-31", 1, 1));
        var workbook = withRows(rows);

        // WHEN the workbook is read
        var workbookFailure = catchThrowable(() -> inventorySheetReader.read(workbook));

        // THEN the error reports the row cap
        assertThat(workbookFailure).isInstanceOf(InvalidFileException.class)
                .hasMessage("The workbook is too large. Import at most 50,000 rows at a time");
    }

    @Test
    @DisplayName("Skips rows whose formulas all return nothing")
    void read__emptyFormulaResults__skipsTemplateRows() {
        // GIVEN template rows whose formulas return empty strings
        Object[] template = new Object[6];
        Arrays.fill(template, "=IF(Z9=\"\",\"\",Z9)");
        var workbook = withRows(
                row("A", "B", "C", "2026-01-31", 1, 1), template,
                row(null, null, null, null, null, "=IF(A4=\"\",\"\",1)"));

        // WHEN the rows are counted
        var sheet = inventorySheetReader.read(workbook);

        // THEN only the populated row remains
        assertThat(sheet.totalRows()).isEqualTo(1);
        assertThat(sheet.errors()).isEmpty();
    }

    @Test
    @DisplayName("Rejects workbooks that are too large")
    void read__oversizedArchive__limitsExpandedContent() throws IOException {
        // GIVEN a compressed file with large worksheet entries
        var oversized = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(oversized)) {
            for (int part = 0; part < 6; part++) {
                zip.putNextEntry(new ZipEntry("xl/worksheets/sheet" + part + ".xml"));
                zip.write(new byte[10 * 1024 * 1024]);
            }
        }
        var workbook = new ByteArrayResource(oversized.toByteArray());

        // WHEN the upload is expanded
        var workbookFailure = catchThrowable(() -> inventorySheetReader.read(workbook));

        // THEN the reader stops at the uncompressed size limit
        assertThat(workbookFailure).isInstanceOf(InvalidFileException.class)
                .hasMessage("The workbook holds more than 50 MB of content. Remove pictures or import fewer rows");
    }

    @Test
    @DisplayName("Applies a smaller row limit")
    void read__customRowLimit__enforcesConfiguredMaximum() {
        // GIVEN a one-row configuration
        var limitedReader = new InventorySheetReader(FIXED_CLOCK, new ImportProperties(1));
        Object[] first = row("A-1", "Mouse", "Input", "2026-01-31", 1, 1);
        Object[] second = row("A-2", "Mouse", "Input", "2026-01-31", 1, 1);

        // WHEN one and two rows are submitted separately
        var accepted = limitedReader.read(withRows(first));
        var failure = catchThrowable(() -> limitedReader.read(withRows(first, second)));

        // THEN only the second workbook exceeds the limit
        assertThat(accepted.entries()).hasSize(1);
        assertThat(failure).isInstanceOf(InvalidFileException.class)
                .hasMessage("The workbook is too large. Import at most 1 rows at a time");
    }

    @Test
    @DisplayName("Reports every problem in a row")
    void read__multipleInvalidCells__reportsEveryError() {
        // GIVEN multiple bad cells in a single row
        var workbook = withRows(
                row(null, "Mouse", "  ", "2026-01-31", "abc", 1.5),
                row("OK-1", "Mouse", "Input", "2026-01-31", 10, 1));

        // WHEN all columns are validated
        var sheet = inventorySheetReader.read(workbook);

        // THEN every failing column is reported
        assertThat(sheet.totalRows()).isEqualTo(2);
        assertThat(sheet.entries()).hasSize(1);
        assertThat(sheet.errors()).extracting(RowError::column)
                .containsExactly("Product SKU", "Category", "Unit Price", "Quantity");
    }

    @Test
    @DisplayName("Skips blank rows but keeps Excel row numbers")
    void read__blankRows__preservesExcelRowNumbers() {
        // GIVEN a blank row before a product
        var workbook = withRows(
                row(null, " ", null, null, null, null),
                row("OK-1", "Mouse", "Input", "2026-01-31", 10, 1));

        // WHEN the sheet is parsed
        var sheet = inventorySheetReader.read(workbook);

        // THEN the product keeps its original Excel row number
        assertThat(sheet.totalRows()).isEqualTo(1);
        assertThat(sheet.entries().getFirst().row()).isEqualTo(3);
    }

    @Test
    @DisplayName("Names missing columns")
    void read__missingColumns__listsRequiredHeaders() {
        // GIVEN a header missing required columns
        var workbook = sheet(new XSSFWorkbook(), row("Product SKU", "Product Name", "Category", "Quantity"));

        // WHEN the headers are checked
        var workbookFailure = catchThrowable(() -> inventorySheetReader.read(workbook));

        // THEN all missing columns are listed
        assertThat(workbookFailure).isInstanceOf(InvalidFileException.class)
                .hasMessage("Missing columns in row 1: Purchase Date, Unit Price");
    }

    @Test
    @DisplayName("Rejects repeated columns")
    void read__duplicateHeader__rejectsWorkbook() {
        // GIVEN a repeated quantity header
        var workbook = sheet(new XSSFWorkbook(), row("Quantity", "Quantity"));

        // WHEN the header is parsed
        var workbookFailure = catchThrowable(() -> inventorySheetReader.read(workbook));

        // THEN the duplicate column is named
        assertThat(workbookFailure).isInstanceOf(InvalidFileException.class)
                .hasMessage("Column 'Quantity' appears more than once");
    }

    @Test
    @DisplayName("Rejects sheets without data")
    void read__emptySheet__explainsMissingData() {
        // GIVEN empty and header-only sheets
        var empty = sheet(new XSSFWorkbook());
        var headersOnly = withRows();

        // WHEN both workbooks are read
        var emptyFailure = catchThrowable(() -> inventorySheetReader.read(empty));
        var headersOnlyFailure = catchThrowable(() -> inventorySheetReader.read(headersOnly));

        // THEN each error explains the missing data
        assertThat(emptyFailure).isInstanceOf(InvalidFileException.class)
                .hasMessage("The first sheet is empty");
        assertThat(headersOnlyFailure).isInstanceOf(InvalidFileException.class)
                .hasMessage("The first sheet has headers but no data rows");
    }

    @Test
    @DisplayName("Rejects files that are not workbooks")
    void read__invalidFile__rejectsNonWorkbook() {
        // GIVEN CSV bytes instead of an Excel workbook
        var workbook = new ByteArrayResource("sku,name\n1,2".getBytes());

        // WHEN the reader opens the file
        var workbookFailure = catchThrowable(() -> inventorySheetReader.read(workbook));

        // THEN the error explains the supported formats
        assertThat(workbookFailure).isInstanceOf(InvalidFileException.class)
                .hasMessage("The file is not a readable Excel workbook (.xlsx or .xls)");
    }

    @Test
    @DisplayName("Rejects password-protected files")
    void read__encryptedWorkbook__requestsPasswordRemoval() throws Exception {
        // GIVEN an encrypted workbook
        var encrypted = new ByteArrayOutputStream();
        try (var container = new POIFSFileSystem()) {
            var encryptor = new EncryptionInfo(EncryptionMode.agile).getEncryptor();
            encryptor.confirmPassword("secret");
            try (var output = encryptor.getDataStream(container)) {
                withRows().getInputStream().transferTo(output);
            }
            container.writeFilesystem(encrypted);
        }
        var workbook = new ByteArrayResource(encrypted.toByteArray());

        // WHEN the reader attempts to open it
        var workbookFailure = catchThrowable(() -> inventorySheetReader.read(workbook));

        // THEN the error requests password removal
        assertThat(workbookFailure).isInstanceOf(InvalidFileException.class)
                .hasMessage("The file is password-protected. Remove the password and try again");
    }

    @Test
    @DisplayName("Leading blank rows and missing cells preserve Excel row numbers")
    void read__sparseSheet__reportsMissingQuantity() {
        // GIVEN a blank row before the headers and a missing trailing quantity
        var file = sheet(new XSSFWorkbook(), row(null, "  "), headers(),
                row("A", "Mouse", "Input", "2026-01-31", 2), row());

        // WHEN the reader skips the blank rows
        var result = inventorySheetReader.read(file);

        // THEN the only data row is rejected at its original position
        assertThat(result.totalRows()).isOne();
        assertThat(result.errors()).containsExactly(new RowError(3, "Quantity", "is empty"));
    }

    @Test
    @DisplayName("The SKU length limit applies before persistence")
    void read__oversizedSku__reportsLengthLimit() {
        // GIVEN a SKU one character longer than the column allows
        var file = workbookWithRow("A".repeat(65), "2026-01-31", 1, 1);

        // WHEN the reader validates the row
        var error = errorFor(file);

        // THEN the message includes the allowed length
        assertThat(error).isEqualTo(new RowError(2, "Product SKU", "is longer than 64 characters"));
    }

    @Test
    @DisplayName("Boolean formulas retain their Excel text in SKU cells")
    void read__booleanFormulas__preservesText() {
        // GIVEN formulas returning both boolean values
        var file = withRows(
                row("=1=1", "Mouse", "Input", "2026-01-31", 1, 1),
                row("=1=2", "Cable", "USB", "2026-01-31", 1, 1));

        // WHEN the formula results are read as text
        var result = inventorySheetReader.read(file);

        // THEN both values are retained
        assertThat(result.entries()).extracting(ProductEntry::sku).containsExactly("TRUE", "FALSE");
    }

    @Test
    @DisplayName("An Excel error value is distinguished from a failing formula")
    void read__excelErrorCell__reportsCellAddress() throws IOException {
        // GIVEN an explicit error in the quantity column
        var source = workbookWithRow("A", "2026-01-31", 2, 1);
        var output = new ByteArrayOutputStream();
        try (var workbook = new XSSFWorkbook(source.getInputStream())) {
            workbook.getSheetAt(0).getRow(1).getCell(5).setCellErrorValue(FormulaError.NA.getCode());
            workbook.write(output);
        }

        // WHEN the workbook is read
        var error = errorFor(new ByteArrayResource(output.toByteArray()));

        // THEN the error identifies the original cell
        assertThat(error).isEqualTo(new RowError(2, "Quantity", "F2: cell contains #N/A"));
    }

    @Test
    @DisplayName("A workbook without a worksheet is rejected")
    void read__noSheets__rejectsWorkbook() throws IOException {
        // GIVEN an XLSX container with no worksheets
        var output = new ByteArrayOutputStream();
        try (var workbook = new XSSFWorkbook()) {
            workbook.write(output);
        }

        // WHEN the reader attempts to locate the first sheet
        var failure = catchThrowable(() -> inventorySheetReader.read(new ByteArrayResource(output.toByteArray())));

        // THEN the caller receives an actionable file error
        assertThat(failure).isInstanceOf(InvalidFileException.class).hasMessage("The workbook has no sheets");
    }

    @Test
    @DisplayName("An upload stream failure is reported as an unreadable workbook")
    void read__unavailableStream__preservesCause() {
        // GIVEN an upload that cannot be opened
        var cause = new IOException("Stream unavailable");
        InputStreamSource file = () -> {
            throw cause;
        };

        // WHEN the reader checks the archive size
        var failure = catchThrowable(() -> inventorySheetReader.read(file));

        // THEN the file error retains the original cause for logging
        assertThat(failure).isInstanceOf(InvalidFileException.class).hasCause(cause);
    }

    @Test
    @DisplayName("A file that disappears after the size check is rejected")
    void read__secondOpenFails__reportsReadFailure() throws IOException {
        // GIVEN an upload that can only be opened once
        var file = mock(InputStreamSource.class);
        when(file.getInputStream()).thenReturn(InputStream.nullInputStream()).thenThrow(new IOException("Closed"));

        // WHEN the reader reopens the stream to parse the workbook
        var failure = catchThrowable(() -> inventorySheetReader.read(file));

        // THEN the response describes the read failure without implementation details
        assertThat(failure).isInstanceOf(InvalidFileException.class).hasMessage("The file could not be read");
    }

    private InputStreamSource workbookWithRow(Object sku, Object date, Object price, Object quantity) {
        return withRows(row(sku, "Name", "Category", date, price, quantity));
    }

    private ProductEntry readSingle(InputStreamSource workbook) {
        var sheet = inventorySheetReader.read(workbook);
        assertThat(sheet.errors()).isEmpty();
        return sheet.entries().getFirst();
    }

    private RowError errorFor(InputStreamSource workbook) {
        var sheet = inventorySheetReader.read(workbook);
        assertThat(sheet.errors()).hasSize(1);
        return sheet.errors().getFirst();
    }
}
