package my.um.fop.repository;

import java.io.File;
import java.io.IOException;

import my.um.fop.exception.CorruptedDataFileException;
import my.um.fop.model.Account;

/**
 * In-memory store of {@link Account} objects backed by {@code accounts.txt}
 * in the data directory. Uses a plain array plus a count, growing by doubling.
 */
public class AccountRepository {

    private static final int INITIAL_CAPACITY = 16;

    private final File file;
    private Account[] items;
    private int count;

    /**
     * Creates an empty repository pointing at {@code <dataDir>/accounts.txt}.
     *
     * @param dataDir the directory holding the data files
     */
    public AccountRepository(String dataDir) {
        this.file = new File(dataDir, "accounts.txt");
        this.items = new Account[INITIAL_CAPACITY];
        this.count = 0;
    }

    /**
     * Adds an account, growing the backing array by doubling when full.
     *
     * @param item the account to add (must not be {@code null})
     */
    public synchronized void add(Account item) {
        if (count == items.length) {
            Account[] bigger = new Account[items.length * 2];
            for (int i = 0; i < count; i++) {
                bigger[i] = items[i];
            }
            items = bigger;
        }
        items[count] = item;
        count++;
    }

    /**
     * Finds an account by id with a linear scan.
     *
     * @param id the account id
     * @return the account, or {@code null} if not found
     */
    public synchronized Account findById(String id) {
        for (int i = 0; i < count; i++) {
            if (items[i].getId().equals(id)) {
                return items[i];
            }
        }
        return null;
    }

    /**
     * Removes the account with the given id by shifting the array left.
     *
     * @param id the account id
     * @return {@code true} if an account was removed, {@code false} otherwise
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
     * Returns an exact-size copy of all accounts.
     *
     * @return a new array containing every stored account
     */
    public synchronized Account[] getAll() {
        Account[] copy = new Account[count];
        for (int i = 0; i < count; i++) {
            copy[i] = items[i];
        }
        return copy;
    }

    /**
     * Returns how many accounts are stored.
     *
     * @return the number of accounts
     */
    public synchronized int count() {
        return count;
    }

    /**
     * Clears the repository and rebuilds it from {@code accounts.txt}.
     * Blank lines are skipped; each remaining line is split with
     * {@code split("\\|", -1)} and line numbers are 1-based. A malformed
     * line throws {@link CorruptedDataFileException} naming the file and
     * line number. A missing file yields an empty repository.
     *
     * @throws CorruptedDataFileException if a line cannot be parsed
     * @throws IOException if the file cannot be read
     */
    public synchronized void load() throws CorruptedDataFileException, IOException {
        items = new Account[INITIAL_CAPACITY];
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
            Account account = Account.fromFileRecord(cols, file.getName(), i + 1);
            add(account);
        }
    }

    /**
     * Writes every account to {@code accounts.txt} atomically, creating
     * the data directory if it is missing.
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
