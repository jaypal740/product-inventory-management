package inventory.integration.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = {
        "spring.servlet.multipart.max-file-size=512B",
        "spring.servlet.multipart.max-request-size=-1"
})
class UploadLimitIT extends BaseControllerIT {

    @Test
    @DisplayName("The upload error reflects a custom file limit and an unlimited request size")
    void importWorkbook__customLimits__reportsConfiguredSizes() throws IOException {
        // GIVEN a file one byte above the custom limit
        var file = Files.write(uploadDirectory.resolve("large.xlsx"), new byte[513]);

        // WHEN the multipart parser rejects the file
        var response = upload(file);

        // THEN the message reflects both effective limits
        assertThat(requireProblem(response, HttpStatus.CONTENT_TOO_LARGE).getDetail())
                .contains("512 bytes", "unlimited");
    }
}
