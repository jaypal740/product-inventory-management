package inventory.integration.controller;

import static inventory.Workbooks.headers;
import static inventory.Workbooks.row;
import static inventory.Workbooks.sheet;
import static inventory.Workbooks.withRows;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.time.LocalDate;

import inventory.dto.ImportResult;
import inventory.dto.ImportResult.KnownRow;
import inventory.dto.ProductRow;
import inventory.dto.RowError;

import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.util.LinkedMultiValueMap;

class ImportControllerIT extends BaseControllerIT {

    @Test
    @DisplayName("Distinguishes repeated spreadsheet rows from previously imported purchases")
    void importWorkbook__mixedRows__reportsDuplicates() throws IOException {
        // GIVEN an existing cable and a workbook with two different kinds of duplicates
        importRows(row("A-1", "Old name", "Cables", "2026-06-01", 5, 10));
        var workbook = writeWorkbook("mixed.xlsx", withRows(
                row("B-1", "Mouse", "Input", "2026-06-05", 20, 2),
                row("B-1", "Mouse again", "Input", "05/06/2026", 21, 3),
                row("B-1", "Mouse", "Input", "2026-06-06", 20, 2),
                row("A-1", "New name", "Cables", "2026-06-01", 6, 11)));

        // WHEN the client uploads the workbook and retrieves the original purchase
        var response = upload(workbook);
        var products = restTestClient.get()
                .uri(PRODUCTS + "?search=A-1")
                .exchange();

        // THEN only new purchases are inserted and the original name is preserved
        var result = requireSuccess(response, ImportResult.class);
        assertThat(result.totalRows()).isEqualTo(4);
        assertThat(result.imported()).isEqualTo(2);
        assertThat(result.rejected()).isOne();
        assertThat(result.errors()).containsExactly(new RowError(
                3, "Product SKU + Purchase Date", "B-1 on 2026-06-05 is already in row 2"));
        assertThat(result.alreadyImported()).containsExactly(new KnownRow(5, "A-1", LocalDate.of(2026, 6, 1)));
        assertThat(requireSuccess(products, ProductPage.class).content())
                .extracting(ProductRow::name)
                .containsExactly("Old name");
    }

    @Test
    @DisplayName("Imports an Excel 97 workbook with a formula")
    void importWorkbook__legacyXls__storesCalculatedQuantity() throws IOException {
        // GIVEN an XLS file containing a quantity formula
        var file = writeWorkbook("legacy.xls", sheet(new HSSFWorkbook(), headers(),
                row("A", "Cable", "USB", "2026-06-01", 5, "=2*3")));

        // WHEN the file is submitted and the inventory is read back
        var response = upload(file);
        var products = restTestClient.get()
                .uri(PRODUCTS)
                .exchange();

        // THEN the API returns the evaluated quantity
        assertThat(requireSuccess(response, ImportResult.class).imported()).isOne();
        assertThat(requireSuccess(products, ProductPage.class).content())
                .extracting(ProductRow::quantity)
                .containsExactly(6);
    }

    @Test
    @DisplayName("Reports the offending row and column for a nonnumeric quantity")
    void importWorkbook__invalidQuantity__rejectsRow() throws IOException {
        // GIVEN a valid spreadsheet with a text quantity
        var file = writeWorkbook("invalid.xlsx", withRows(row("A", "Cable", "USB", "2026-06-01", 5, "ten")));

        // WHEN the workbook is uploaded
        var response = upload(file);

        // THEN the file is accepted but the row is rejected
        var result = requireSuccess(response, ImportResult.class);
        assertThat(result.imported()).isZero();
        assertThat(result.rejected()).isOne();
        assertThat(result.errors()).containsExactly(new RowError(2, "Quantity", "'ten' is not a number"));
    }

    @Test
    @DisplayName("Explains how to submit the workbook as multipart data")
    void importWorkbook__nonMultipartRequest__returnsBadRequest() {
        // GIVEN a JSON body instead of a multipart file
        String json = "{}";

        // WHEN the request reaches the upload endpoint
        var response = restTestClient.post()
                .uri(IMPORTS)
                .contentType(MediaType.APPLICATION_JSON)
                .body(json)
                .exchange();

        // THEN the error identifies the required form field
        assertThat(requireProblem(response, HttpStatus.BAD_REQUEST).getDetail())
                .isEqualTo("Send the workbook as multipart/form-data in the field 'file'");
    }

    @Test
    @DisplayName("Distinguishes an empty file from an unreadable workbook")
    void importWorkbook__unreadableFile__returnsBadRequest() throws IOException {
        // GIVEN a text file disguised as Excel and a zero-byte file
        var malformed = Files.writeString(uploadDirectory.resolve("broken.xlsx"), "plain");
        var empty = Files.createFile(uploadDirectory.resolve("empty.xlsx"));

        // WHEN both files are submitted separately
        var malformedResponse = upload(malformed);
        var emptyResponse = upload(empty);

        // THEN each rejection explains its own cause
        assertThat(requireProblem(malformedResponse, HttpStatus.BAD_REQUEST).getDetail())
                .isEqualTo("The file is not a readable Excel workbook (.xlsx or .xls)");
        assertThat(requireProblem(emptyResponse, HttpStatus.BAD_REQUEST).getDetail()).isEqualTo("The file is empty");
    }

    @Test
    @DisplayName("A workbook missing required headers is rejected before any products are stored")
    void importWorkbook__missingColumns__returnsBadRequest() throws IOException {
        // GIVEN a readable workbook missing the price and purchase date columns
        var file = writeWorkbook("missing-columns.xls", sheet(new HSSFWorkbook(),
                row("Product SKU", "Product Name", "Category", "Quantity"), row("A", "Mouse", "Input", 1)));

        // WHEN the client uploads the file and checks inventory
        var response = upload(file);
        var products = restTestClient.get()
                .uri(PRODUCTS)
                .exchange();

        // THEN the error names both missing columns and no rows were inserted
        assertThat(requireProblem(response, HttpStatus.BAD_REQUEST).getDetail())
                .isEqualTo("Missing columns in row 1: Purchase Date, Unit Price");
        assertThat(requireSuccess(products, ProductPage.class).content()).isEmpty();
    }

    @Test
    @DisplayName("The servlet rejects a file above the multipart limit")
    void importWorkbook__oversizedFile__returnsPayloadTooLarge() throws IOException {
        // GIVEN a file one byte above the configured 10 MB limit
        var file = Files.write(uploadDirectory.resolve("oversized.xlsx"), new byte[10 * 1024 * 1024 + 1]);

        // WHEN the server parses the upload
        var response = upload(file);

        // THEN the problem response includes the configured limits
        assertThat(requireProblem(response, HttpStatus.CONTENT_TOO_LARGE).getDetail())
                .contains("10 MB", "11 MB");
    }

    @Test
    @DisplayName("A failed database write rolls back every row and hides internal details")
    @Sql(statements = "ALTER TABLE product ADD CONSTRAINT test_failed_insert CHECK (sku <> 'FAIL')")
    @Sql(statements = "ALTER TABLE product DROP CONSTRAINT test_failed_insert",
            executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
    void importWorkbook__databaseFailure__returnsSafeErrorAndRollsBack() throws IOException {
        // GIVEN a test database constraint that rejects only the second purchase
        var file = writeWorkbook("rollback.xlsx", withRows(
                row("OK", "Cable", "USB", "2026-06-01", 1, 2),
                row("FAIL", "Mouse", "Input", "2026-06-01", 2, 3)));

        // WHEN the server attempts to persist both rows
        var response = upload(file);
        var products = restTestClient.get()
                .uri(PRODUCTS)
                .exchange();

        // THEN no SQL details escape and no partial import remains
        var problem = requireProblem(response, HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(problem.getDetail()).isEqualTo("The request could not be completed.");
        assertThat(problem.getProperties()).isNullOrEmpty();
        assertThat(requireSuccess(products, ProductPage.class).content()).isEmpty();
    }

    @Test
    @DisplayName("Multipart uploads must include the file field")
    void importWorkbook__missingFilePart__returnsBadRequest() throws IOException {
        // GIVEN a real workbook under the wrong field name
        var file = writeWorkbook("stock.xlsx", withRows(row("A", "Mouse", "Input", "2026-06-01", 1, 1)));
        var form = new LinkedMultiValueMap<String, Object>();
        form.add("workbook", new FileSystemResource(file));

        // WHEN the client submits the multipart request
        var response = restTestClient.post()
                .uri(IMPORTS)
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(form)
                .exchange();

        // THEN the error identifies the missing part
        assertThat(requireProblem(response, HttpStatus.BAD_REQUEST).getDetail()).contains("file");
    }

    @Test
    @DisplayName("Reading the upload endpoint returns method not allowed")
    void importWorkbook__getRequest__returnsMethodNotAllowed() {
        // GIVEN an endpoint that accepts uploads only
        var request = restTestClient.get().uri(IMPORTS);

        // WHEN a client tries to read the endpoint
        var response = request.exchange();

        // THEN Spring preserves the allowed method and error status
        response.expectHeader().valueEquals("Allow", "POST");
        requireProblem(response, HttpStatus.METHOD_NOT_ALLOWED);
    }
}
