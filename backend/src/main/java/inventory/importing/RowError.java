package inventory.importing;

/** @param row row number as Excel shows it, starting at 1 */
record RowError(int row, String column, String message) {
}
