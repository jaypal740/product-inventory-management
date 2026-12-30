package inventory.importing;

import static inventory.importing.Workbooks.HEADERS;
import static inventory.importing.Workbooks.row;
import static inventory.importing.Workbooks.sheet;
import static inventory.importing.Workbooks.withRows;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.poifs.crypt.EncryptionInfo;
import org.apache.poi.poifs.crypt.EncryptionMode;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class InventorySheetReaderTest {

    private final InventorySheetReader reader =
            new InventorySheetReader(Clock.fixed(Instant.parse("2026-06-15T10:00:00Z"), ZoneOffset.UTC));

    @Test
    void readsAValidRow() {
        var sheet = reader.read(withRows(row(" LAP-001 ", "ThinkPad", "Laptops", "2026-01-31", 1299.5, 4)));

        assertThat(sheet.errors()).isEmpty();
        assertThat(sheet.entries()).containsExactly(new ProductEntry(
                2, "LAP-001", "ThinkPad", "Laptops", LocalDate.of(2026, 1, 31), new BigDecimal("1299.50"), 4));
    }

    @Test
    void readsLegacyXlsFiles() {
        var sheet = reader.read(sheet(new HSSFWorkbook(), HEADERS, row("A", "B", "C", "2026-01-31", 1, 1)));

        assertThat(sheet.entries()).hasSize(1);
    }

    @Test
    void acceptsHeadersInAnyOrderAndCase() {
        var sheet = reader.read(sheet(new XSSFWorkbook(),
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
            "2026-06-16, is in the future"})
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
    @CsvSource(delimiter = '|', value = {"$1,200.50|1200.50", "1200.5|1200.50", "€ 12|12.00", "0|0.00", "9.995|10.00"})
    void readsPricesStoredAsText(String text, BigDecimal expected) {
        assertThat(readSingle("SKU", "2026-01-31", text, 1).unitPrice()).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "-5|must be zero or more, found -5.00",
            "-$5|must be zero or more, found -5.00",
            "12,50|'12,50' is not a number",
            "free|'free' is not a number",
            "10000000000|must not exceed 9999999999.99"})
    void rejectsBadPrices(String price, String message) {
        assertThat(errorFor("SKU", "2026-01-31", price, 1)).isEqualTo(new RowError(2, "Unit Price", message));
    }

    @ParameterizedTest
    @CsvSource({
            "2.5, 'must be a whole number, found 2.5'",
            "-1, 'must be zero or more, found -1'",
            "3000000000, must not exceed 2147483647"})
    void rejectsBadQuantities(double quantity, String message) {
        assertThat(errorFor("SKU", "2026-01-31", 1, quantity)).isEqualTo(new RowError(2, "Quantity", message));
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
            "=CUBEVALUE(\"a\")|E2: formula uses a function that is not supported (CUBEVALUE(\"a\"))"})
    void reportsFormulasThatFail(String formula, String message) {
        assertThat(errorFor("SKU", "2026-01-31", formula, 1)).isEqualTo(new RowError(2, "Unit Price", message));
    }

    @Test
    void reportsEveryProblemInARow() {
        var sheet = reader.read(withRows(
                row(null, "Mouse", "  ", "2026-01-31", "abc", 1.5),
                row("OK-1", "Mouse", "Input", "2026-01-31", 10, 1)));

        assertThat(sheet.totalRows()).isEqualTo(2);
        assertThat(sheet.entries()).hasSize(1);
        assertThat(sheet.errors()).extracting(RowError::column)
                .containsExactly("Product SKU", "Category", "Unit Price", "Quantity");
    }

    @Test
    void skipsBlankRowsButKeepsExcelRowNumbers() {
        var sheet = reader.read(withRows(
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
        assertRejected(new ByteArrayInputStream("sku,name\n1,2".getBytes()),
                "The file is not a readable Excel workbook (.xlsx or .xls)");
    }

    @Test
    void rejectsPasswordProtectedFiles() throws Exception {
        var encrypted = new ByteArrayOutputStream();
        try (var container = new POIFSFileSystem()) {
            var encryptor = new EncryptionInfo(EncryptionMode.agile).getEncryptor();
            encryptor.confirmPassword("secret");
            try (var out = encryptor.getDataStream(container)) {
                withRows().transferTo(out);
            }
            container.writeFilesystem(encrypted);
        }

        assertRejected(new ByteArrayInputStream(encrypted.toByteArray()),
                "The file is password-protected. Remove the password and try again");
    }

    private ProductEntry readSingle(Object sku, Object date, Object price, Object quantity) {
        var sheet = reader.read(withRows(row(sku, "Name", "Category", date, price, quantity)));
        assertThat(sheet.errors()).isEmpty();
        return sheet.entries().getFirst();
    }

    private RowError errorFor(Object sku, Object date, Object price, Object quantity) {
        var sheet = reader.read(withRows(row(sku, "Name", "Category", date, price, quantity)));
        assertThat(sheet.errors()).hasSize(1);
        return sheet.errors().getFirst();
    }

    private void assertRejected(InputStream file, String message) {
        assertThatThrownBy(() -> reader.read(file)).isInstanceOf(InvalidFileException.class).hasMessage(message);
    }
}
