package inventory.reader;

import static inventory.reader.Workbooks.HEADERS;
import static inventory.reader.Workbooks.row;
import static inventory.reader.Workbooks.sheet;
import static inventory.reader.Workbooks.withRows;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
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

import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.poifs.crypt.EncryptionInfo;
import org.apache.poi.poifs.crypt.EncryptionMode;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.InputStreamSource;

class InventorySheetReaderTest {

    private final InventorySheetReader inventorySheetReader =
            new InventorySheetReader(Clock.fixed(Instant.parse("2026-06-15T10:00:00Z"), ZoneOffset.UTC),
                    new ImportProperties(50_000));

    @Test
    void readsAValidRow() {
        var sheet = inventorySheetReader.read(withRows(
                row(" LAP-001", "ThinkPad", "Laptops", "2026-01-31", 1299.5, 4)));

        assertThat(sheet.errors()).isEmpty();
        assertThat(sheet.entries()).containsExactly(new ProductEntry(
                2, "LAP-001", "ThinkPad", "Laptops", LocalDate.of(2026, 1, 31), new BigDecimal("1299.50"), 4));
    }

    @Test
    void readsLegacyXlsFiles() {
        var sheet = inventorySheetReader.read(sheet(new HSSFWorkbook(), HEADERS,
                row("A", "B", "C", "2026-01-31", 1, 1)));

        assertThat(sheet.entries()).hasSize(1);
    }

    @Test
    void acceptsHeadersInAnyOrderAndCase() {
        var sheet = inventorySheetReader.read(sheet(new XSSFWorkbook(),
                row("QUANTITY", "unit  price", "Notes", "Purchase Date", "Category", "Product Name", " product sku "),
                row(7, 2.5, "ignored", "2026-01-31", "Cables", "HDMI", "CAB-1")));

        assertThat(sheet.entries()).singleElement().satisfies(entry -> {
            assertThat(entry.sku()).isEqualTo("CAB-1");
            assertThat(entry.quantity()).isEqualTo(7);
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-04-03", "03/04/2026", "3/4/2026", "03-04-2026", "03-Apr-2026", "03-APR-2026"})
    void acceptsTextDatesDayFirst(String date) {
        assertThat(readSingle("SKU", date, 1, 1).purchaseDate()).isEqualTo(LocalDate.of(2026, 4, 3));
    }

    @Test
    void acceptsRealExcelDates() {
        var date = LocalDate.of(2026, 4, 3);
        assertThat(readSingle("SKU", date, 1, 1).purchaseDate()).isEqualTo(date);
    }

    @ParameterizedTest
    @CsvSource({
            "2026-02-31, is not a valid date",
            "04/13/2026, is not a valid date",
            "yesterday, is not a valid date",
            "03/04/26, is not a valid date",
            "2026-06-16, is in the future",
            "0001-01-01, is before 1900",
            "-2025-01-01, is before 1900"})
    void rejectsBadDates(String date, String message) {
        assertThat(errorFor("SKU", date, 1, 1)).satisfies(error -> {
            assertThat(error.column()).isEqualTo("Purchase Date");
            assertThat(error.message()).contains(message);
        });
    }

    @Test
    void rejectsPlainNumbersAsDates() {
        assertThat(errorFor("SKU", 46000, 1, 1).message()).isEqualTo("46000 is not a date");
    }

    @Test
    void keepsAllDigitsOfNumericSkus() {
        assertThat(readSingle(4006381333931L, "2026-01-31", 1, 1).sku()).isEqualTo("4006381333931");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"$1,200.50|1200.50", "1200.5|1200.50", "$ 12|12.00", "0|0.00", "9.995|10.00"})
    void readsPricesStoredAsText(String text, BigDecimal expected) {
        assertThat(readSingle("SKU", "2026-01-31", text, 1).unitPrice()).isEqualTo(expected);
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
    void rejectsBadPrices(String price, String message) {
        assertThat(errorFor("SKU", "2026-01-31", price, 1)).isEqualTo(new RowError(2, "Unit Price", message));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "[$₹-4009]#,##0.00|₹1,200.00",
            "#,##0.00 [$€-407]|1,200.00 €",
            "\"£\"#,##0.00|£1,200.00",
            "[$CHF-807] #,##0.00|CHF 1,200.00"})
    void rejectsPricesFormattedInAnotherCurrency(String format, String shown) throws Exception {
        var sheet = inventorySheetReader.read(priceWithFormat(format));

        assertThat(sheet.errors())
                .containsExactly(new RowError(2, "Unit Price", "must be in US dollars, found " + shown));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "General", "#,##0.00", "$#,##0.00", "[$$-409]#,##0.00", "[$-409]#,##0.00", "[$USD] #,##0.00",
            "_($* #,##0.00_);_($* (#,##0.00);_($* \"-\"??_);_(@_)"})
    void acceptsPricesFormattedInDollarsOrWithoutCurrency(String format) throws Exception {
        assertThat(inventorySheetReader.read(priceWithFormat(format)).entries()).singleElement()
                .satisfies(entry -> assertThat(entry.unitPrice()).isEqualTo("1200.00"));
    }

    private static InputStreamSource priceWithFormat(String format) throws Exception {
        var source = withRows(row("SKU", "Name", "Category", "2026-01-31", 1200, 1));
        try (var workbook = new XSSFWorkbook(source.getInputStream()); var out = new ByteArrayOutputStream()) {
            var style = workbook.createCellStyle();
            style.setDataFormat(workbook.createDataFormat().getFormat(format));
            workbook.getSheetAt(0).getRow(1).getCell(4).setCellStyle(style);
            workbook.write(out);
            return new ByteArrayResource(out.toByteArray());
        }
    }

    @Test
    void reportsANegativePriceAsItWasTyped() {
        assertThat(errorFor("SKU", "2026-01-31", -1, 1).message()).isEqualTo("must be zero or more, found -1");
    }

    @ParameterizedTest
    @CsvSource({
            "2.5, 'must be a whole number, found 2.5'",
            "-1, 'must be zero or more, found -1'",
            "3000000000, must not exceed 2147483647"})
    void rejectsBadQuantities(double quantity, String message) {
        assertThat(errorFor("SKU", "2026-01-31", 1, quantity)).isEqualTo(new RowError(2, "Quantity", message));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {"$10|'$10' is not a number", "-2|must be zero or more, found -2"})
    void rejectsBadQuantitiesStoredAsText(String quantity, String message) {
        assertThat(errorFor("SKU", "2026-01-31", 1, quantity)).isEqualTo(new RowError(2, "Quantity", message));
    }

    @Test
    void readsQuantitiesStoredAsText() {
        assertThat(readSingle("SKU", "2026-01-31", 1, "1,200").quantity()).isEqualTo(1200);
    }

    @Test
    void evaluatesFormulas() {
        var entry = readSingle("=\"LAP-\"&1", "=TEXT(DATE(2026,1,31),\"yyyy-mm-dd\")", "=ROUND(100/3,2)", "=SUM(1,2)*2");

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
    void reportsFormulasThatFail(String formula, String message) {
        assertThat(errorFor("SKU", "2026-01-31", formula, 1)).isEqualTo(new RowError(2, "Unit Price", message));
    }

    @Test
    void ignoresInvisibleDifferencesInText() {
        var sheet = inventorySheetReader.read(withRows(
                row("A-1\u00a0", "Mouse\nblack", "Input", "\u00a02026-01-31", "12\u00a0", 1),
                row("A-2", "\u00a0", "Input", "2026-01-31", 1, 1)));

        assertThat(sheet.entries()).singleElement().satisfies(entry -> {
            assertThat(entry.sku()).isEqualTo("A-1");
            assertThat(entry.name()).isEqualTo("Mouse black");
            assertThat(entry.unitPrice()).isEqualTo("12.00");
        });
        assertThat(sheet.errors()).containsExactly(new RowError(3, "Product Name", "is empty"));
    }

    @Test
    void rejectsControlCharacters() {
        assertThat(errorFor("=\"A\"&CHAR(1)", "2026-01-31", 1, 1).message())
                .isEqualTo("contains an unprintable character");
        assertThat(errorFor("A_x0000_1", "2026-01-31", 1, 1).message())
                .isEqualTo("contains an unprintable character");
    }

    @Test
    void acceptsNonBreakingSpacesInHeaders() {
        var sheet = inventorySheetReader.read(sheet(new XSSFWorkbook(),
                row("Product\u00a0SKU", "Product Name\u00a0", "Category", "Purchase Date", "Unit Price", "Quantity"),
                row("A", "B", "C", "2026-01-31", 1, 1)));

        assertThat(sheet.entries()).hasSize(1);
    }

    @Test
    void keepsAllDigitsOfNumbersInTextFormattedCells() throws Exception {
        try (var workbook = new XSSFWorkbook(withRows(row(4006381333931L, "B", "C", "2026-01-31", 1, 1)).getInputStream());
                var out = new ByteArrayOutputStream()) {
            var text = workbook.createCellStyle();
            text.setDataFormat(workbook.createDataFormat().getFormat("@"));
            workbook.getSheetAt(0).getRow(1).getCell(0).setCellStyle(text);
            workbook.write(out);

            assertThat(inventorySheetReader.read(new ByteArrayResource(out.toByteArray())).entries().getFirst().sku())
                    .isEqualTo("4006381333931");
        }
    }

    @Test
    void rejectsDateFormulasThatPointAtAnEmptyCell() throws Exception {
        try (var workbook = new XSSFWorkbook(withRows(row("A", "B", "C", LocalDate.of(2026, 1, 31), 1, 1)).getInputStream());
                var out = new ByteArrayOutputStream()) {
            workbook.getSheetAt(0).getRow(1).getCell(3).setCellFormula("Z50");
            workbook.write(out);

            assertThat(inventorySheetReader.read(new ByteArrayResource(out.toByteArray())).errors())
                    .containsExactly(new RowError(2, "Purchase Date", "0 is not a date"));
        }
    }

    @Test
    void rejectsFormulasInWorkbooksWithThe1904DateSystem() throws Exception {
        try (var workbook = new XSSFWorkbook(withRows(
                    row("A", "B", "C", "2026-01-31", 1, "=YEAR(DATE(2025,3,1))"),
                    row("D", "E", "F", "2026-01-31", 1, 1)).getInputStream());
                var out = new ByteArrayOutputStream()) {
            workbook.getCTWorkbook().getWorkbookPr().setDate1904(true);
            workbook.write(out);

            var sheet = inventorySheetReader.read(new ByteArrayResource(out.toByteArray()));
            assertThat(sheet.entries()).hasSize(1);
            assertThat(sheet.errors()).containsExactly(new RowError(2, "Quantity",
                    "F2: formulas cannot be evaluated in a workbook that uses the 1904 date system"));
        }
    }

    @Test
    void rejectsFormulaChainsThatAreTooLong() {
        Object[][] rows = IntStream.rangeClosed(2, 20_001)
                .mapToObj(n -> row("SKU-" + n, "Name", "Category", "2026-01-31", 1, "=F" + (n + 1) + "+0"))
                .toArray(Object[][]::new);

        assertRejected(withRows(rows), "F2: formula depends on too many other cells");
    }

    @Test
    void rejectsMoreRowsThanTheLimit() {
        Object[][] rows = new Object[50_001][];
        Arrays.fill(rows, row("A", "B", "C", "2026-01-31", 1, 1));

        assertRejected(withRows(rows), "The workbook is too large. Import at most 50,000 rows at a time");
    }

    @Test
    void skipsRowsWhoseFormulasAllReturnNothing() {
        Object[] template = new Object[6];
        Arrays.fill(template, "=IF(Z9=\"\",\"\",Z9)");
        var sheet = inventorySheetReader.read(withRows(
                row("A", "B", "C", "2026-01-31", 1, 1), template, row(null, null, null, null, null, "=IF(A4=\"\",\"\",1)")));

        assertThat(sheet.totalRows()).isEqualTo(1);
        assertThat(sheet.errors()).isEmpty();
    }

    @Test
    void rejectsWorkbooksThatAreTooLarge() throws Exception {
        var oversized = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(oversized)) {
            for (int part = 0; part < 6; part++) {
                zip.putNextEntry(new ZipEntry("xl/worksheets/sheet" + part + ".xml"));
                zip.write(new byte[10 * 1024 * 1024]);
            }
        }

        assertRejected(new ByteArrayResource(oversized.toByteArray()),
                "The workbook holds more than 50 MB of content. Remove pictures or import fewer rows");
    }

    @Test
    void appliesASmallerRowLimit() {
        var limited = new InventorySheetReader(Clock.systemUTC(), new ImportProperties(1));
        Object[] first = row("A-1", "Mouse", "Input", "2026-01-31", 1, 1);
        Object[] second = row("A-2", "Mouse", "Input", "2026-01-31", 1, 1);

        assertThat(limited.read(withRows(first)).entries()).hasSize(1);
        assertThatThrownBy(() -> limited.read(withRows(first, second)))
                .hasMessage("The workbook is too large. Import at most 1 rows at a time");
    }

    @Test
    void reportsEveryProblemInARow() {
        var sheet = inventorySheetReader.read(withRows(
                row(null, "Mouse", "  ", "2026-01-31", "abc", 1.5),
                row("OK-1", "Mouse", "Input", "2026-01-31", 10, 1)));

        assertThat(sheet.totalRows()).isEqualTo(2);
        assertThat(sheet.entries()).hasSize(1);
        assertThat(sheet.errors()).extracting(RowError::column)
                .containsExactly("Product SKU", "Category", "Unit Price", "Quantity");
    }

    @Test
    void skipsBlankRowsButKeepsExcelRowNumbers() {
        var sheet = inventorySheetReader.read(withRows(
                row(null, " ", null, null, null, null),
                row("OK-1", "Mouse", "Input", "2026-01-31", 10, 1)));

        assertThat(sheet.totalRows()).isEqualTo(1);
        assertThat(sheet.entries().getFirst().row()).isEqualTo(3);
    }

    @Test
    void namesMissingColumns() {
        assertRejected(sheet(new XSSFWorkbook(), row("Product SKU", "Product Name", "Category", "Quantity")),
                "Missing columns in row 1: Purchase Date, Unit Price");
    }

    @Test
    void rejectsRepeatedColumns() {
        assertRejected(sheet(new XSSFWorkbook(), row("Quantity", "Quantity")), "Column 'Quantity' appears more than once");
    }

    @Test
    void rejectsSheetsWithoutData() {
        assertRejected(sheet(new XSSFWorkbook()), "The first sheet is empty");
        assertRejected(withRows(), "The first sheet has headers but no data rows");
    }

    @Test
    void rejectsFilesThatAreNotWorkbooks() {
        assertRejected(new ByteArrayResource("sku,name\n1,2".getBytes()),
                "The file is not a readable Excel workbook (.xlsx or .xls)");
    }

    @Test
    void rejectsPasswordProtectedFiles() throws Exception {
        var encrypted = new ByteArrayOutputStream();
        try (var container = new POIFSFileSystem()) {
            var encryptor = new EncryptionInfo(EncryptionMode.agile).getEncryptor();
            encryptor.confirmPassword("secret");
            try (var out = encryptor.getDataStream(container)) {
                withRows().getInputStream().transferTo(out);
            }
            container.writeFilesystem(encrypted);
        }

        assertRejected(new ByteArrayResource(encrypted.toByteArray()),
                "The file is password-protected. Remove the password and try again");
    }

    private ProductEntry readSingle(Object sku, Object date, Object price, Object quantity) {
        var sheet = inventorySheetReader.read(withRows(row(sku, "Name", "Category", date, price, quantity)));
        assertThat(sheet.errors()).isEmpty();
        return sheet.entries().getFirst();
    }

    private RowError errorFor(Object sku, Object date, Object price, Object quantity) {
        var sheet = inventorySheetReader.read(withRows(row(sku, "Name", "Category", date, price, quantity)));
        assertThat(sheet.errors()).hasSize(1);
        return sheet.errors().getFirst();
    }

    private void assertRejected(InputStreamSource file, String message) {
        assertThatThrownBy(() -> inventorySheetReader.read(file))
                .isInstanceOf(InvalidFileException.class).hasMessage(message);
    }
}
