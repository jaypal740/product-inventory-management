package inventory.importing;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.MultipartFile;

@RestController
class ImportController {

    private final ImportService imports;

    ImportController(ImportService imports) {
        this.imports = imports;
    }

    @PostMapping("/api/imports")
    ImportResult importFile(@RequestParam MultipartFile file) {
        if (file.isEmpty()) {
            throw new InvalidFileException("The file is empty");
        }
        return imports.importFile(file);
    }

    // An oversized upload fails before a controller is chosen, so this cannot live in the controller itself.
    @RestControllerAdvice
    @Order(Ordered.HIGHEST_PRECEDENCE)
    static class UploadErrors {

        private static final Logger log = LoggerFactory.getLogger(UploadErrors.class);

        @ExceptionHandler
        ProblemDetail invalidFile(InvalidFileException e) {
            log.info("Rejected upload: {}", e.getMessage(), e.getCause());
            return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
        }

        @ExceptionHandler
        ProblemDetail notMultipart(MultipartException e) {
            return ProblemDetail.forStatusAndDetail(
                    HttpStatus.BAD_REQUEST, "Send the workbook as multipart/form-data in the field 'file'");
        }

        @ExceptionHandler
        ProblemDetail tooLarge(MaxUploadSizeExceededException e) {
            return ProblemDetail.forStatusAndDetail(HttpStatus.CONTENT_TOO_LARGE, "The file is larger than 10 MB");
        }
    }
}
