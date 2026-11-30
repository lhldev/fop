package my.um.fop.repository;

import java.io.File;
import java.io.IOException;

import my.um.fop.exception.CorruptedDataFileException;
import my.um.fop.model.Transaction;

/**
 * In-memory store of {@link Transaction} objects backed by
 * {@code transactions.txt} in the data directory. Loading only rebuilds the
 * array; transactions are never re-applied to account balances.
 */
public class TransactionRepository {

    private static final int INITIAL_CAPACITY = 16;

    private final File file;
    private Transaction[] items;
    private int count;

    /**
     * Creates an empty repository pointing at
     * {@code <dataDir>/transactions.txt}.
     *
     * @param dataDir the directory holding the data files
     */
    public TransactionRepository(String dataDir) {
        this.file = new File(dataDir, "transactions.txt");
        this.items = new Transaction[INITIAL_CAPACITY];
        this.count = 0;
    }

    /**
     * Adds a transaction, growing the backing array by doubling when full.
     *
     * @param item the transaction to add (must not be {@code null})
     */
    public synchronized void add(Transaction item) {
        if (count == items.length) {
            Transaction[] bigger = new Transaction[items.length * 2];
            for (int i = 0; i < count; i++) {
                bigger[i] = items[i];
            }
            items = bigger;
        }
        items[count] = item;
        count++;
    }

    /**
     * Finds a transaction by id with a linear scan.
     *
     * @param id the transaction id
     * @return the transaction, or {@code null} if not found
     */
    public synchronized Transaction findById(String id) {
        for (int i = 0; i < count; i++) {
            if (items[i].getId().equals(id)) {
                return items[i];
            }
        }
        return null;
    }

    /**
     * Removes the transaction with the given id by shifting the array left.
     *
     * @param id the transaction id
     * @return {@code true} if a transaction was removed, {@code false} otherwise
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
     * Returns an exact-size copy of all transactions.
     *
     * @return a new array containing every stored transaction
     */
    public synchronized Transaction[] getAll() {
        Transaction[] copy = new Transaction[count];
        for (int i = 0; i < count; i++) {
            copy[i] = items[i];
        }
        return copy;
    }

    /**
     * Returns how many transactions are stored.
     *
     * @return the number of transactions
     */
    public synchronized int count() {
        return count;
    }

    /**
     * Clears the repository and rebuilds it from {@code transactions.txt}.
     * Blank lines are skipped; each remaining line is split with
     * {@code split("\\|", -1)} and line numbers are 1-based. A malformed
     * line throws {@link CorruptedDataFileException} naming the file and
     * line number. A missing file yields an empty repository. Balances are
     * never re-applied.
     *
     * @throws CorruptedDataFileException if a line cannot be parsed
     * @throws IOException if the file cannot be read
     */
    public synchronized void load() throws CorruptedDataFileException, IOException {
        items = new Transaction[INITIAL_CAPACITY];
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
            Transaction transaction = Transaction.fromFileRecord(cols, file.getName(), i + 1);
            add(transaction);
        }
    }

    /**
     * Writes every transaction to {@code transactions.txt} atomically,
     * creating the data directory if it is missing.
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
