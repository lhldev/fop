package my.um.fop.exception;

/**
 * Thrown when a new entity would reuse an id that already exists, for
 * accounts as well as for duplicate payee, loan or transaction ids.
 * The HTTP handler maps this exception to status 409 Conflict.
 */
public class DuplicateAccountException extends Exception {
    /**
     * Creates the exception with a descriptive message.
     *
     * @param message description of the duplicate entity
     */
    public DuplicateAccountException(String message) {
        super(message);
    }
}
