package inventory.importing;

import java.util.List;

record ParsedSheet(int totalRows, List<ProductEntry> entries, List<RowError> errors) {
}
