package my.um.fop.exception;

/** LedgerState lookups reject missing account, transaction or budget IDs.
 * FinanceHandler.handle returns HTTP 404 with the exception name and message for the UI.
 */
public final class EntityNotFoundException extends FinanceException {
    private static final long serialVersionUID = 1L;

    public EntityNotFoundException(String message) {
        super(404, message);
    }
}
