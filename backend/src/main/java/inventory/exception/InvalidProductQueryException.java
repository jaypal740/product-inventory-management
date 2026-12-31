package inventory.exception;

public class InvalidProductQueryException extends RuntimeException {

    public InvalidProductQueryException(String message) {
        super(message);
    }
}
