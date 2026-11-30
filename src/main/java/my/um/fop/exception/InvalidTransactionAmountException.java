package my.um.fop.exception;

/** Transaction construction rejects invalid amounts. Account.create and Account.validateCredit reject amounts
 * that would put a student wallet above its maximum balance. Account.credit enforces the same limit.
 * FinanceHandler.handle returns HTTP 400 with the exception name and message for the UI.
 */
public final class InvalidTransactionAmountException extends FinanceException {
    private static final long serialVersionUID = 1L;

    public InvalidTransactionAmountException(String message) {
        super(400, message);
    }
}
