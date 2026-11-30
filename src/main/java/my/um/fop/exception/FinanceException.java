package my.um.fop.exception;

/** Financial domain failure translated by FinanceHandler into an HTTP error. */
public class FinanceException extends RuntimeException {
    private static final long serialVersionUID = 1L;
    public final int status;

    public FinanceException(int status, String message) {
        super(message);
        this.status = status;
    }
}
