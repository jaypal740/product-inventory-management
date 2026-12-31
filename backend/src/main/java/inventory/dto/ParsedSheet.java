package inventory.dto;

import java.util.List;

public record ParsedSheet(int totalRows, List<ProductEntry> entries, List<RowError> errors) {
}
