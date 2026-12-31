package inventory.dto;

/** @param row row number as Excel shows it, starting at 1 */
public record RowError(int row, String column, String message) {
}
