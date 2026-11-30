package my.um.fop.exception;

/** LedgerState.addAccount rejects an existing account ID.
 * FinanceHandler.handle returns HTTP 409 with the exception name and message for the UI.
 */
public final class DuplicateAccountException extends FinanceException {
    private static final long serialVersionUID = 1L;

    public DuplicateAccountException(String message) {
        super(409, message);
    }
}
