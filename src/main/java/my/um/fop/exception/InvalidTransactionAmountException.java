package my.um.fop.exception;

/** Transaction construction rejects an invalid monetary amount or an amount above the simulation cap.
 * FinanceHandler.handle returns HTTP 400 with the exception name and message for the UI.
 */
public final class InvalidTransactionAmountException extends FinanceException {
    private static final long serialVersionUID = 1L;

    public InvalidTransactionAmountException(String message) {
        super(400, message);
    }
}
