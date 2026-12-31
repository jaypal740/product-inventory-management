package inventory.reader;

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

/** Builds small workbooks. Strings starting with "=" become formulas. */
public final class Workbooks {

    public static final Object[] HEADERS =
            {"Product SKU", "Product Name", "Category", "Purchase Date", "Unit Price", "Quantity"};

    private Workbooks() {
    }

    public static Object[] row(Object... values) {
        return values;
    }

    public static InputStreamSource withRows(Object[]... rows) {
        Object[][] all = new Object[rows.length + 1][];
        all[0] = HEADERS;
        System.arraycopy(rows, 0, all, 1, rows.length);
        return sheet(new XSSFWorkbook(), all);
    }

    public static InputStreamSource sheet(Workbook workbook, Object[]... rows) {
        try (workbook; var out = new ByteArrayOutputStream()) {
            CellStyle dateStyle = workbook.createCellStyle();
            dateStyle.setDataFormat(workbook.createDataFormat().getFormat("dd/mm/yyyy"));
            Sheet sheet = workbook.createSheet();
            for (int r = 0; r < rows.length; r++) {
                Row row = sheet.createRow(r);
                for (int c = 0; c < rows[r].length; c++) {
                    fill(row.createCell(c), rows[r][c], dateStyle);
                }
            }
            workbook.write(out);
            return new ByteArrayResource(out.toByteArray());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void fill(Cell cell, Object value, CellStyle dateStyle) {
        switch (value) {
            case null -> { }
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
