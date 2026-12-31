package inventory.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * Every row of the file is counted once, as imported, already imported or rejected.
 *
 * @param rejected number of rejected rows, which can be lower than the number of errors
 */
public record ImportResult(int totalRows, int imported, int rejected, List<KnownRow> alreadyImported, List<RowError> errors) {

    /** A row whose SKU and purchase date were stored by an earlier import. The stored values stay as they are. */
    public record KnownRow(int row, String sku, LocalDate purchaseDate) {
    }
}
