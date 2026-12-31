package inventory.exception;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.servlet.autoconfigure.MultipartProperties;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.util.unit.DataSize;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;

@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
class UploadExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(UploadExceptionHandler.class);

    private final MultipartProperties multipartProperties;

    UploadExceptionHandler(MultipartProperties multipartProperties) {
        this.multipartProperties = multipartProperties;
    }

    @ExceptionHandler
    ProblemDetail handleInvalidFile(InvalidFileException e) {
        log.info("Rejected upload: {}", e.getMessage(), e.getCause());
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    @ExceptionHandler
    ProblemDetail handleMultipartError(MultipartException e) {
        return ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST, "Send the workbook as multipart/form-data in the field 'file'");
    }

    @ExceptionHandler
    ProblemDetail handleOversizedUpload(MaxUploadSizeExceededException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONTENT_TOO_LARGE,
                "Upload too large. Maximum file size is %s and maximum request size is %s."
                        .formatted(formatLimit(multipartProperties.getMaxFileSize()),
                                formatLimit(multipartProperties.getMaxRequestSize())));
    }

    private static String formatLimit(DataSize limit) {
        if (limit.isNegative()) {
            return "unlimited";
        }
        return limit.equals(DataSize.ofMegabytes(limit.toMegabytes()))
                ? limit.toMegabytes() + " MB"
                : limit.toBytes() + " bytes";
    }
}
