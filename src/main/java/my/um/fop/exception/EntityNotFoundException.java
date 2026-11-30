package my.um.fop.exception;

/**
 * Thrown when a requested account, transaction, payee or loan does not
 * exist.
 * The HTTP handler maps this exception to status 404 Not Found.
 */
public class EntityNotFoundException extends Exception {
    /**
     * Creates the exception with a descriptive message.
     *
     * @param message description of the missing entity
     */
    public EntityNotFoundException(String message) {
        super(message);
    }
}
