package my.um.fop.repository;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import my.um.fop.exception.CorruptedDataFileException;
import my.um.fop.model.Account;
import my.um.fop.model.Budget;
import my.um.fop.model.Bill;
import my.um.fop.model.BillPaymentLink;
import my.um.fop.model.FinanceRecord;
import my.um.fop.model.Loan;
import my.um.fop.model.Payee;
import my.um.fop.model.ProviderLink;
import my.um.fop.model.SavedBill;
import my.um.fop.model.Transaction;
import static my.um.fop.util.Json.quote;

/** One writer (the running JVM). A commit marker lets startup finish interrupted multi-file saves. */
public final class LedgerStore {
    private static final String[] FILES = {"accounts.txt", "transactions.txt", "budgets.txt", "loans.txt", "payees.txt",
        "bills.txt", "payments.txt", "savedbills.txt", "links.txt"};
    private static final int LEGACY_TABLE_COUNT = 3;
    private static final int BANK_TABLE_COUNT = 5;
    private static final int BILL_TABLE_COUNT = 7;
    private static final int SAVED_TABLE_COUNT = 8;
    private static final int LINKS_TABLE_COUNT = 9;
    private static final String DEFERRED_COMMIT = "Commit recorded; finishing on next request: ";
    private File directory;
    private File pending;
    private File bankFormat;
    private File stagedBankFormat;
    private File billFormat;
    private File savedFormat;
    private File linksFormat;
    private boolean snapshotExpected;
    private String lastLoad, lastSave, lastSaveError;

    public LedgerStore(File directory) {
        retarget(directory);
    }

    /**
     * Switches the active data directory for persona demos. The caller reloads state afterwards;
     * no save is attempted on the old directory, so switching never mutates the operator's files.
     */
    public synchronized void retarget(File newDirectory) {
        this.directory = newDirectory;
        this.pending = new File(directory, ".finance-pending");
        this.bankFormat = new File(directory, ".finance-v2");
        this.stagedBankFormat = new File(directory, ".finance-v2.tmp");
        this.billFormat = new File(directory, ".finance-bills");
        this.savedFormat = new File(directory, ".finance-savedbills");
        this.linksFormat = new File(directory, ".finance-links");
        lastSave = null;
        lastSaveError = null;
        snapshotExpected = false;
    }

    public boolean needsRecovery() { return pending.exists(); }

    /** The data directory, for auxiliary outputs such as statement reports. */
    public File directory() { return directory; }

    public synchronized LedgerState load() throws IOException {
        if (directory.exists() && !directory.isDirectory()) throw new IOException("Expected data directory: " + directory);
        finishPending();
        if (lastSaveError != null && lastSaveError.startsWith(DEFERRED_COMMIT)) lastSaveError = null;
        LedgerState loaded = new LedgerState();
        // A three-table snapshot is valid until the first bank snapshot is saved or adopted.
        int tableCount = requiredTableCount(false);
        if (tableCount >= BANK_TABLE_COUNT) snapshotExpected = true;
        for (String name : FILES) {
            if (new File(directory, name).exists()) snapshotExpected = true;
        }
        for (int i = 0; snapshotExpected && i < tableCount; i++) {
            File file = new File(directory, FILES[i]);
            if (!file.exists()) {
                throw new CorruptedDataFileException("Missing ledger file: " + file);
            }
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
        markFormats(tableCount);
        lastLoad = Instant.now().toString();
        return loaded;
    }

    private static void parse(LedgerState state, int table, String[] fields) {
        int expected = switch (table) { case 0 -> 5; case 1 -> 9; case 3 -> 10; case 5 -> 8; case 7 -> 5; case 8 -> 7; default -> 6; };
        if (fields.length != expected)
            throw new IllegalArgumentException("Expected " + expected + " columns.");
        switch (table) {
            case 0 -> state.addAccount(Account.restore(fields[0], fields[1], fields[2], fields[3], fields[4]));
            case 1 -> {
                if (!"true".equals(fields[7]) && !"false".equals(fields[7])) throw new IllegalArgumentException("Invalid flagged value.");
                Transaction tx = Transaction.create(fields[0], fields[1], state.accounts.require(fields[2]), fields[3],
                    fields[4], fields[5], fields[6], Boolean.parseBoolean(fields[7]), fields[8]);
                state.addTransaction(tx); // Snapshot balances already include this transaction.
            }
            case 3 -> {
                if (!"LOAN".equals(fields[0])) throw new IllegalArgumentException("Expected LOAN.");
                Loan loan = new Loan(fields[1], fields[2], fields[3], fields[4], fields[6], fields[7], fields[8], fields[9]);
                if (!fields[5].trim().equals(loan.annualRatePct.toPlainString())) {
                    throw new IllegalArgumentException("Rate column does not match the loan type.");
                }
                state.loans.add(loan);
            }
            case 4 -> {
                if (!"PAYEE".equals(fields[0])) throw new IllegalArgumentException("Expected PAYEE.");
                state.addPayee(new Payee(fields[1], fields[2], fields[3], fields[4], fields[5]));
            }
            case 5 -> {
                if (!"BILL".equals(fields[0])) throw new IllegalArgumentException("Expected BILL.");
                if (!"true".equals(fields[3]) && !"false".equals(fields[3])) throw new IllegalArgumentException("Invalid monthly value.");
                if (state.bills.indexOf(fields[1]) >= 0) throw new IllegalArgumentException("Duplicate bill ID.");
                state.bills.add(new Bill(fields[1], fields[2], Boolean.parseBoolean(fields[3]), fields[4], fields[5],
                    Integer.parseInt(fields[6]), fields[7]));
            }
            case 6 -> {
                if (!"PAYMENT".equals(fields[0])) throw new IllegalArgumentException("Expected PAYMENT.");
                BillPaymentLink link = new BillPaymentLink(fields[1], fields[2], fields[3], fields[4], fields[5]);
                state.bills.require(link.billId);
                Transaction transaction = state.transactions.require(link.transactionId);
                if (!transaction.isExpense() || state.billLinks.indexOf(link.id) >= 0)
                    throw new IllegalArgumentException("Invalid bill payment link.");
                state.billLinks.add(link);
            }
            case 7 -> {
                if (!"SAVEDBILL".equals(fields[0])) throw new IllegalArgumentException("Expected SAVEDBILL.");
                state.addSavedBill(new SavedBill(fields[1], fields[2], fields[3], fields[4]));
            }
            case 8 -> {
                if (!"LINK".equals(fields[0])) throw new IllegalArgumentException("Expected LINK.");
                state.addLink(new ProviderLink(fields[1], fields[2], fields[3], fields[4], fields[5], fields[6]));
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
            stage(FILES[3], state.loans);
            stage(FILES[4], state.payees);
            stage(FILES[5], state.bills);
            stage(FILES[6], state.billLinks);
            stage(FILES[7], state.savedBills);
            stage(FILES[8], state.links);
            if (!stagedBankFormat.createNewFile() && !stagedBankFormat.isFile()) {
                throw new IOException("Cannot stage ledger format: " + stagedBankFormat);
            }
            if (!pending.createNewFile()) throw new IOException("Cannot mark ledger commit.");
            // The marker makes the commit durable; a failed finish is retried by recovery, so the caller must not see a failure.
            String finishError = null;
            try {
                finishPending();
            } catch (IOException ex) {
                finishError = DEFERRED_COMMIT + ex.getMessage();
            }
            snapshotExpected = true;
            lastSave = Instant.now().toString();
            lastSaveError = finishError;
        } catch (IOException | CorruptedDataFileException ex) {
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
        int tableCount = requiredTableCount(true);
        for (int i = 0; i < tableCount; i++) {
            File staged = new File(directory, FILES[i] + ".tmp");
            File target = new File(directory, FILES[i]);
            if (!staged.exists()) {
                if (!target.isFile()) throw new CorruptedDataFileException("Missing committed data file: " + target);
                continue;
            }
            if (staged.renameTo(target)) continue;
            try (FileInputStream in = new FileInputStream(staged); FileOutputStream out = new FileOutputStream(target)) {
                in.transferTo(out);
                out.getFD().sync();
            }
            if (!staged.delete()) throw new IOException("Cannot retire staged file: " + staged);
        }
        markFormats(tableCount);
        if (stagedBankFormat.exists() && !stagedBankFormat.delete()) throw new IOException("Cannot retire staged ledger format.");
        if (!pending.delete()) throw new IOException("Cannot finish ledger commit.");
    }

    private int requiredTableCount(boolean recovering) {
        if (linksFormat.exists() || new File(directory, "links.txt").exists()
            || (recovering && new File(directory, "links.txt.tmp").exists())) return LINKS_TABLE_COUNT;
        if (savedFormat.exists() || new File(directory, "savedbills.txt").exists()
            || (recovering && new File(directory, "savedbills.txt.tmp").exists())) return SAVED_TABLE_COUNT;
        if (billFormat.exists()) return BILL_TABLE_COUNT;
        for (int i = BANK_TABLE_COUNT; i < BILL_TABLE_COUNT; i++) {
            if (new File(directory, FILES[i]).exists() || (recovering && new File(directory, FILES[i] + ".tmp").exists())) {
                return BILL_TABLE_COUNT;
            }
        }
        if (bankFormat.exists() || (recovering && stagedBankFormat.exists())) return BANK_TABLE_COUNT;
        for (int i = LEGACY_TABLE_COUNT; i < BANK_TABLE_COUNT; i++) {
            if (new File(directory, FILES[i]).exists() || (recovering && new File(directory, FILES[i] + ".tmp").exists())) {
                return BANK_TABLE_COUNT;
            }
        }
        return LEGACY_TABLE_COUNT;
    }

    private void markFormats(int tableCount) throws IOException {
        if (tableCount >= BANK_TABLE_COUNT && !bankFormat.isFile() && !bankFormat.createNewFile())
            throw new IOException("Cannot mark ledger format: " + bankFormat);
        if (tableCount >= BILL_TABLE_COUNT && !billFormat.isFile() && !billFormat.createNewFile())
            throw new IOException("Cannot mark bill storage: " + billFormat);
        if (tableCount >= SAVED_TABLE_COUNT && !savedFormat.isFile() && !savedFormat.createNewFile())
            throw new IOException("Cannot mark saved bill storage: " + savedFormat);
        if (tableCount == LINKS_TABLE_COUNT && !linksFormat.isFile() && !linksFormat.createNewFile())
            throw new IOException("Cannot mark provider link storage: " + linksFormat);
    }

    public String status(LedgerState state, String loadError) {
        return "{\"directory\":" + quote(directory.getPath())
            + ",\"accountsPath\":" + quote(new File(directory, FILES[0]).getPath())
            + ",\"transactionsPath\":" + quote(new File(directory, FILES[1]).getPath())
            + ",\"budgetsPath\":" + quote(new File(directory, FILES[2]).getPath())
            + ",\"loansPath\":" + quote(new File(directory, FILES[3]).getPath())
            + ",\"payeesPath\":" + quote(new File(directory, FILES[4]).getPath())
            + ",\"savedBillsPath\":" + quote(new File(directory, FILES[7]).getPath())
            + ",\"accounts\":" + state.accounts.size() + ",\"transactions\":" + state.transactions.size()
            + ",\"budgets\":" + state.budgets.size() + ",\"loans\":" + state.loans.size() + ",\"payees\":" + state.payees.size()
            + ",\"savedBills\":" + state.savedBills.size()
            + ",\"links\":" + state.links.size() + ",\"linksPath\":" + quote(new File(directory, FILES[8]).getPath())
            + ",\"bills\":" + state.bills.size() + ",\"billsPath\":" + quote(new File(directory, FILES[5]).getPath())
            + ",\"billPayments\":" + state.billLinks.size() + ",\"billPaymentsPath\":" + quote(new File(directory, FILES[6]).getPath())
            + ",\"lastLoad\":" + quote(lastLoad) + ",\"lastSave\":" + quote(lastSave)
            + ",\"lastSaveError\":" + quote(lastSaveError) + ",\"lastLoadError\":" + quote(loadError) + "}";
    }
}
