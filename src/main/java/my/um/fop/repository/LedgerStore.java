package my.um.fop.repository;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import my.um.fop.exception.CorruptedDataFileException;
import my.um.fop.model.Account;
import my.um.fop.model.Budget;
import my.um.fop.model.FinanceRecord;
import my.um.fop.model.Transaction;
import static my.um.fop.util.Json.quote;

/** One writer (the running JVM). A commit marker lets startup finish interrupted multi-file saves. */
public final class LedgerStore {
    private static final String[] FILES = {"accounts.txt", "transactions.txt", "budgets.txt"};
    private final File directory;
    private final File pending;
    private boolean snapshotExpected;
    private String lastLoad, lastSave, lastSaveError;

    public LedgerStore(File directory) {
        this.directory = directory;
        this.pending = new File(directory, ".finance-pending");
    }

    public boolean needsRecovery() { return pending.exists(); }

    public synchronized LedgerState load() throws IOException {
        if (directory.exists() && !directory.isDirectory()) throw new IOException("Expected data directory: " + directory);
        finishPending();
        LedgerState loaded = new LedgerState();
        // Only a new data directory can start with no tables. A saved snapshot contains all three.
        for (String name : FILES) {
            if (new File(directory, name).exists()) snapshotExpected = true;
        }
        for (int i = 0; snapshotExpected && i < FILES.length; i++) {
            File file = new File(directory, FILES[i]);
            if (!file.exists()) throw new CorruptedDataFileException("Missing ledger file: " + file);
            try (BufferedReader in = new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8.newDecoder()))) {
                String line;
                int number = 0;
                while ((line = in.readLine()) != null) {
                    number++;
                    try {
                        parse(loaded, i, line.split("\\|", -1));
                    } catch (RuntimeException ex) {
                        throw new CorruptedDataFileException(file + ":" + number + ": " + ex.getMessage());
                    }
                }
            } catch (java.nio.charset.CharacterCodingException ex) {
                throw new CorruptedDataFileException(file + ": invalid UTF-8.");
            }
        }
        lastLoad = Instant.now().toString();
        return loaded;
    }

    private static void parse(LedgerState state, int table, String[] fields) {
        int expected = switch (table) { case 0 -> 5; case 1 -> 9; default -> 6; };
        if (fields.length != expected) throw new IllegalArgumentException("Expected " + expected + " columns.");
        switch (table) {
            case 0 -> state.addAccount(Account.create(fields[0], fields[1], fields[2], fields[3], fields[4]));
            case 1 -> {
                if (!"true".equals(fields[7]) && !"false".equals(fields[7])) throw new IllegalArgumentException("Invalid flagged value.");
                Transaction tx = Transaction.create(fields[0], fields[1], state.accounts.require(fields[2]), fields[3],
                    fields[4], fields[5], fields[6], Boolean.parseBoolean(fields[7]), fields[8]);
                state.addTransaction(tx); // Snapshot balances already include this transaction.
            }
            default -> {
                if (!"BUDGET".equals(fields[0])) throw new IllegalArgumentException("Expected BUDGET.");
                state.putBudget(new Budget(fields[1], fields[2], fields[3], fields[4], fields[5]), false);
            }
        }
    }

    public synchronized void save(LedgerState state) throws IOException {
        try {
            if (pending.exists()) throw new IOException("Previous ledger commit needs recovery.");
            if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Cannot create " + directory);
            stage(FILES[0], state.accounts);
            stage(FILES[1], state.transactions);
            stage(FILES[2], state.budgets);
            if (!pending.createNewFile()) throw new IOException("Cannot mark ledger commit.");
            finishPending();
            snapshotExpected = true;
            lastSave = Instant.now().toString();
            lastSaveError = null;
        } catch (IOException ex) {
            lastSaveError = ex.getMessage();
            throw ex;
        }
    }

    private void stage(String name, RecordTable<? extends FinanceRecord> records) throws IOException {
        File target = new File(directory, name);
        if (target.exists() && !target.isFile()) throw new IOException("Expected a data file: " + target);
        try (FileOutputStream stream = new FileOutputStream(new File(directory, name + ".tmp"));
             BufferedWriter out = new BufferedWriter(new OutputStreamWriter(stream, StandardCharsets.UTF_8))) {
            for (int i = 0; i < records.size(); i++) {
                out.write(records.at(i).toFileRecord());
                out.newLine();
            }
            out.flush();
            stream.getFD().sync();
        }
    }

    private void finishPending() throws IOException {
        if (!pending.exists()) return;
        for (String name : FILES) {
            File staged = new File(directory, name + ".tmp");
            File target = new File(directory, name);
            if (!staged.exists()) {
                if (!target.isFile()) throw new IOException("Missing committed data file: " + target);
                continue;
            }
            if (staged.renameTo(target)) continue;
            try (FileInputStream in = new FileInputStream(staged); FileOutputStream out = new FileOutputStream(target)) {
                in.transferTo(out);
                out.getFD().sync();
            }
            if (!staged.delete()) throw new IOException("Cannot retire staged file: " + staged);
        }
        if (!pending.delete()) throw new IOException("Cannot finish ledger commit.");
    }

    public String status(LedgerState state, String loadError) {
        return "{\"directory\":" + quote(directory.getPath())
            + ",\"accountsPath\":" + quote(new File(directory, FILES[0]).getPath())
            + ",\"transactionsPath\":" + quote(new File(directory, FILES[1]).getPath())
            + ",\"budgetsPath\":" + quote(new File(directory, FILES[2]).getPath())
            + ",\"accounts\":" + state.accounts.size() + ",\"transactions\":" + state.transactions.size()
            + ",\"budgets\":" + state.budgets.size() + ",\"lastLoad\":" + quote(lastLoad) + ",\"lastSave\":" + quote(lastSave)
            + ",\"lastSaveError\":" + quote(lastSaveError) + ",\"lastLoadError\":" + quote(loadError) + "}";
    }
}
