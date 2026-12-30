package inventory.importing;

/** A single cell holds an unusable value. The message is shown to the user. */
class InvalidCellException extends Exception {

    InvalidCellException(String message) {
        super(message);
    }

    InvalidCellException(String message, Throwable cause) {
        super(message, cause);
    }
}
