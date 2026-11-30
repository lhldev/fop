package my.um.fop.exception;

/**
 * Thrown while loading a data file when a line has the wrong number of
 * columns, an unknown record type, or a value that cannot be parsed as a
 * number, date or boolean. The message names the file and line number.
 * The HTTP handler maps this exception to status 422 Unprocessable Content.
 */
public class CorruptedDataFileException extends Exception {
    /**
     * Creates the exception with a descriptive message.
     *
     * @param message description of the corrupted line
     */
    public CorruptedDataFileException(String message) {
        super(message);
    }
}
