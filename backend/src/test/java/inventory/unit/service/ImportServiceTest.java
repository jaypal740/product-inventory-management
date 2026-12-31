package inventory.unit.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import inventory.dto.ParsedSheet;
import inventory.dto.ProductEntry;
import inventory.reader.InventorySheetReader;
import inventory.service.ImportService;
import inventory.service.ProductService;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.ByteArrayResource;

@ExtendWith(MockitoExtension.class)
class ImportServiceTest {

    @Mock
    private InventorySheetReader inventorySheetReader;

    @Mock
    private ProductService productService;

    @InjectMocks
    private ImportService importService;

    @Test
    @DisplayName("Only the first row for a SKU and purchase date reaches the product service")
    void importWorkbook__duplicatePurchase__keepsFirstRow() {
        // GIVEN two rows with the same SKU and purchase date
        var workbook = new ByteArrayResource(new byte[0]);
        var date = LocalDate.of(2026, 6, 1);
        var first = new ProductEntry(2, "A", "Cable", "USB", date, BigDecimal.ONE, 2);
        var duplicate = new ProductEntry(5, "A", "Other", "USB", date, BigDecimal.TEN, 7);
        given(inventorySheetReader.read(workbook))
                .willReturn(new ParsedSheet(2, List.of(first, duplicate), List.of()));

        // WHEN the import service processes the sheet
        var result = importService.importWorkbook(workbook);

        // THEN only the first row is saved and the duplicate is reported
        verify(productService).saveNewProducts(List.of(first));
        assertThat(result.imported()).isOne();
        assertThat(result.rejected()).isOne();
        assertThat(result.errors()).singleElement().satisfies(error -> {
            assertThat(error.row()).isEqualTo(5);
            assertThat(error.message()).contains("row 2");
        });
    }
}
