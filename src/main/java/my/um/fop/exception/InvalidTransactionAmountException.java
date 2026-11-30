package my.um.fop.exception;

/**
 * Thrown when a transaction amount is invalid, for example when it is not
 * positive, has more than two decimal places, exceeds the per-transaction
 * cap, or cannot be applied to the requested account (such as a transfer
 * with a missing or identical target account).
 * The HTTP handler maps this exception to status 400 Bad Request.
 */
public class InvalidTransactionAmountException extends Exception {
    /**
     * Creates the exception with a descriptive message.
     *
     * @param message description of the invalid amount
     */
    public InvalidTransactionAmountException(String message) {
        super(message);
    }
}
