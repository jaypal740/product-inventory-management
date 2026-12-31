package inventory.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * Each data row is imported, already present, or rejected.
 *
 * @param rejected number of rejected rows, which can be lower than the number of errors
 */
public record ImportResult(
        int totalRows,
        int imported,
        int rejected,
        List<KnownRow> alreadyImported,
        List<RowError> errors
) {

    /**
     * An existing entry matched by SKU and purchase date.
     */
    public record KnownRow(int row, String sku, LocalDate purchaseDate) {
    }
}
