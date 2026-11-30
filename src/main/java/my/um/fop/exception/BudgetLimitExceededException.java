package my.um.fop.exception;

/** Budget construction rejects invalid limits or alerts, and LedgerService rejects an unapproved overspend.
 * FinanceHandler.handle returns HTTP 422 with the exception name and message for the UI.
 */
public final class BudgetLimitExceededException extends FinanceException {
    private static final long serialVersionUID = 1L;

    public BudgetLimitExceededException(String message) {
        super(422, message);
    }
}
