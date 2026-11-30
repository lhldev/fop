package my.um.fop.repository;

import java.io.File;
import java.io.IOException;

import my.um.fop.exception.CorruptedDataFileException;
import my.um.fop.model.Loan;

/**
 * In-memory store of {@link Loan} objects backed by {@code loans.txt}
 * in the data directory. Uses a plain array plus a count, growing by doubling.
 */
public class LoanRepository {

    private static final int INITIAL_CAPACITY = 16;

    private final File file;
    private Loan[] items;
    private int count;

    /**
     * Creates an empty repository pointing at {@code <dataDir>/loans.txt}.
     *
     * @param dataDir the directory holding the data files
     */
    public LoanRepository(String dataDir) {
        this.file = new File(dataDir, "loans.txt");
        this.items = new Loan[INITIAL_CAPACITY];
        this.count = 0;
    }

    /**
     * Adds a loan, growing the backing array by doubling when full.
     *
     * @param item the loan to add (must not be {@code null})
     */
    public synchronized void add(Loan item) {
        if (count == items.length) {
            Loan[] bigger = new Loan[items.length * 2];
            for (int i = 0; i < count; i++) {
                bigger[i] = items[i];
            }
            items = bigger;
        }
        items[count] = item;
        count++;
    }

    /**
     * Finds a loan by id with a linear scan.
     *
     * @param id the loan id
     * @return the loan, or {@code null} if not found
     */
    public synchronized Loan findById(String id) {
        for (int i = 0; i < count; i++) {
            if (items[i].getId().equals(id)) {
                return items[i];
            }
        }
        return null;
    }

    /**
     * Removes the loan with the given id by shifting the array left.
     *
     * @param id the loan id
     * @return {@code true} if a loan was removed, {@code false} otherwise
     */
    public synchronized boolean removeById(String id) {
        for (int i = 0; i < count; i++) {
            if (items[i].getId().equals(id)) {
                for (int j = i; j < count - 1; j++) {
                    items[j] = items[j + 1];
                }
                count--;
                items[count] = null;
                return true;
            }
        }
        return false;
    }

    /**
     * Returns an exact-size copy of all loans.
     *
     * @return a new array containing every stored loan
     */
    public synchronized Loan[] getAll() {
        Loan[] copy = new Loan[count];
        for (int i = 0; i < count; i++) {
            copy[i] = items[i];
        }
        return copy;
    }

    /**
     * Returns how many loans are stored.
     *
     * @return the number of loans
     */
    public synchronized int count() {
        return count;
    }

    /**
     * Clears the repository and rebuilds it from {@code loans.txt}.
     * Blank lines are skipped; each remaining line is split with
     * {@code split("\\|", -1)} and line numbers are 1-based. A malformed
     * line throws {@link CorruptedDataFileException} naming the file and
     * line number. A missing file yields an empty repository.
     *
     * @throws CorruptedDataFileException if a line cannot be parsed
     * @throws IOException if the file cannot be read
     */
    public synchronized void load() throws CorruptedDataFileException, IOException {
        items = new Loan[INITIAL_CAPACITY];
        count = 0;
        String[] lines = TextFileStore.readLines(file);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (line == null) {
                continue;
            }
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            String[] cols = trimmed.split("\\|", -1);
            Loan loan = Loan.fromFileRecord(cols, file.getName(), i + 1);
            add(loan);
        }
    }

    /**
     * Writes every loan to {@code loans.txt} atomically, creating the data
     * directory if it is missing.
     *
     * @throws IOException if the file cannot be written
     */
    public synchronized void save() throws IOException {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        String[] lines = new String[count];
        for (int i = 0; i < count; i++) {
            lines[i] = items[i].toFileRecord();
        }
        TextFileStore.writeAtomic(file, lines, count);
    }
}
