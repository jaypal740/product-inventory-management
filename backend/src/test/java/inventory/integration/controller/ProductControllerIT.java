package inventory.integration.controller;

import static inventory.Workbooks.row;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;

import inventory.dto.ProductRow;
import inventory.dto.ProductSummary;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;

class ProductControllerIT extends BaseControllerIT {

    @Test
    @DisplayName("Calculates stock value and average age across purchases")
    void getInventorySummary__multiplePurchases__aggregatesStock() throws IOException {
        // GIVEN three purchases across two products
        importRows(
                row("A-1", "Cable", "Cables", "2026-06-14", 2.5, 10),
                row("A-1", "Cable", "Cables", "2026-06-13", 2.5, 4),
                row("B-1", "Mouse", "Input", "2026-06-10", 20, 1));

        // WHEN the client requests a summary
        var response = restTestClient.get()
                .uri(PRODUCTS + "/summary")
                .exchange();

        // THEN totals include all purchases and average age is rounded
        var summary = requireSuccess(response, ProductSummary.class);
        assertThat(summary.productCount()).isEqualTo(2);
        assertThat(summary.entryCount()).isEqualTo(3);
        assertThat(summary.inventoryValue()).isEqualByComparingTo("55.00");
        assertThat(summary.averageStockAgeDays()).isEqualByComparingTo("2.7");
    }

    @Test
    @DisplayName("Empty inventory has no average stock age")
    void getInventorySummary__emptyInventory__returnsNullAverage() {
        // GIVEN an empty product table
        String summaryUrl = PRODUCTS + "/summary";

        // WHEN the summary is requested
        var response = restTestClient.get()
                .uri(summaryUrl)
                .exchange();

        // THEN counts and value are zero with no average age
        var summary = requireSuccess(response, ProductSummary.class);
        assertThat(summary.productCount()).isZero();
        assertThat(summary.entryCount()).isZero();
        assertThat(summary.inventoryValue()).isZero();
        assertThat(summary.averageStockAgeDays()).isNull();
    }

    @ParameterizedTest
    @CsvSource({
            "sku, A B C",
            "name, B C A",
            "category, C A B",
            "purchaseDate, C A B",
            "unitPrice, B A C",
            "quantity, A C B",
            "stockAgeDays, B A C"})
    @DisplayName("Sorts each supported column in both directions")
    void listProducts__sortableColumn__ordersBothDirections(String column, String ascending) throws IOException {
        // GIVEN products with different values in each sortable column
        importRows(
                row("A", "Zip ties", "Mid", "2026-06-10", 20, 1),
                row("B", "Adapter", "Zed", "2026-06-15", 3, 30),
                row("C", "Mouse", "Alpha", "2026-06-01", 100, 5));
        String[] order = ascending.split(" ");

        // WHEN the same column is sorted in both directions
        var ascendingResponse = restTestClient.get()
                .uri(PRODUCTS + "?sort={field}", column)
                .exchange();
        var descendingResponse = restTestClient.get()
                .uri(PRODUCTS + "?sort={field},desc", column)
                .exchange();

        // THEN descending order reverses the expected SKU sequence
        assertThat(requireSuccess(ascendingResponse, ProductPage.class).content())
                .extracting(ProductRow::sku)
                .containsExactly(order);
        assertThat(requireSuccess(descendingResponse, ProductPage.class).content())
                .extracting(ProductRow::sku)
                .containsExactly(order[2], order[1], order[0]);
    }

    @ParameterizedTest
    @ValueSource(strings = {"sku", "purchaseDate", "unitPrice", "stockAgeDays"})
    @DisplayName("Ignores case options for numeric and date fields")
    void listProducts__unsupportedIgnoreCase__ignoresOption(String column) throws IOException {
        // GIVEN a sort option that does not apply to numbers or dates
        importSampleProducts();
        String url = PRODUCTS + "?sort={field},desc,ignorecase";

        // WHEN the client requests descending order
        var response = restTestClient.get()
                .uri(url, column)
                .exchange();

        // THEN all three rows are returned without a sort error
        assertThat(requireSuccess(response, ProductPage.class).content()).hasSize(3);
    }

    @Test
    @DisplayName("Rows with equal sort values stay on distinct pages")
    void listProducts__equalSortValues__keepsPagesStable() throws IOException {
        // GIVEN three products with identical names
        importRows(
                row("A", "Same", "X", "2026-06-10", 1, 5),
                row("B", "Same", "X", "2026-06-15", 1, 5),
                row("C", "Same", "X", "2026-06-01", 1, 5));

        // WHEN the client requests successive pages of two rows
        String url = PRODUCTS + "?sort=name,desc&size=2&page={page}";
        var firstResponse = restTestClient.get()
                .uri(url, 0)
                .exchange();
        var secondResponse = restTestClient.get()
                .uri(url, 1)
                .exchange();

        // THEN each SKU appears once and the page totals agree
        var firstPage = requireSuccess(firstResponse, ProductPage.class);
        var secondPage = requireSuccess(secondResponse, ProductPage.class);
        assertThat(firstPage.content())
                .extracting(ProductRow::sku)
                .containsExactly("A", "B");
        assertThat(firstPage.content())
                .extracting(ProductRow::stockAgeDays)
                .containsExactly(5L, 0L);
        assertThat(firstPage.page().totalElements()).isEqualTo(3);
        assertThat(firstPage.page().totalPages()).isEqualTo(2);
        assertThat(secondPage.page().number()).isOne();
        assertThat(secondPage.content())
                .extracting(ProductRow::sku)
                .containsExactly("C");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "usb|''|A-1 B-1",
            " hub |''|B-1",
            "b-1|''|B-1",
            "%|''|C_1",
            "_|''|C_1",
            "''|Cables|A-1 C_1",
            "usb|Cables|A-1"})
    @DisplayName("Combines literal search terms with category filters")
    void listProducts__combinedFilters__returnsMatchingRows(
            String search,
            String category,
            String skus
    ) throws IOException {
        // GIVEN products with overlapping names and literal wildcard characters
        importSampleProducts();

        // WHEN both filters are sent as URL parameters
        var response = restTestClient.get()
                .uri(PRODUCTS + "?sort=sku&search={search}&category={category}", search, category)
                .exchange();

        // THEN only matching SKUs are counted
        var page = requireSuccess(response, ProductPage.class);
        var expectedSkus = skus.split(" ");
        assertThat(page.content())
                .extracting(ProductRow::sku)
                .containsExactly(expectedSkus);
        assertThat(page.page().totalElements()).isEqualTo(expectedSkus.length);
    }

    @Test
    @DisplayName("An unknown category returns an empty page")
    void listProducts__unknownCategory__returnsEmptyPage() throws IOException {
        // GIVEN products in two known categories
        importSampleProducts();

        // WHEN the filter specifies an unknown category
        var response = restTestClient.get()
                .uri(PRODUCTS + "?category=cable")
                .exchange();

        // THEN the page has no content or matches
        var page = requireSuccess(response, ProductPage.class);
        assertThat(page.content()).isEmpty();
        assertThat(page.page().totalElements()).isZero();
    }

    @Test
    @DisplayName("Lists each category once in alphabetical order")
    void getCategories__repeatedCategories__returnsDistinctNames() throws IOException {
        // GIVEN two products sharing a category
        importSampleProducts();

        // WHEN the client requests all categories
        var response = restTestClient.get()
                .uri(PRODUCTS + "/categories")
                .exchange();

        // THEN each category appears once in alphabetical order
        assertThat(requireSuccess(response, String[].class)).containsExactly("Adapters", "Cables");
    }

    @ParameterizedTest
    @CsvSource({"search, 255", "category, 100"})
    @DisplayName("Accepts the maximum filter length and rejects longer values")
    void listProducts__filterLength__enforcesLimit(String parameter, int maxLength) {
        // GIVEN a value at the maximum filter length
        String url = PRODUCTS + "?" + parameter + "={value}";
        String value = "a".repeat(maxLength);

        // WHEN the client submits it with and without one extra character
        var accepted = restTestClient.get()
                .uri(url, value)
                .exchange();
        var rejected = restTestClient.get()
                .uri(url, value + "a")
                .exchange();

        // THEN only the longer filter is rejected
        assertThat(requireSuccess(accepted, ProductPage.class).content()).isEmpty();
        requireProblem(rejected, HttpStatus.BAD_REQUEST);
    }

    @ParameterizedTest
    @ValueSource(strings = {"search", "category"})
    @DisplayName("Rejects null characters in either inventory filter")
    void listProducts__nullCharacter__returnsBadRequest(String parameter) {
        // GIVEN a filter containing a null character
        String term = "\0";

        // WHEN the encoded filter reaches the server
        var response = restTestClient.get()
                .uri(PRODUCTS + "?" + parameter + "={term}", term)
                .exchange();

        // THEN the error explains why the filter cannot be stored
        assertThat(requireProblem(response, HttpStatus.BAD_REQUEST).getDetail())
                .isEqualTo("The filter contains an unprintable character");
    }

    @ParameterizedTest
    @CsvSource({
            "sort=password, Cannot sort by 'password'",
            "page=2147483647, Page 2147483647 is out of range"})
    @DisplayName("Explains invalid sort fields and page offsets")
    void listProducts__invalidPageOrSort__returnsBadRequest(String query, String detail) {
        // GIVEN an unsupported sort field or excessive page offset
        String url = PRODUCTS + "?" + query;

        // WHEN the client submits the invalid query
        var response = restTestClient.get()
                .uri(url)
                .exchange();

        // THEN the response identifies the invalid parameter
        assertThat(requireProblem(response, HttpStatus.BAD_REQUEST).getDetail()).isEqualTo(detail);
    }

    private void importSampleProducts() throws IOException {
        importRows(
                row("A-1", "USB cable", "Cables", "2026-06-10", 1, 1),
                row("B-1", "USB hub", "Adapters", "2026-06-10", 1, 1),
                row("C_1", "HDMI cable 100% copper", "Cables", "2026-06-10", 1, 1));
    }
}
