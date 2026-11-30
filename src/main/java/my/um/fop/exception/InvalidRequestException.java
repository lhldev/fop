package my.um.fop.exception;

/**
 * Ththrown when a request is malformed or semantically invalid, for example
 * a missing or badly formatted date, an unknown biller or proxy type,
 * loan limits out of range, or deleting an account that still holds money.
 * The HTTP handler maps this exception to status 400 Bad Request.
 */
public class InvalidRequestException extends Exception {
    /**
     * Creates the exception with a descriptive message.
     *
     * @param message description of the invalid request
     */
    public InvalidRequestException(String message) {
        super(message);
    }
}
