package inventory.controller;

import static inventory.reader.Workbooks.row;
import static inventory.reader.Workbooks.withRows;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;

import inventory.dto.ImportResult;
import inventory.dto.ProductEntry;
import inventory.repository.ProductRepository;
import inventory.service.ImportService;
import inventory.service.ProductService;

import jakarta.persistence.EntityManager;
import jakarta.validation.ConstraintViolationException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.core.io.InputStreamSource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest
@AutoConfigureMockMvc
class InventoryApiTest {

    @TestConfiguration
    static class Config {

        @Bean
        @ServiceConnection
        PostgreSQLContainer postgres() {
            return new PostgreSQLContainer("postgres:18");
        }

        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(Instant.parse("2026-06-15T10:00:00Z"), ZoneOffset.UTC);
        }
    }

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ImportService importService;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private ProductRepository productRepository;
    @Autowired
    private ProductService productService;
    @Autowired
    private TransactionTemplate transactionTemplate;

    @BeforeEach
    void emptyTable() {
        productRepository.deleteAllInBatch();
    }

    @Test
    void importsGoodRowsAndReportsDuplicates() throws Exception {
        upload(withRows(row("A-1", "Old name", "Cables", "2026-06-01", 5, 10)))
                .andExpect(jsonPath("$.imported").value(1));

        upload(withRows(
                row("B-1", "Mouse", "Input", "2026-06-05", 20, 2),
                row("B-1", "Mouse again", "Input", "05/06/2026", 21, 3),
                row("B-1", "Mouse", "Input", "2026-06-06", 20, 2),
                row("A-1", "New name", "Cables", "2026-06-01", 6, 11)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRows").value(4))
                .andExpect(jsonPath("$.imported").value(2))
                .andExpect(jsonPath("$.rejected").value(1))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].row").value(3))
                .andExpect(jsonPath("$.errors[0].message").value("B-1 on 2026-06-05 is already in row 2"))
                .andExpect(jsonPath("$.alreadyImported.length()").value(1))
                .andExpect(jsonPath("$.alreadyImported[0].row").value(5))
                .andExpect(jsonPath("$.alreadyImported[0].sku").value("A-1"))
                .andExpect(jsonPath("$.alreadyImported[0].purchaseDate").value("2026-06-01"));

        assertThat(productRepository.findAll())
                .filteredOn(product -> product.getSku().equals("A-1"))
                .extracting(product -> product.getName())
                .containsExactly("Old name");
    }

    @Test
    void reportsAFileWhereEveryRowIsInvalid() throws Exception {
        upload(withRows(row("A-1", "Cable", "Cables", "2026-06-01", 5, "ten")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.imported").value(0))
                .andExpect(jsonPath("$.rejected").value(1))
                .andExpect(jsonPath("$.errors[0].column").value("Quantity"));
    }

    @Test
    void simultaneousImportsStoreEachProductOnce() throws Exception {
        Object[][] rows = IntStream.range(0, 1200)
                .mapToObj(i -> row("SKU-" + i, "Name", "Category", "2026-06-01", 1, 1)).toArray(Object[][]::new);
        Object[][] reversedRows = IntStream.range(0, 1200).mapToObj(i -> rows[1199 - i]).toArray(Object[][]::new);

        try (var executor = Executors.newFixedThreadPool(2)) {
            Callable<ImportResult> forwardImport = () -> importService.importWorkbook(withRows(rows));
            Callable<ImportResult> reverseImport = () -> importService.importWorkbook(withRows(reversedRows));
            var first = executor.submit(forwardImport);
            var second = executor.submit(reverseImport);
            assertThat(first.get().imported() + second.get().imported()).isEqualTo(1200);
        }
        assertThat(productRepository.count())
                .isEqualTo(1200);
    }

    @Test
    void rollsBackAllProductsWhenAnInsertFails() {
        var entries = IntStream.rangeClosed(1, 2)
                .mapToObj(i -> new ProductEntry(i, "SKU-" + i, "Name", "Category",
                        LocalDate.of(2026, 6, 1), BigDecimal.ONE, i == 2 ? -1 : 1))
                .toList();

        assertThatThrownBy(() -> productService.saveNewProducts(entries))
                .isInstanceOf(ConstraintViolationException.class);
        assertThat(productRepository.count())
                .isZero();
    }

    @ParameterizedTest
    @CsvSource({"'   ',Name,Category", "SKU,'   ',Category", "SKU,Name,'   '"})
    void rejectsBlankFieldsWhenSavingDirectly(String sku, String name, String category) {
        var entry = new ProductEntry(2, sku, name, category, LocalDate.of(2026, 6, 1), BigDecimal.ONE, 1);

        assertThatThrownBy(() -> productService.saveNewProducts(List.of(entry)))
                .isInstanceOf(ConstraintViolationException.class);
        assertThat(productRepository.count()).isZero();
    }

    @Test
    void summarisesStock() throws Exception {
        upload(withRows(
                row("A-1", "Cable", "Cables", "2026-06-14", 2.5, 10),
                row("A-1", "Cable", "Cables", "2026-06-13", 2.5, 4),
                row("B-1", "Mouse", "Input", "2026-06-10", 20, 1)));

        mockMvc.perform(get("/api/products/summary"))
                .andExpect(jsonPath("$.productCount").value(2))
                .andExpect(jsonPath("$.entryCount").value(3))
                .andExpect(jsonPath("$.inventoryValue").value(55.0))
                .andExpect(jsonPath("$.averageStockAgeDays").value(2.7));
    }

    @Test
    void summaryOfNoStockHasNoAverageAge() throws Exception {
        mockMvc.perform(get("/api/products/summary"))
                .andExpect(jsonPath("$.productCount").value(0))
                .andExpect(jsonPath("$.inventoryValue").value(0))
                .andExpect(jsonPath("$.averageStockAgeDays").value(nullValue()));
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
    void sortsByEveryColumn(String column, String ascending) throws Exception {
        upload(withRows(
                row("A", "Zip ties", "Mid", "2026-06-10", 20, 1),
                row("B", "Adapter", "Zed", "2026-06-15", 3, 30),
                row("C", "Mouse", "Alpha", "2026-06-01", 100, 5)));
        String[] order = ascending.split(" ");

        mockMvc.perform(get("/api/products").param("sort", column))
                .andExpect(jsonPath("$.content[*].sku", contains(order[0], order[1], order[2])));
        mockMvc.perform(get("/api/products").param("sort", column + ",desc"))
                .andExpect(jsonPath("$.content[*].sku", contains(order[2], order[1], order[0])));
    }

    @ParameterizedTest
    @ValueSource(strings = {"sku", "purchaseDate", "unitPrice", "stockAgeDays"})
    void ignoresUnsupportedSortOptions(String column) throws Exception {
        mockMvc.perform(get("/api/products").param("sort", column + ",desc,ignorecase")).andExpect(status().isOk());
    }

    @Test
    void pagesWithoutRepeatingRowsThatSortEqually() throws Exception {
        upload(withRows(
                row("A", "Same", "X", "2026-06-10", 1, 5),
                row("B", "Same", "X", "2026-06-15", 1, 5),
                row("C", "Same", "X", "2026-06-01", 1, 5)));

        mockMvc.perform(get("/api/products?sort=name,desc&size=2"))
                .andExpect(jsonPath("$.content[*].sku", contains("A", "B")))
                .andExpect(jsonPath("$.content[*].stockAgeDays", contains(5, 0)))
                .andExpect(jsonPath("$.page.totalElements").value(3));
        mockMvc.perform(get("/api/products?sort=name,desc&size=2&page=1"))
                .andExpect(jsonPath("$.content[*].sku", contains("C")));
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
    void filtersBySearchAndCategory(String search, String category, String skus) throws Exception {
        importThreeProducts();

        mockMvc.perform(get("/api/products?sort=sku").param("search", search).param("category", category))
                .andExpect(jsonPath("$.content[*].sku", contains(skus.split(" "))))
                .andExpect(jsonPath("$.page.totalElements").value(skus.split(" ").length));
    }

    @Test
    void findsNothingForAnUnknownCategory() throws Exception {
        importThreeProducts();

        mockMvc.perform(get("/api/products?category=cable"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(0));
    }

    @Test
    void listsEachCategoryOnce() throws Exception {
        importThreeProducts();

        mockMvc.perform(get("/api/products/categories")).andExpect(jsonPath("$", contains("Adapters", "Cables")));
    }

    private void importThreeProducts() throws Exception {
        upload(withRows(
                row("A-1", "USB cable", "Cables", "2026-06-10", 1, 1),
                row("B-1", "USB hub", "Adapters", "2026-06-10", 1, 1),
                row("C_1", "HDMI cable 100% copper", "Cables", "2026-06-10", 1, 1)));
    }

    @ParameterizedTest
    @CsvSource({"search, 255", "category, 100"})
    void validatesFilterLength(String parameter, int maxLength) throws Exception {
        mockMvc.perform(get("/api/products").param(parameter, "a".repeat(maxLength)))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/products").param(parameter, "a".repeat(maxLength + 1)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsAFilterThatCannotBeStored() throws Exception {
        mockMvc.perform(get("/api/products").param("search", "\0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("The filter contains an unprintable character"));
    }

    @ParameterizedTest
    @CsvSource({
            "sort=password, Cannot sort by 'password'",
            "page=2147483647, Page 2147483647 is out of range"})
    void rejectsInvalidPageRequests(String query, String detail) throws Exception {
        mockMvc.perform(get("/api/products?" + query))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(detail));
    }

    @Test
    void waitsForAnUnfinishedImportOfTheSameProduct() throws Exception {
        try (var executor = Executors.newSingleThreadExecutor()) {
            var pendingImport = transactionTemplate.execute(status -> {
                importService.importWorkbook(withRows(row("A-1", "First", "Cables", "2026-06-01", 1, 1)));
                var second = executor.submit(
                        () -> importService.importWorkbook(withRows(
                                row("A-1", "Second", "Cables", "2026-06-01", 2, 2))));
                var blockingPid = entityManager
                        .createNativeQuery("SELECT pg_backend_pid()", Integer.class).getSingleResult();
                await().untilAsserted(() -> assertThat(entityManager.createNativeQuery("""
                        SELECT count(*) FROM pg_stat_activity WHERE :blockingPid = ANY(pg_blocking_pids(pid))
                        """, Long.class).setParameter("blockingPid", blockingPid).getSingleResult()).isEqualTo(1L));
                return second;
            });

            assertThat(pendingImport.get().alreadyImported()).hasSize(1);
        }
        assertThat(productRepository.findAll())
                .filteredOn(product -> product.getSku().equals("A-1"))
                .extracting(product -> product.getName())
                .containsExactly("First");
    }

    @Test
    void rejectsRequestsWithoutAFile() throws Exception {
        mockMvc.perform(post("/api/imports").contentType("application/json").content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Send the workbook as multipart/form-data in the field 'file'"));
    }

    @Test
    void explainsWhyAFileIsRejected() throws Exception {
        mockMvc.perform(multipart("/api/imports")
                .file(new MockMultipartFile("file", "stock.xlsx", null, "plain".getBytes())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("The file is not a readable Excel workbook (.xlsx or .xls)"));
        mockMvc.perform(multipart("/api/imports")
                .file(new MockMultipartFile("file", new byte[0])))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("The file is empty"));
    }

    private ResultActions upload(InputStreamSource workbook) throws Exception {
        return mockMvc.perform(multipart("/api/imports")
                .file(new MockMultipartFile("file", workbook.getInputStream())));
    }
}
