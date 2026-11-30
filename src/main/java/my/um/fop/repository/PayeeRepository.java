package my.um.fop.repository;

import java.io.File;
import java.io.IOException;

import my.um.fop.exception.CorruptedDataFileException;
import my.um.fop.model.Payee;

/**
 * In-memory store of {@link Payee} objects backed by {@code payees.txt}
 * in the data directory. Uses a plain array plus a count, growing by doubling.
 */
public class PayeeRepository {

    private static final int INITIAL_CAPACITY = 16;

    private final File file;
    private Payee[] items;
    private int count;

    /**
     * Creates an empty repository pointing at {@code <dataDir>/payees.txt}.
     *
     * @param dataDir the directory holding the data files
     */
    public PayeeRepository(String dataDir) {
        this.file = new File(dataDir, "payees.txt");
        this.items = new Payee[INITIAL_CAPACITY];
        this.count = 0;
    }

    /**
     * Adds a payee, growing the backing array by doubling when full.
     *
     * @param item the payee to add (must not be {@code null})
     */
    public synchronized void add(Payee item) {
        if (count == items.length) {
            Payee[] bigger = new Payee[items.length * 2];
            for (int i = 0; i < count; i++) {
                bigger[i] = items[i];
            }
            items = bigger;
        }
        items[count] = item;
        count++;
    }

    /**
     * Finds a payee by id with a linear scan.
     *
     * @param id the payee id
     * @return the payee, or {@code null} if not found
     */
    public synchronized Payee findById(String id) {
        for (int i = 0; i < count; i++) {
            if (items[i].getId().equals(id)) {
                return items[i];
            }
        }
        return null;
    }

    /**
     * Removes the payee with the given id by shifting the array left.
     *
     * @param id the payee id
     * @return {@code true} if a payee was removed, {@code false} otherwise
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
     * Returns an exact-size copy of all payees.
     *
     * @return a new array containing every stored payee
     */
    public synchronized Payee[] getAll() {
        Payee[] copy = new Payee[count];
        for (int i = 0; i < count; i++) {
            copy[i] = items[i];
        }
        return copy;
    }

    /**
     * Returns how many payees are stored.
     *
     * @return the number of payees
     */
    public synchronized int count() {
        return count;
    }

    /**
     * Clears the repository and rebuilds it from {@code payees.txt}.
     * Blank lines are skipped; each remaining line is split with
     * {@code split("\\|", -1)} and line numbers are 1-based. A malformed
     * line throws {@link CorruptedDataFileException} naming the file and
     * line number. A missing file yields an empty repository.
     *
     * @throws CorruptedDataFileException if a line cannot be parsed
     * @throws IOException if the file cannot be read
     */
    public synchronized void load() throws CorruptedDataFileException, IOException {
        items = new Payee[INITIAL_CAPACITY];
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
            Payee payee = Payee.fromFileRecord(cols, file.getName(), i + 1);
            add(payee);
        }
    }

    /**
     * Writes every payee to {@code payees.txt} atomically, creating the data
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
