package inventory.exception;

/**
 * A single cell holds an unusable value. The message is shown to the user.
 */
public class InvalidCellException extends Exception {

    public InvalidCellException(String message) {
        super(message);
    }

    public InvalidCellException(String message, Throwable cause) {
        super(message, cause);
    }
}
