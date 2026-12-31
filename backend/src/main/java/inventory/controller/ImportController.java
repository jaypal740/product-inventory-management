package inventory.controller;

import inventory.dto.ImportResult;
import inventory.exception.InvalidFileException;
import inventory.service.ImportService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@Tag(name = "Imports")
@RestController
class ImportController {

    private final ImportService importService;

    ImportController(ImportService importService) {
        this.importService = importService;
    }

    @Operation(summary = "Import an XLS or XLSX workbook",
            description = "Reads the first sheet. Valid rows are saved. Existing SKU and purchase date pairs "
                    + "are skipped. Row errors include Excel row numbers.")
    @RequestBody(required = true, content = @Content(mediaType = MediaType.MULTIPART_FORM_DATA_VALUE))
    @ApiResponse(responseCode = "200", description = "Workbook processed", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "Missing or invalid workbook",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "413", description = "Upload exceeds the configured size limit",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class)))
    @PostMapping("/api/imports")
    ImportResult importWorkbook(@RequestParam MultipartFile file) {
        if (file.isEmpty()) {
            throw new InvalidFileException("The file is empty");
        }
        return importService.importWorkbook(file);
    }
}
