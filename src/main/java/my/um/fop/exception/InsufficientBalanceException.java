package my.um.fop.exception;

/** Account.debit rejects a debit below the account minimum, including a reversal.
 * FinanceHandler.handle returns HTTP 422 with the exception name and message for the UI.
 */
public final class InsufficientBalanceException extends FinanceException {
    private static final long serialVersionUID = 1L;

    public InsufficientBalanceException(String message) {
        super(422, message);
    }
}
