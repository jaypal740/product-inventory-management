package inventory.integration.controller;

import static inventory.Workbooks.withRows;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import inventory.dto.ImportResult;
import inventory.dto.ProductRow;
import inventory.integration.BasePostgresIT;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.InputStreamSource;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec;
import org.springframework.util.LinkedMultiValueMap;

abstract class BaseControllerIT extends BasePostgresIT {

    static final String IMPORTS = "/api/imports";
    static final String PRODUCTS = "/api/products";

    @TempDir
    Path uploadDirectory;

    RestTestClient restTestClient;

    @BeforeEach
    void configureClient(@LocalServerPort int port) {
        restTestClient = RestTestClient.bindToServer()
                .baseUrl("http://localhost:" + port)
                .build();
    }

    Path writeWorkbook(String filename, InputStreamSource workbook) throws IOException {
        Path file = uploadDirectory.resolve(filename);
        try (var input = workbook.getInputStream()) {
            Files.copy(input, file);
        }
        return file;
    }

    ResponseSpec upload(Path file) {
        var form = new LinkedMultiValueMap<String, Object>();
        form.add("file", new FileSystemResource(file));
        return restTestClient.post()
                .uri(IMPORTS)
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(form)
                .exchange();
    }

    void importRows(Object[]... rows) throws IOException {
        var file = writeWorkbook("products.xlsx", withRows(rows));
        var result = requireSuccess(upload(file), ImportResult.class);
        assertThat(result.imported()).isEqualTo(rows.length);
        assertThat(result.errors()).isEmpty();
    }

    <T> T requireSuccess(ResponseSpec response, Class<T> bodyType) {
        var body = response.expectStatus().isOk()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
                .expectBody(bodyType)
                .returnResult()
                .getResponseBody();
        assertThat(body).isNotNull();
        return body;
    }

    ProblemDetail requireProblem(ResponseSpec response, HttpStatus status) {
        var problem = response.expectStatus().isEqualTo(status)
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody(ProblemDetail.class)
                .returnResult()
                .getResponseBody();
        assertThat(problem).isNotNull();
        assertThat(problem.getStatus()).isEqualTo(status.value());
        assertThat(problem.getDetail()).isNotBlank();
        return problem;
    }

    record ProductPage(List<ProductRow> content, PagedModel.PageMetadata page) {
    }
}
