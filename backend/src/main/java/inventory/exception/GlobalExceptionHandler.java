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
class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private static final String MULTIPART_REQUIRED =
            "Send the workbook as multipart/form-data in the field 'file'";
    private static final String UPLOAD_LIMIT_MESSAGE =
            "Upload too large. Maximum file size is %s and maximum request size is %s.";

    private final MultipartProperties multipartProperties;

    GlobalExceptionHandler(MultipartProperties multipartProperties) {
        this.multipartProperties = multipartProperties;
    }

    @ExceptionHandler
    ProblemDetail handleInvalidProductQuery(InvalidProductQueryException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, exception.getMessage());
    }

    @ExceptionHandler
    ProblemDetail handleInvalidFile(InvalidFileException exception) {
        log.info("Rejected upload: {}", exception.getMessage(), exception.getCause());
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, exception.getMessage());
    }

    @ExceptionHandler(MultipartException.class)
    ProblemDetail handleMultipartError() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, MULTIPART_REQUIRED);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ProblemDetail handleOversizedUpload() {
        String detail = UPLOAD_LIMIT_MESSAGE.formatted(
                formatLimit(multipartProperties.getMaxFileSize()),
                formatLimit(multipartProperties.getMaxRequestSize()));
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONTENT_TOO_LARGE, detail);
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
