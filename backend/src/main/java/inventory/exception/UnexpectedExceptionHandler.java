package inventory.exception;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

// Let Spring MVC handle request validation and protocol errors first.
@RestControllerAdvice(basePackages = "inventory.controller")
@Order(Ordered.LOWEST_PRECEDENCE)
class UnexpectedExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(UnexpectedExceptionHandler.class);

    @ExceptionHandler
    ProblemDetail handleUnexpectedFailure(Exception exception) {
        log.error("Inventory request failed", exception);
        return ProblemDetail.forStatusAndDetail(
                HttpStatus.INTERNAL_SERVER_ERROR, "The request could not be completed.");
    }
}
