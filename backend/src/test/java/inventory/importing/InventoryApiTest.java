package inventory.importing;

import static inventory.importing.Workbooks.row;
import static inventory.importing.Workbooks.withRows;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.InputStream;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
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
    private MockMvc mvc;
    @Autowired
    private ImportService imports;
    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void emptyTable() {
        jdbc.update("TRUNCATE product");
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
                .andExpect(jsonPath("$.rejected").value(2))
                .andExpect(jsonPath("$.errors[*].row", contains(3, 5)))
                .andExpect(jsonPath("$.errors[*].message", contains(
                        "B-1 on 2026-06-05 is already in row 2", "A-1 on 2026-06-01 was imported before")));

        assertThat(jdbc.queryForObject("SELECT name FROM product WHERE sku = 'A-1'", String.class)).isEqualTo("Old name");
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
        Object[][] reversed = IntStream.range(0, 1200).mapToObj(i -> rows[1199 - i]).toArray(Object[][]::new);

        try (var executor = Executors.newFixedThreadPool(2)) {
            Callable<ImportResult> one = () -> imports.importFile(withRows(rows));
            Callable<ImportResult> other = () -> imports.importFile(withRows(reversed));
            var first = executor.submit(one);
            var second = executor.submit(other);
            assertThat(first.get().imported() + second.get().imported()).isEqualTo(1200);
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM product", Long.class)).isEqualTo(1200);
    }

    @Test
    void summarisesStock() throws Exception {
        upload(withRows(
                row("A-1", "Cable", "Cables", "2026-06-14", 2.5, 10),
                row("A-1", "Cable", "Cables", "2026-06-13", 2.5, 4),
                row("B-1", "Mouse", "Input", "2026-06-10", 20, 1)));

        mvc.perform(get("/api/products/summary"))
                .andExpect(jsonPath("$.productCount").value(2))
                .andExpect(jsonPath("$.entryCount").value(3))
                .andExpect(jsonPath("$.inventoryValue").value(55.0))
                .andExpect(jsonPath("$.averageStockAgeDays").value(2.7));
    }

    @Test
    void summaryOfNoStockHasNoAverageAge() throws Exception {
        mvc.perform(get("/api/products/summary"))
                .andExpect(jsonPath("$.productCount").value(0))
                .andExpect(jsonPath("$.inventoryValue").value(0))
                .andExpect(jsonPath("$.averageStockAgeDays").value(nullValue()));
    }

    @Test
    void pagesAndSorts() throws Exception {
        upload(withRows(
                row("A", "Mid", "X", "2026-06-10", 1, 5),
                row("B", "New", "X", "2026-06-15", 1, 5),
                row("C", "Old", "X", "2026-06-01", 1, 5)));

        mvc.perform(get("/api/products?sort=stockAgeDays,desc&size=2"))
                .andExpect(jsonPath("$.content[*].sku", contains("C", "A")))
                .andExpect(jsonPath("$.content[*].stockAgeDays", contains(14, 5)))
                .andExpect(jsonPath("$.page.totalElements").value(3));
        mvc.perform(get("/api/products?sort=quantity&size=2&page=1"))
                .andExpect(jsonPath("$.content[*].sku", contains("C")));
        mvc.perform(get("/api/products?sort=password"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Cannot sort by 'password'"));
    }

    @Test
    void explainsWhyAFileIsRejected() throws Exception {
        mvc.perform(multipart("/api/imports").file(new MockMultipartFile("file", "stock.xlsx", null, "plain".getBytes())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("The file is not a readable Excel workbook (.xlsx or .xls)"));
        mvc.perform(multipart("/api/imports").file(new MockMultipartFile("file", new byte[0])))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("The file is empty"));
    }

    private ResultActions upload(InputStream workbook) throws Exception {
        return mvc.perform(multipart("/api/imports").file(new MockMultipartFile("file", workbook)));
    }
}
