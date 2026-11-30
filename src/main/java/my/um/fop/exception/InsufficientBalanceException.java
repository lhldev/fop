package my.um.fop.exception;

/**
 * Thrown when a debit would take an account below its minimum allowed
 * balance (for example below 10.00 on a savings account).
 * The HTTP handler maps this exception to status 422 Unprocessable Content.
 */
public class InsufficientBalanceException extends Exception {
    /**
     * Creates the exception with a descriptive message.
     *
     * @param message description of the balance problem
     */
    public InsufficientBalanceException(String message) {
        super(message);
    }
}
