package inventory.integration.controller;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ApiDocumentationIT extends BaseControllerIT {

    @Test
    @DisplayName("The OpenAPI document describes the upload form and product queries")
    void openApi__inventoryEndpoints__documentsRequestsAndErrors() {
        // GIVEN the public API description
        var request = restTestClient.get().uri("/api/openapi");

        // WHEN a client loads the specification
        var response = request.exchange();

        // THEN the contract includes a file input, upload errors and all product views
        response.expectStatus().isOk().expectBody()
                .jsonPath("$.paths['/api/imports'].post.requestBody.content['multipart/form-data']"
                        + ".schema.properties.file.format").isEqualTo("binary")
                .jsonPath("$.paths['/api/imports'].post.requestBody.content['application/json']").doesNotExist()
                .jsonPath("$.paths['/api/imports'].post.responses['413']").exists()
                .jsonPath("$.paths['/api/products'].get.parameters[?(@.name == 'sort')]").exists()
                .jsonPath("$.paths['/api/products/categories'].get").exists()
                .jsonPath("$.paths['/api/products/summary'].get").exists();
    }

    @Test
    @DisplayName("Swagger UI loads its configuration and inventory specification under the API prefix")
    void swaggerUi__publicRoutes__loadsInventoryContract() {
        // GIVEN the browser entry point and configuration endpoint
        var page = restTestClient.get().uri("/api/swagger-ui/index.html");
        var config = restTestClient.get().uri("/api/openapi/swagger-config");

        // WHEN the browser loads the API explorer
        var html = page.exchange();
        var settings = config.exchange();

        // THEN both resources resolve under the public API prefix
        html.expectStatus().isOk();
        settings.expectStatus().isOk().expectBody().jsonPath("$.url").isEqualTo("/api/openapi");
    }
}
