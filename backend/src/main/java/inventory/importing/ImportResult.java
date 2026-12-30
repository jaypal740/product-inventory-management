package inventory.importing;

import java.util.List;

record ImportResult(int totalRows, int imported, int rejected, List<RowError> errors) {
}
