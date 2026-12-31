package inventory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.LocalDate;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.InputStreamSource;

/**
 * Builds test workbooks. Values starting with {@code =} are written as formulas.
 */
public final class Workbooks {

    private Workbooks() {
    }

    public static Object[] headers() {
        return row("Product SKU", "Product Name", "Category", "Purchase Date", "Unit Price", "Quantity");
    }

    public static Object[] row(Object... values) {
        return values;
    }

    public static InputStreamSource withRows(Object[]... rows) {
        Object[][] rowsWithHeaders = new Object[rows.length + 1][];
        rowsWithHeaders[0] = headers();
        System.arraycopy(rows, 0, rowsWithHeaders, 1, rows.length);
        return sheet(new XSSFWorkbook(), rowsWithHeaders);
    }

    public static InputStreamSource sheet(Workbook workbook, Object[]... rows) {
        try (workbook; var output = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet();
            CellStyle dateStyle = workbook.createCellStyle();
            dateStyle.setDataFormat(workbook.createDataFormat().getFormat("dd/mm/yyyy"));

            for (int rowIndex = 0; rowIndex < rows.length; rowIndex++) {
                writeRow(sheet.createRow(rowIndex), rows[rowIndex], dateStyle);
            }

            workbook.write(output);
            return new ByteArrayResource(output.toByteArray());
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private static void writeRow(Row row, Object[] values, CellStyle dateStyle) {
        for (int columnIndex = 0; columnIndex < values.length; columnIndex++) {
            writeCell(row.createCell(columnIndex), values[columnIndex], dateStyle);
        }
    }

    private static void writeCell(Cell cell, Object value, CellStyle dateStyle) {
        switch (value) {
            case null -> cell.setBlank();
            case String text when text.startsWith("=") -> cell.setCellFormula(text.substring(1));
            case String text -> cell.setCellValue(text);
            case Number number -> cell.setCellValue(number.doubleValue());
            case LocalDate date -> {
                cell.setCellValue(date);
                cell.setCellStyle(dateStyle);
            }
            default -> throw new IllegalArgumentException("Unsupported cell value: " + value);
        }
    }
}
