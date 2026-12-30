package inventory.importing;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.Locale;
import java.util.regex.Pattern;

import org.apache.poi.ss.formula.eval.NotImplementedException;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.CellValue;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Date1904Support;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.FormulaError;
import org.apache.poi.ss.usermodel.FormulaEvaluator;
import org.apache.poi.ss.usermodel.Workbook;

/** Reads typed values from cells, evaluating formulas where needed. */
class CellReader {

    private static final BigDecimal MAX_PRICE = new BigDecimal("9999999999.99");
    private static final BigDecimal MAX_QUANTITY = BigDecimal.valueOf(Integer.MAX_VALUE);
    private static final Pattern AMOUNT = Pattern.compile("-?\\p{Sc}?\\s*(-?(?:\\d{1,3}(?:,\\d{3})+|\\d+)(?:\\.\\d+)?)");

    private static final DateTimeFormatter DATE = new DateTimeFormatterBuilder()
            .parseCaseInsensitive()
            .appendPattern("[uuuu-MM-dd][d/M/uuuu][d-M-uuuu][d-MMM-uuuu]")
            .toFormatter(Locale.ENGLISH)
            .withResolverStyle(ResolverStyle.STRICT);

    private final FormulaEvaluator evaluator;
    private final DataFormatter formatter = new DataFormatter(Locale.US);
    private final boolean date1904;

    CellReader(Workbook workbook) {
        this.evaluator = workbook.getCreationHelper().createFormulaEvaluator();
        this.date1904 = workbook instanceof Date1904Support support && support.isDate1904();
    }

    String text(Cell cell, int maxLength) throws InvalidCellException {
        String text = asText(cell, required(cell)).strip();
        if (text.length() > maxLength) {
            throw new InvalidCellException("is longer than %d characters".formatted(maxLength));
        }
        return text;
    }

    LocalDate pastDate(Cell cell, LocalDate today) throws InvalidCellException {
        LocalDate date = date(cell);
        if (date.isAfter(today)) {
            throw new InvalidCellException("%s is in the future".formatted(date));
        }
        return date;
    }

    BigDecimal price(Cell cell) throws InvalidCellException {
        BigDecimal price = number(cell).setScale(2, RoundingMode.HALF_UP);
        requireBetweenZeroAnd(MAX_PRICE, price);
        return price;
    }

    int quantity(Cell cell) throws InvalidCellException {
        // Formula results carry floating point noise such as 2.9999999999999996.
        BigDecimal quantity = number(cell).setScale(9, RoundingMode.HALF_UP).stripTrailingZeros();
        if (quantity.scale() > 0) {
            throw new InvalidCellException("must be a whole number, found %s".formatted(quantity.toPlainString()));
        }
        requireBetweenZeroAnd(MAX_QUANTITY, quantity);
        return quantity.intValueExact();
    }

    boolean isBlank(Cell cell) {
        return cell == null
                || cell.getCellType() == CellType.BLANK
                || cell.getCellType() == CellType.STRING && cell.getStringCellValue().isBlank();
    }

    /** The cell as Excel displays it, without evaluating formulas. */
    String displayed(Cell cell) {
        return formatter.formatCellValue(cell);
    }

    private static void requireBetweenZeroAnd(BigDecimal max, BigDecimal value) throws InvalidCellException {
        if (value.signum() < 0) {
            throw new InvalidCellException("must be zero or more, found %s".formatted(value.toPlainString()));
        }
        if (value.compareTo(max) > 0) {
            throw new InvalidCellException("must not exceed %s".formatted(max.toPlainString()));
        }
    }

    private LocalDate date(Cell cell) throws InvalidCellException {
        CellValue value = required(cell);
        if (value.getCellType() == CellType.NUMERIC) {
            var style = cell.getCellStyle();
            if (!DateUtil.isADateFormat(style.getDataFormat(), style.getDataFormatString())
                    || !DateUtil.isValidExcelDate(value.getNumberValue())) {
                throw new InvalidCellException("%s is not a date".formatted(asText(cell, value)));
            }
            return DateUtil.getLocalDateTime(value.getNumberValue(), date1904).toLocalDate();
        }

        String text = asText(cell, value).strip();
        try {
            return LocalDate.parse(text, DATE);
        } catch (DateTimeParseException e) {
            throw new InvalidCellException(
                    "'%s' is not a valid date. Use yyyy-MM-dd, dd/MM/yyyy, dd-MM-yyyy or dd-MMM-yyyy".formatted(text), e);
        }
    }

    private BigDecimal number(Cell cell) throws InvalidCellException {
        CellValue value = required(cell);
        if (value.getCellType() == CellType.NUMERIC) {
            return BigDecimal.valueOf(value.getNumberValue());
        }
        String text = asText(cell, value).strip();
        var amount = AMOUNT.matcher(text);
        if (!amount.matches()) {
            throw new InvalidCellException("'%s' is not a number".formatted(text));
        }
        BigDecimal number = new BigDecimal(amount.group(1).replace(",", ""));
        return text.startsWith("-") ? number.abs().negate() : number;
    }

    private String asText(Cell cell, CellValue value) {
        return switch (value.getCellType()) {
            case STRING -> value.getStringValue();
            case BOOLEAN -> value.getBooleanValue() ? "TRUE" : "FALSE";
            case NUMERIC -> {
                var style = cell.getCellStyle();
                // Excel shows long unformatted numbers as 1.23457E+12, which would merge different barcodes into one SKU.
                yield "General".equals(style.getDataFormatString())
                        ? BigDecimal.valueOf(value.getNumberValue()).stripTrailingZeros().toPlainString()
                        : formatter.formatRawCellContents(
                                value.getNumberValue(), style.getDataFormat(), style.getDataFormatString(), date1904);
            }
            default -> "";
        };
    }

    private CellValue required(Cell cell) throws InvalidCellException {
        if (isBlank(cell)) {
            throw new InvalidCellException("is empty");
        }
        boolean formula = cell.getCellType() == CellType.FORMULA;
        CellValue value = evaluate(cell);
        if (value.getCellType() == CellType.ERROR) {
            FormulaError error = FormulaError.forInt(value.getErrorValue());
            if (error == FormulaError.CIRCULAR_REF) {
                throw new InvalidCellException("%s: formula refers to itself".formatted(cell.getAddress()));
            }
            throw new InvalidCellException("%s: %s %s".formatted(
                    cell.getAddress(), formula ? "formula returns" : "cell contains", error.getString()));
        }
        if (value.getCellType() == CellType.STRING && value.getStringValue().isBlank()) {
            throw new InvalidCellException("%s: formula returns nothing".formatted(cell.getAddress()));
        }
        return value;
    }

    private CellValue evaluate(Cell cell) throws InvalidCellException {
        try {
            return evaluator.evaluate(cell);
        } catch (NotImplementedException e) {
            throw new InvalidCellException("%s: formula uses a function that is not supported (%s)"
                    .formatted(cell.getAddress(), cell.getCellFormula()), e);
        } catch (RuntimeException e) {
            // POI has no common type for the rest: links to other workbooks, unparseable formulas, unknown names.
            throw new InvalidCellException("%s: formula cannot be evaluated (%s)"
                    .formatted(cell.getAddress(), cell.getCellFormula()), e);
        }
    }
}
