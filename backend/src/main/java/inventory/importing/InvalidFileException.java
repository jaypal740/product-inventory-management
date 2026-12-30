package inventory.importing;

/** The file as a whole cannot be imported. The message is shown to the user. */
class InvalidFileException extends RuntimeException {

    InvalidFileException(String message) {
        super(message);
    }

    InvalidFileException(String message, Throwable cause) {
        super(message, cause);
    }
}
