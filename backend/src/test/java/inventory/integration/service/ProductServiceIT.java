package inventory.integration.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import inventory.dto.ImportResult;
import inventory.dto.ProductEntry;
import inventory.integration.BasePostgresIT;
import inventory.service.ProductService;

import jakarta.validation.ConstraintViolationException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;

class ProductServiceIT extends BasePostgresIT {

    @Autowired
    private ProductService productService;

    @Test
    @DisplayName("An invalid quantity prevents the entire batch from being written")
    void saveNewProducts__invalidQuantity__rejectsEntireBatch() {
        // GIVEN a valid entry followed by a negative quantity
        var date = LocalDate.of(2026, 6, 1);
        var validEntry = new ProductEntry(1, "SKU-1", "Name", "Category", date, BigDecimal.ONE, 1);
        var invalidEntry = new ProductEntry(2, "SKU-2", "Name", "Category", date, BigDecimal.ONE, -1);

        // WHEN both entries are saved in one transaction
        var failure = catchThrowable(() -> productService.saveNewProducts(List.of(validEntry, invalidEntry)));

        // THEN no part of the batch reaches the database
        assertThat(failure).isInstanceOf(ConstraintViolationException.class);
        assertThat(productRepository.count()).isZero();
    }

    @ParameterizedTest
    @CsvSource({"'   ',Name,Category", "SKU,'   ',Category", "SKU,Name,'   '"})
    @DisplayName("Blank product fields fail validation before persistence")
    void saveNewProducts__blankField__rejectsEntry(String sku, String name, String category) {
        // GIVEN a blank SKU, name or category
        var entry = new ProductEntry(2, sku, name, category, LocalDate.of(2026, 6, 1), BigDecimal.ONE, 1);

        // WHEN the service attempts to save the entry
        var failure = catchThrowable(() -> productService.saveNewProducts(List.of(entry)));

        // THEN validation leaves the table empty
        assertThat(failure).isInstanceOf(ConstraintViolationException.class);
        assertThat(productRepository.count()).isZero();
    }

    @Test
    @DisplayName("Saves new purchases and leaves previously imported entries unchanged")
    void saveNewProducts__existingPurchase__savesOnlyNewEntries() {
        // GIVEN one stored purchase and another date for the same SKU
        var date = LocalDate.of(2026, 6, 1);
        var original = new ProductEntry(2, "A", "Cable", "USB", date, BigDecimal.ONE, 3);
        productService.saveNewProducts(List.of(original));
        var duplicate = new ProductEntry(3, "A", "Changed", "USB", date, BigDecimal.TEN, 5);
        var nextPurchase = new ProductEntry(4, "A", "Cable", "USB", date.plusDays(1), BigDecimal.ONE, 4);

        // WHEN the service receives the duplicate and the new purchase
        var skipped = productService.saveNewProducts(List.of(duplicate, nextPurchase));

        // THEN the duplicate is reported and the original quantity remains
        assertThat(skipped).containsExactly(new ImportResult.KnownRow(3, "A", date));
        assertThat(productRepository.findAll())
                .extracting(product -> product.getQuantity())
                .containsExactlyInAnyOrder(3, 4);
    }

    @Test
    @DisplayName("Repeated keys within one save keep the first purchase")
    void saveNewProducts__duplicateInBatch__skipsLaterEntry() {
        // GIVEN two entries with the same SKU and date in a single batch
        var date = LocalDate.of(2026, 6, 1);
        var first = new ProductEntry(2, "A", "Cable", "USB", date, BigDecimal.ONE, 3);
        var duplicate = new ProductEntry(3, "A", "Cable", "USB", date, BigDecimal.ONE, 5);

        // WHEN the product service receives both entries directly
        var skipped = productService.saveNewProducts(List.of(first, duplicate));

        // THEN the second row is reported and the original quantity is stored
        assertThat(skipped).containsExactly(new ImportResult.KnownRow(3, "A", date));
        assertThat(productRepository.findAll()).extracting(product -> product.getQuantity()).containsExactly(3);
    }
}
