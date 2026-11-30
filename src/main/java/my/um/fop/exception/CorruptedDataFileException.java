package my.um.fop.exception;

/** LedgerStore.load rejects malformed or inconsistent saved records.
 * FinanceHandler.handle returns HTTP 422 with the exception name and message for the UI.
 */
public final class CorruptedDataFileException extends FinanceException {
    private static final long serialVersionUID = 1L;

    public CorruptedDataFileException(String message) {
        super(422, message);
    }
}
