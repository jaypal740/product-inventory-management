package inventory.dto;

/**
 * A validation error with the one-based row number shown in Excel.
 */
public record RowError(int row, String column, String message) {
}
