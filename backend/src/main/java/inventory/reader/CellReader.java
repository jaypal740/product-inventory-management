package inventory.reader;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import inventory.exception.InvalidCellException;
import inventory.exception.InvalidFileException;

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

/**
 * Reads typed values from cells, evaluating formulas where needed.
 */
class CellReader {

    private static final BigDecimal MAX_PRICE = new BigDecimal("9999999999.99");
    private static final BigDecimal MAX_QUANTITY = BigDecimal.valueOf(Integer.MAX_VALUE);
    private static final LocalDate EARLIEST_DATE = LocalDate.of(1900, 1, 1);
    private static final Pattern SPACES = Pattern.compile("[\\s\\p{Z}]+");
    private static final Pattern CONTROL_CHARACTER = Pattern.compile("\\p{Cntrl}");
    private static final Pattern NUMBER = Pattern.compile("(-?(?:\\d{1,3}(?:,\\d{3})+|\\d+)(?:\\.\\d+)?)");
    private static final Pattern AMOUNT = Pattern.compile("-?\\p{Sc}?\\s*" + NUMBER);

    /**
     * Any symbol but $, or a cell format such as [$CHF-807]. In [$-409] and [$$-409] there is no other currency.
     */
    private static final Pattern FOREIGN_CURRENCY = Pattern.compile("[\\p{Sc}&&[^$]]|\\[\\$(?!US|\\$|-)");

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
        String text = asText(cell, required(cell));
        if (CONTROL_CHARACTER.matcher(text).find()) {
            throw new InvalidCellException("contains an unprintable character");
        }
        if (text.length() > maxLength) {
            throw new InvalidCellException("is longer than %d characters".formatted(maxLength));
        }
        return text;
    }

    LocalDate pastDate(Cell cell, LocalDate today) throws InvalidCellException {
        LocalDate date = date(cell);
        if (date.isBefore(EARLIEST_DATE)) {
            throw new InvalidCellException("%s is before 1900".formatted(date));
        }
        if (date.isAfter(today)) {
            throw new InvalidCellException("%s is in the future".formatted(date));
        }
        return date;
    }

    BigDecimal price(Cell cell) throws InvalidCellException {
        BigDecimal price = number(cell, AMOUNT);
        requireDollars(cell);
        requireBetweenZeroAnd(MAX_PRICE, price);
        return price.setScale(2, RoundingMode.HALF_UP);
    }

    private void requireDollars(Cell cell) throws InvalidCellException {
        CellValue value = required(cell);
        String source = value.getCellType() == CellType.STRING
                ? value.getStringValue()
                : cell.getCellStyle().getDataFormatString();
        // A damaged workbook can refer to a format that does not exist.
        if (source != null && FOREIGN_CURRENCY.matcher(source).find()) {
            throw new InvalidCellException("must be in US dollars, found %s".formatted(asText(cell, value)));
        }
    }

    int quantity(Cell cell) throws InvalidCellException {
        // Formula results carry floating point noise such as 2.9999999999999996.
        BigDecimal quantity = number(cell, NUMBER).setScale(9, RoundingMode.HALF_UP).stripTrailingZeros();
        if (quantity.scale() > 0) {
            throw new InvalidCellException("must be a whole number, found %s".formatted(quantity.toPlainString()));
        }
        requireBetweenZeroAnd(MAX_QUANTITY, quantity);
        return quantity.intValueExact();
    }

    /**
     * Also true for formulas that return an empty text, which templates often have below the last row.
     */
    boolean isBlank(Cell cell) {
        if (cell == null || cell.getCellType() == CellType.BLANK) {
            return true;
        }
        try {
            return isBlank(evaluate(cell));
        } catch (InvalidCellException e) {
            // A cell that cannot be read is not blank. Reading its value later reports the reason.
            return false;
        }
    }

    private static boolean isBlank(CellValue value) {
        return value.getCellType() == CellType.STRING && normaliseSpaces(value.getStringValue()).isEmpty();
    }

    /**
     * Text pasted from web pages or typed over several lines has spaces that look alike but do not match.
     */
    static String normaliseSpaces(String text) {
        return SPACES.matcher(text).replaceAll(" ").strip();
    }

    /**
     * The cell as Excel displays it, without evaluating formulas.
     */
    String displayed(Cell cell) {
        return formatter.formatCellValue(cell);
    }

    private static void requireBetweenZeroAnd(BigDecimal max, BigDecimal value) throws InvalidCellException {
        if (value.signum() < 0) {
            throw new InvalidCellException("must be zero or more, found %s"
                    .formatted(value.stripTrailingZeros().toPlainString()));
        }
        if (value.compareTo(max) > 0) {
            throw new InvalidCellException("must not exceed %s".formatted(max.toPlainString()));
        }
    }

    private LocalDate date(Cell cell) throws InvalidCellException {
        CellValue value = required(cell);
        if (value.getCellType() == CellType.NUMERIC) {
            double serial = value.getNumberValue();
            var style = cell.getCellStyle();
            // A formula that points at an empty cell returns 0, which Excel counts as day zero.
            if (serial < 1 || !DateUtil.isADateFormat(style.getDataFormat(), style.getDataFormatString())) {
                throw new InvalidCellException("%s is not a date".formatted(plain(serial)));
            }
            return DateUtil.getLocalDateTime(serial, date1904).toLocalDate();
        }

        String text = asText(cell, value);
        try {
            return LocalDate.parse(text, DATE);
        } catch (DateTimeParseException e) {
            throw new InvalidCellException(
                    "'%s' is not a valid date. Use yyyy-MM-dd, dd/MM/yyyy, dd-MM-yyyy or dd-MMM-yyyy"
                            .formatted(text), e);
        }
    }

    private BigDecimal number(Cell cell, Pattern format) throws InvalidCellException {
        CellValue value = required(cell);
        if (value.getCellType() == CellType.NUMERIC) {
            return BigDecimal.valueOf(value.getNumberValue());
        }
        String text = asText(cell, value);
        var match = format.matcher(text);
        if (!match.matches()) {
            throw new InvalidCellException("'%s' is not a number".formatted(text));
        }
        BigDecimal number = new BigDecimal(match.group(1).replace(",", ""));
        return text.startsWith("-") ? number.abs().negate() : number;
    }

    private String asText(Cell cell, CellValue value) {
        return switch (value.getCellType()) {
            case STRING -> normaliseSpaces(value.getStringValue());
            case BOOLEAN -> value.getBooleanValue() ? "TRUE" : "FALSE";
            case NUMERIC -> {
                var style = cell.getCellStyle();
                // Long numbers without a number format show as 1.23457E+12, which would merge different barcodes.
                yield List.of("General", "@").contains(style.getDataFormatString())
                        ? plain(value.getNumberValue())
                        : formatter.formatRawCellContents(
                                value.getNumberValue(), style.getDataFormat(), style.getDataFormatString(), date1904);
            }
            default -> "";
        };
    }

    private static String plain(double number) {
        return BigDecimal.valueOf(number).stripTrailingZeros().toPlainString();
    }

    private CellValue required(Cell cell) throws InvalidCellException {
        if (cell == null || cell.getCellType() == CellType.BLANK) {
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
        if (isBlank(value)) {
            throw new InvalidCellException(
                    formula ? "%s: formula returns nothing".formatted(cell.getAddress()) : "is empty");
        }
        if (value.getCellType() == CellType.NUMERIC && !Double.isFinite(value.getNumberValue())) {
            throw new InvalidCellException("%s: cell cannot be read".formatted(cell.getAddress()));
        }
        return value;
    }

    private CellValue evaluate(Cell cell) throws InvalidCellException {
        boolean formula = cell.getCellType() == CellType.FORMULA;
        if (formula && date1904) {
            // POI evaluates date functions with the 1900 system only, so results could be four years off.
            throw new InvalidCellException(
                    "%s: formulas cannot be evaluated in a workbook that uses the 1904 date system"
                            .formatted(cell.getAddress()));
        }
        try {
            return evaluator.evaluate(cell);
        } catch (NotImplementedException e) {
            throw new InvalidCellException("%s: formula uses a function that is not supported (%s)"
                    .formatted(cell.getAddress(), cell.getCellFormula()), e);
        } catch (RuntimeException e) {
            // POI has no common type for the rest: links to other workbooks, unknown names, damaged cells.
            throw new InvalidCellException("%s: %s".formatted(cell.getAddress(),
                    formula ? "formula cannot be evaluated" : "cell cannot be read"), e);
        } catch (StackOverflowError e) {
            // POI follows references recursively. Trying every other cell of such a chain would take minutes,
            // so this rejects the file and not only the row.
            throw new InvalidFileException(
                    "%s: formula depends on too many other cells".formatted(cell.getAddress()), e);
        }
    }
}
