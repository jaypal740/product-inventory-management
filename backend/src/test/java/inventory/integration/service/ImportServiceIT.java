package inventory.integration.service;

import static inventory.Workbooks.row;
import static inventory.Workbooks.withRows;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import inventory.dto.ImportResult;
import inventory.integration.BasePostgresIT;
import inventory.service.ImportService;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

class ImportServiceIT extends BasePostgresIT {

    @Autowired
    private ImportService importService;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Test
    @DisplayName("Concurrent uploads in opposite orders store each product once")
    void importWorkbook__concurrentUploads__storesEachProductOnce() throws Exception {
        // GIVEN two workbooks containing the same purchases in reverse order
        int productCount = 1_200;
        Object[][] rows = IntStream.range(0, productCount)
                .mapToObj(index -> row("SKU-" + index, "Name", "Category", "2026-06-01", 1, 1))
                .toArray(Object[][]::new);
        Object[][] reversedRows = IntStream.range(0, productCount)
                .mapToObj(index -> rows[productCount - 1 - index])
                .toArray(Object[][]::new);

        try (var executor = Executors.newFixedThreadPool(2)) {
            Callable<ImportResult> forwardImport = () -> importService.importWorkbook(withRows(rows));
            Callable<ImportResult> reverseImport = () -> importService.importWorkbook(withRows(reversedRows));

            // WHEN both imports run concurrently
            var forwardResult = executor.submit(forwardImport);
            var reverseResult = executor.submit(reverseImport);

            // THEN each purchase is stored exactly once
            int importedCount = forwardResult.get().imported() + reverseResult.get().imported();
            assertThat(importedCount).isEqualTo(productCount);
        }
        assertThat(productRepository.count()).isEqualTo(productCount);
    }

    @Test
    @DisplayName("Unrelated purchases can commit while another import is still open")
    void importWorkbook__unrelatedPurchases__commitsIndependently() {
        // GIVEN separate workbooks and a writer that keeps its transaction open
        var first = withRows(row("A", "Cable", "USB", "2026-06-01", 1, 1));
        var second = withRows(row("B", "Mouse", "Input", "2026-06-01", 2, 2));

        // WHEN the second upload runs before the first transaction completes
        try (var executor = Executors.newSingleThreadExecutor()) {
            transactionTemplate.executeWithoutResult(status -> {
                importService.importWorkbook(first);
                var pending = executor.submit(() -> importService.importWorkbook(second));

                // THEN it commits independently and survives rollback of the first import
                assertThat(pending).succeedsWithin(5, TimeUnit.SECONDS)
                        .satisfies(result -> assertThat(result.imported()).isOne());
                status.setRollbackOnly();
            });
        }
        assertThat(productRepository.findAll()).extracting(product -> product.getSku()).containsExactly("B");
    }

    @Test
    @DisplayName("A second import waits for the first transaction to commit")
    void importWorkbook__uncommittedProduct__waitsForFirstImport() throws Exception {
        // GIVEN two uploads for the same purchase
        var firstWorkbook = withRows(row("A-1", "First", "Cables", "2026-06-01", 1, 1));
        var secondWorkbook = withRows(row("A-1", "Second", "Cables", "2026-06-01", 2, 2));

        // WHEN the second import starts before the first commits
        try (var executor = Executors.newSingleThreadExecutor()) {
            var pendingImport = transactionTemplate.execute(status -> {
                importService.importWorkbook(firstWorkbook);
                var second = executor.submit(
                        () -> importService.importWorkbook(secondWorkbook));
                var blockingPid = entityManager
                        .createNativeQuery("SELECT pg_backend_pid()", Integer.class).getSingleResult();
                await().untilAsserted(() -> assertThat(entityManager.createNativeQuery("""
                        SELECT count(*) FROM pg_stat_activity WHERE :blockingPid = ANY(pg_blocking_pids(pid))
                        """, Long.class).setParameter("blockingPid", blockingPid).getSingleResult()).isEqualTo(1L));
                return second;
            });

            // THEN the second upload reports the duplicate without overwriting it
            assertThat(pendingImport.get().alreadyImported()).hasSize(1);
        }
        assertThat(productRepository.findAll())
                .filteredOn(product -> product.getSku().equals("A-1"))
                .extracting(product -> product.getName())
                .containsExactly("First");
    }

    @Test
    @DisplayName("Reports invalid rows and duplicates in workbook order")
    void importWorkbook__mixedErrors__keepsOriginalRowNumbers() {
        // GIVEN a duplicate followed by an invalid quantity
        var workbook = withRows(
                row("A", "Cable", "USB", "2026-06-01", 1, 2),
                row("A", "Cable", "USB", "2026-06-01", 1, 3),
                row("B", "Mouse", "Input", "2026-06-01", 1, -1));

        // WHEN the service merges reader and duplicate errors
        var result = importService.importWorkbook(workbook);

        // THEN errors follow the original row numbers
        assertThat(result.imported()).isOne();
        assertThat(result.rejected()).isEqualTo(2);
        assertThat(result.errors()).extracting(error -> error.row())
                .containsExactly(3, 4);
        assertThat(productRepository.count()).isOne();
    }
}
