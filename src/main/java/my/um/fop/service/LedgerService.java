package my.um.fop.service;

import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.YearMonth;
import java.util.Locale;
import java.util.UUID;
import my.um.fop.exception.BudgetLimitExceededException;
import my.um.fop.exception.CorruptedDataFileException;
import my.um.fop.connector.BankConnector;
import my.um.fop.connector.ConnectorAccount;
import my.um.fop.connector.ConnectorDirectory;
import my.um.fop.connector.FeedEntry;
import my.um.fop.exception.FinanceException;
import my.um.fop.model.Account;
import my.um.fop.model.Budget;
import my.um.fop.model.Bill;
import my.um.fop.model.FinanceFields;
import my.um.fop.model.Loan;
import my.um.fop.model.Payee;
import my.um.fop.model.ProviderLink;
import my.um.fop.model.SavedBill;
import my.um.fop.model.Transaction;
import my.um.fop.repository.LedgerState;
import my.um.fop.repository.LedgerStore;
import my.um.fop.util.FinanceInput;
import static my.um.fop.util.Json.quote;

/** Shared by the MCP callbacks and browser. Each mutation publishes a complete, persisted snapshot. */
public final class LedgerService {
    private static final String LOAN_DISBURSEMENT = "Loan Disbursement";
    private static final String LOAN_REPAYMENT = "Loan Repayment";
    private static final String SAVINGS_INTEREST = "Savings Interest";
    private static final BigDecimal SAVINGS_RATE_PCT = new BigDecimal("2.50");
    private final LedgerStore store;
    private volatile LedgerState state = new LedgerState();
    private Exception loadError;
    private AssistantService assistant;
    private DemoTemplateService personas;
    private DemoDirectorService director;
    private final File ownDataDirectory;
    private String activePersonaId;
    /** True only while the Director commits an event, so its commits never tick user beats. */
    private boolean directorCommitting;

    public LedgerService(File directory) throws IOException {
        store = new LedgerStore(directory);
        ownDataDirectory = directory;
        personas = new DemoTemplateService(new File(directory, "personas"));
        try { reload(); } catch (CorruptedDataFileException ex) { System.err.println(ex.getMessage()); }
    }

    public synchronized String reload() throws IOException {
        try {
            state = store.load();
            loadError = null;
            return status();
        } catch (CorruptedDataFileException | IOException ex) {
            loadError = ex;
            throw ex;
        }
    }

    // ---------- persona demo switching ----------

    /** Persona catalogue for the GUI cards; includes which persona (if any) is active. */
    public synchronized String listPersonas() {
        return "{\"active\":" + (activePersonaId == null ? "null" : quote(activePersonaId))
            + ",\"ownDirectory\":" + quote(ownDataDirectory.getPath()) + "," + personas.listPersonas().substring(1);
    }

    /**
     * Activates a persona demo: materialises the persona's isolated data directory only when it
     * is missing or when its .anchor month differs from the current month (demo work is kept
     * within a month; a month change re-shifts the template dates so budgets and the budget
     * buster always land in the live month), swaps the ledger's data directory to it and
     * reloads state. The operator's own data files are never read or written while a persona is
     * active.
     */
    public synchronized String activatePersona(String personaId) throws IOException {
        if (!DemoTemplateService.isKnown(personaId)) {
            throw new my.um.fop.exception.FinanceException(404, "Unknown persona: " + personaId);
        }
        if (activePersonaId != null && !activePersonaId.equals(personaId)) persistOwnFeedState();
        personas.ensureMaterialised(personaId);
        store.retarget(personas.directoryFor(personaId));
        activePersonaId = personaId;
        if (assistant != null) assistant.retarget(personas.directoryFor(personaId));
        try {
            state = store.load();
            loadError = null;
        } catch (CorruptedDataFileException ex) {
            loadError = ex;
        }
        if (director != null) director.personaChanged(personaId, false);
        return listPersonas();
    }

    /**
     * True when a persona is active but its materialised .anchor month no longer equals the
     * current month (the server crossed a month boundary while the persona stayed loaded), so
     * the demo must be re-activated to re-shift its fixture dates. Returns false when no
     * persona is active or the anchor is still current.
     */
    public synchronized boolean activePersonaMonthStale() {
        if (activePersonaId == null) return false;
        return personas.isStale(activePersonaId);
    }

    /** Returns to the operator's own data directory and reloads it. */
    public synchronized String activateOwnData() throws IOException {
        if (activePersonaId != null) persistOwnFeedState();
        if (director != null) director.personaChanged(null, false);
        store.retarget(ownDataDirectory);
        activePersonaId = null;
        if (assistant != null) assistant.retarget(ownDataDirectory);
        reload();
        return listPersonas();
    }

    /**
     * Resets one persona back to its factory template. When that persona is active it is
     * reactivated immediately so the GUI reflects the reset without extra clicks.
     */
    public synchronized String resetPersona(String personaId) throws IOException {
        if (!DemoTemplateService.isKnown(personaId)) {
            throw new my.um.fop.exception.FinanceException(404, "Unknown persona: " + personaId);
        }
        personas.rebuild(personaId);
        if (personaId.equals(activePersonaId)) {
            store.retarget(personas.directoryFor(personaId));
            try {
                state = store.load();
                loadError = null;
            } catch (CorruptedDataFileException ex) {
                loadError = ex;
            }
            if (assistant != null) assistant.retarget(personas.directoryFor(personaId));
            if (director != null) director.personaChanged(personaId, true);
        }
        return listPersonas();
    }

    /** Director Mode engine; attached after construction to avoid a constructor cycle. */
    public void attachDirector(DemoDirectorService directorService) {
        this.director = directorService;
    }

    public DemoDirectorService director() { return director; }

    /**
     * Commits one director event through the normal createTransaction path so validation,
     * budget enforcement, assistant alerts and persistence behave exactly like user input.
     */
    public synchronized String directorCommit(FinanceInput fields) throws IOException {
        directorCommitting = true;
        try {
            return edit("createTransaction", null, fields);
        } finally {
            directorCommitting = false;
        }
    }

    /**
     * Commits one director banking event (DuitNow transfer or bill payment) through the real
     * ledger paths, so validation, budget enforcement, alerts and persistence behave exactly
     * like user input. Only the two supported operations are accepted.
     */
    public synchronized String directorBanking(String operation, FinanceInput fields) throws IOException {
        if (!"duitNowTransfer".equals(operation) && !"payBill".equals(operation)) {
            throw new IllegalArgumentException("Unsupported director banking operation.");
        }
        directorCommitting = true;
        try {
            return edit(operation, null, fields);
        } finally {
            directorCommitting = false;
        }
    }

    /** Persists the assistant feed before leaving a persona directory so no alerts are lost. */
    private void persistOwnFeedState() {
        // The assistant writes through persist() on every mutation, so the feed is already
        // durable; nothing to flush here. Kept as the single seam for future feed moves.
    }

    /** Read-only view for services that compute from the committed ledger. */
    public LedgerState snapshot() { return state; }

    /** Attached after construction to avoid a constructor cycle; alerts then flow from every mutation. */
    public void attachAssistant(AssistantService assistantService) {
        assistant = assistantService;
    }

    /** Total committed spending for one (category, month) before a draft is committed. */
    private static BigDecimal categoryMonthSpend(LedgerState snapshot, String category, YearMonth month) {
        BigDecimal total = new BigDecimal("0.00");
        for (int i = 0; i < snapshot.transactions.size(); i++) {
            Transaction tx = snapshot.transactions.at(i);
            if (tx.isExpense() && tx.category.equalsIgnoreCase(category) && YearMonth.from(tx.date).equals(month)) {
                total = total.add(tx.amount);
            }
        }
        return total;
    }

    public synchronized String status() { return store.status(state, loadError == null ? null : loadError.getMessage()); }

    private void ready() throws IOException {
        if (store.needsRecovery()) reload();
        if (loadError instanceof IOException io) throw io;
        if (loadError != null) throw new CorruptedDataFileException(loadError.getMessage());
    }

    public synchronized String list(String table) throws IOException {
        ready();
        return switch (table) {
            case "accounts" -> state.accounts.toJson();
            case "budgets" -> state.budgets.toJson();
            case "loans" -> state.loans.toJson();
            case "payees" -> state.payees.toJson();
            case "savedBills" -> state.savedBills.toJson();
            case "summary" -> new AnalyticsService(state).summary();
            case "bills" -> new BillSchedule(state).json(YearMonth.from(BillSchedule.today()));
            default -> throw new IllegalArgumentException("Unknown financial table.");
        };
    }

    public synchronized String find(String table, String id) throws IOException {
        ready();
        return switch (table) {
            case "accounts" -> state.accounts.require(id).toJson();
            case "transactions" -> state.transactions.require(id).toJson();
            case "loans" -> state.loans.require(id).toJson();
            case "payees" -> state.payees.require(id).toJson();
            case "savedBills" -> state.savedBills.require(id).toJson();
            default -> throw new IllegalArgumentException("Unknown financial table.");
        };
    }

    /** Every provider and its link rows, in connector-directory order (13 connectors). */
    public synchronized String providers() throws IOException {
        ready();
        return providersJson(state);
    }

    /** Copies of every account (balances cannot be changed through them), in file order. */
    public synchronized Account[] accountList() throws IOException {
        ready();
        Account[] copy = new Account[state.accounts.size()];
        for (int i = 0; i < copy.length; i++) {
            Account a = state.accounts.at(i);
            copy[i] = Account.restore(a.getRecordType(), a.id, a.name, a.balance().toPlainString(), a.extraField);
        }
        return copy;
    }

    /** Snapshots of every loan, in file order. */
    public synchronized Loan[] loanList() throws IOException {
        ready();
        Loan[] copy = new Loan[state.loans.size()];
        for (int i = 0; i < copy.length; i++) copy[i] = state.loans.at(i).snapshot();
        return copy;
    }

    /** Every payee, in file order (payees are immutable). */
    public synchronized Payee[] payeeList() throws IOException {
        ready();
        Payee[] copy = new Payee[state.payees.size()];
        for (int i = 0; i < copy.length; i++) copy[i] = state.payees.at(i);
        return copy;
    }

    /** Every budget, in file order (budgets are immutable). */
    public synchronized Budget[] budgetList() throws IOException {
        ready();
        Budget[] copy = new Budget[state.budgets.size()];
        for (int i = 0; i < copy.length; i++) copy[i] = state.budgets.at(i);
        return copy;
    }

    /** Filtered and sorted transactions as a new array; null or blank filters mean "no filter". */
    public synchronized Transaction[] transactionList(String account, String category, String type, String query,
                                                      String sortBy, String order) throws IOException {
        ready();
        return filterAndSort(account == null ? "" : account, category == null ? "" : category, type == null ? "" : type,
            query == null ? "" : query, sortBy == null ? "" : sortBy, order == null ? "" : order, "");
    }

    /** Month statement for one account, also written to data/reports as a text report. */
    public synchronized String statement(String accountId, String month) throws IOException {
        ready();
        Account account = state.accounts.require(accountId);
        String period = FinanceFields.required(month, "month");
        if (!period.matches("[0-9]{4}-(0[1-9]|1[0-2])")) throw new IllegalArgumentException("Month must be YYYY-MM.");
        Transaction[] lines = new Transaction[state.transactions.size()];
        int count = 0;
        for (int i = 0; i < state.transactions.size(); i++) {
            Transaction tx = state.transactions.at(i);
            if (tx.accountId.equals(account.id) || account.id.equals(tx.targetAccountId())) {
                if (tx.date.toString().startsWith(period)) lines[count++] = tx;
            }
        }
        for (int i = 1; i < count; i++) { // insertion sort by date ascending
            Transaction next = lines[i];
            int j = i;
            while (j > 0 && lines[j - 1].date.compareTo(next.date) > 0) {
                lines[j] = lines[j - 1];
                j--;
            }
            lines[j] = next;
        }
        BigDecimal totalIn = new BigDecimal("0.00");
        BigDecimal totalOut = new BigDecimal("0.00");
        for (int i = 0; i < count; i++) {
            Transaction tx = lines[i];
            boolean incoming = tx.isIncome() || (tx.targetAccountId() != null && account.id.equals(tx.targetAccountId()));
            if (incoming) totalIn = totalIn.add(tx.amount);
            else totalOut = totalOut.add(tx.amount).add(tx.calculateFee());
        }
        LocalDate lastDay = YearMonth.parse(period).atEndOfMonth();
        BigDecimal closing = account.balance();
        for (int i = 0; i < state.transactions.size(); i++) {
            Transaction tx = state.transactions.at(i);
            if ((tx.accountId.equals(account.id) || account.id.equals(tx.targetAccountId())) && tx.date.isAfter(lastDay)) {
                closing = closing.subtract(effectOn(tx, account.id));
            }
        }
        BigDecimal opening = closing;
        for (int i = 0; i < count; i++) opening = opening.subtract(effectOn(lines[i], account.id));
        File reports = new File(store.directory(), "reports");
        if (!reports.isDirectory() && !reports.mkdirs()) throw new IOException("Cannot create " + reports);
        File report = new File(reports, "statement_" + statementAccountKey(account.id) + "_" + period + ".txt");
        String text = buildReport(account, period, lines, count, totalIn, totalOut, opening, closing);
        try (java.io.FileOutputStream stream = new java.io.FileOutputStream(report);
             java.io.OutputStreamWriter out = new java.io.OutputStreamWriter(stream, StandardCharsets.UTF_8)) {
            out.write(text);
        }
        StringBuilder json = new StringBuilder("{\"accountId\":").append(quote(account.id))
            .append(",\"month\":").append(quote(period)).append(",\"count\":").append(count)
            .append(",\"totalIn\":").append(quote(totalIn.toPlainString()))
            .append(",\"totalOut\":").append(quote(totalOut.toPlainString()))
            .append(",\"openingBalance\":").append(quote(opening.toPlainString()))
            .append(",\"closingBalance\":").append(quote(closing.toPlainString()))
            .append(",\"currentBalance\":").append(quote(account.balance().toPlainString()))
            .append(",\"reportFile\":").append(quote(report.getPath())).append(",\"transactions\":[");
        for (int i = 0; i < count; i++) {
            if (i > 0) json.append(',');
            json.append(lines[i].toJson());
        }
        return json.append("]}").toString();
    }

    private static String statementAccountKey(String accountId) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(accountId.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte value : digest) {
                hex.append(Character.forDigit((value & 0xff) >>> 4, 16));
                hex.append(Character.forDigit(value & 0xf, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("Java must support SHA-256.", ex);
        }
    }

    private static String buildReport(Account account, String month, Transaction[] lines, int count,
                                      BigDecimal totalIn, BigDecimal totalOut, BigDecimal opening, BigDecimal closing) {
        StringBuilder text = new StringBuilder();
        text.append("FOP Account Statement\r\n\r\n");
        text.append("Account:  ").append(account.id).append(" (").append(account.getRecordType()).append(")\r\n");
        text.append("Holder:   ").append(account.name).append("\r\n");
        text.append("Month:    ").append(month).append("\r\n");
        text.append("\r\nDate        Type       Amount      Description\r\n");
        for (int i = 0; i < count; i++) {
            Transaction tx = lines[i];
            text.append(String.format(Locale.ROOT, "%-11s %-10s %-11s %s\r\n",
                tx.date, tx.getRecordType(), tx.amount.toPlainString(), tx.description.isEmpty() ? tx.category : tx.description));
        }
        text.append("\r\nTotal in:   ").append(totalIn.toPlainString()).append(" MYR\r\n");
        text.append("Total out:  ").append(totalOut.toPlainString()).append(" MYR\r\n");
        text.append("Opening:    ").append(opening.toPlainString()).append(" MYR\r\n");
        text.append("Closing:    ").append(closing.toPlainString()).append(" MYR\r\n");
        return text.toString();
    }

    /** Signed effect of one transaction on the given account's balance. */
    private static BigDecimal effectOn(Transaction tx, String accountId) {
        if (accountId.equals(tx.targetAccountId())) return tx.amount;
        if (!accountId.equals(tx.accountId)) return BigDecimal.ZERO;
        if (tx.isIncome()) return tx.amount;
        return tx.amount.add(tx.calculateFee()).negate();
    }

    public synchronized String transactions(String account, String category, String type, String query, String sortBy, String order)
            throws IOException {
        return transactions(account, category, type, query, sortBy, order, "");
    }

    public synchronized String summary(String month) throws IOException {
        ready();
        return new AnalyticsService(state).summary(month);
    }

    public synchronized String transactions(String account, String category, String type, String query, String sortBy, String order, String month)
            throws IOException {
        ready();
        if (!month.isEmpty()) YearMonth.parse(month);
        Transaction[] sorted = filterAndSort(account, category, type, query, sortBy, order, month);
        int count = sorted.length;
        AnalyticsService analytics = new AnalyticsService(state);
        StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < count; i++) {
            if (i > 0) json.append(',');
            json.append(sorted[i].toJson(analytics.flagged(sorted[i])));
        }
        return json.append(']').toString();
    }

    /** Filters and insertion-sorts the ledger's transactions into a new exact-size array. Caller holds the lock and has called ready(). */
    private Transaction[] filterAndSort(String account, String category, String type, String query, String sortBy, String order, String month) {
        if (!sortBy.isEmpty() && !sortBy.equals("amount") && !sortBy.equals("date")) throw new IllegalArgumentException("Invalid sortBy.");
        if (!order.isEmpty() && !order.equals("asc") && !order.equals("desc")) throw new IllegalArgumentException("Invalid order.");
        Transaction[] matched = new Transaction[state.transactions.size()];
        int count = 0;
        String needle = query.toLowerCase(Locale.ROOT);
        for (int i = 0; i < state.transactions.size(); i++) {
            Transaction tx = state.transactions.at(i);
            if (!month.isEmpty() && !YearMonth.from(tx.date).toString().equals(month)) continue;
            if (!account.isEmpty() && !account.equals(tx.accountId) && !account.equals(tx.targetAccountId())) continue;
            if (!category.isEmpty() && !category.equalsIgnoreCase(tx.category)) continue;
            if (!type.isEmpty() && !type.equalsIgnoreCase(tx.getRecordType())) continue;
            String searchable = String.join(" ", tx.id, tx.accountId, tx.getCategorySummary(), tx.description, tx.extraField);
            if (!searchable.toLowerCase(Locale.ROOT).contains(needle)) continue;
            matched[count++] = tx;
        }
        Transaction[] sorted = new Transaction[count];
        for (int i = 0; i < count; i++) {
            Transaction next = matched[i];
            int j = i;
            while (j > 0) {
                int cmp = "amount".equals(sortBy) ? sorted[j - 1].amount.compareTo(next.amount) : sorted[j - 1].date.compareTo(next.date);
                // Ties keep entry order when ascending and reverse it when descending, so desc is the exact reverse of asc.
                if ("asc".equals(order) ? cmp <= 0 : cmp > 0) break;
                sorted[j] = sorted[j - 1];
                j--;
            }
            sorted[j] = next;
        }
        return sorted;
    }

    public synchronized String edit(String operation, String id, FinanceInput fields) throws IOException {
        try {
            return editInner(operation, id, fields);
        } catch (BudgetLimitExceededException ex) {
            // Budget.java:24-30 also throws this for an invalid limit/threshold: not a 422 demo beat.
            if (!"createBudget".equals(operation) && !"updateBudget".equals(operation)) noteBeat("budget_blocked");
            throw ex;
        }
    }

    private String editInner(String operation, String id, FinanceInput fields) throws IOException {
        ready();
        LedgerState draft = state.copy();
        // Pre-mutation category spend for alert transitions; computed from the committed state.
        BigDecimal alertBefore = BigDecimal.ZERO;
        Transaction alertTx = null;
        boolean beatExpense = false;
        boolean beatOverride = false;
        boolean beatDuitNow = false;
        String result;
        switch (operation) {
            case "createBill", "updateBill" -> {
                boolean monthly = switch (FinanceFields.required(fields.get("recurrence"), "recurrence")) {
                    case "MONTHLY" -> true;
                    case "ONCE" -> false;
                    default -> throw new IllegalArgumentException("Choose one-time or monthly recurrence.");
                };
                Bill existing = id == null ? null : draft.bills.require(id);
                Bill bill = Bill.create(id == null ? idOrNew(null) : id, fields.get("name"), monthly,
                    fields.get("amount"), fields.get("dueDate"));
                if (existing != null && new BillSchedule(draft).hasPayments(existing.id)) {
                    if (bill.amount.compareTo(existing.amount) != 0 || bill.monthly != existing.monthly
                            || !bill.dueDate.equals(existing.dueDate)) {
                        throw new FinanceException(409, "This bill already has payments, so its amount, first due date and "
                            + "recurrence cannot change. Delete it and schedule a new bill instead.");
                    }
                    // Rename only: keep every stored schedule field, including scheduledDay and lastMonth.
                    bill = new Bill(existing.id, bill.name, existing.monthly, existing.amount.toPlainString(),
                        existing.dueDate.toString(), existing.scheduledDay,
                        existing.lastMonth == null ? null : existing.lastMonth.toString());
                }
                if (bill.dueDate.isBefore(BillSchedule.today()) && (existing == null
                        || !bill.dueDate.equals(existing.dueDate) || (monthly && !existing.monthly))) {
                    throw new IllegalArgumentException("First due date must be today or later for a new or rescheduled bill.");
                }
                if (id == null) draft.bills.add(bill);
                else draft.bills.replace(draft.bills.indexOf(id), bill);
                result = bill.toJson();
            }
            case "deleteBill" -> {
                draft.bills.remove(id);
                new BillSchedule(draft).unlinkPayments(id, null);
                result = deleted(id);
            }
            case "createAccount" -> {
                Account a = Account.create(fields.get("type"), fields.get("id"), fields.get("name"), fields.get("balance"), fields.get("extraField"));
                draft.addAccount(a);
                result = a.toJson();
            }
            case "deleteAccount" -> {
                int li = draft.links.indexOf(id);
                if (li >= 0 && draft.links.at(li).connected()) {
                    throw new FinanceException(409, "Account " + id + " is linked to "
                        + ConnectorDirectory.require(draft.links.at(li).provider).label() + ". Disconnect it first.");
                }
                draft.accounts.require(id);
                for (int i = 0; i < draft.loans.size(); i++) {
                    Loan loan = draft.loans.at(i);
                    if (id.equals(loan.accountId) && (loan.isPending() || loan.isActive())) {
                        throw new FinanceException(409, "Account is used by an open loan.");
                    }
                }
                for (int i = 0; i < draft.transactions.size(); i++) {
                    Transaction tx = draft.transactions.at(i);
                    if (id.equals(tx.accountId) || id.equals(tx.targetAccountId())) throw new FinanceException(409, "Account is used by a transaction.");
                }
                if (li >= 0) draft.links.remove(id);
                draft.accounts.remove(id);
                result = deleted(id);
            }
            case "createTransaction" -> {
                String type = fields.get("type");
                boolean transfer = "TRANSFER".equals(type);
                String category = fields.get("category");
                if (transfer && category == null) category = "Transfer";
                if (category != null && (category.trim().equalsIgnoreCase(LOAN_DISBURSEMENT) || category.trim().equalsIgnoreCase(LOAN_REPAYMENT)
                        || category.trim().equalsIgnoreCase(SAVINGS_INTEREST))) {
                    throw new IllegalArgumentException("Category " + category + " is reserved for bank operations.");
                }
                Transaction tx = Transaction.create(type, idOrNew(fields.get("id")), draft.accounts.require(fields.get("accountId")),
                    category, fields.get("amount"), fields.get("date"), fields.get("description"),
                    false, transfer ? FinanceFields.id(fields.get("targetAccountId")) : fields.get("extraField"));
                if (tx.isExpense()) {
                    alertTx = tx;
                    alertBefore = categoryMonthSpend(state, tx.category, YearMonth.from(tx.date));
                    beatExpense = true;
                }
                beatOverride = post(draft, tx, fields.allowOverBudget());
                result = tx.toJson(new AnalyticsService(draft).flagged(tx));
            }
            case "deleteTransaction" -> {
                Transaction tx = draft.transactions.require(id);
                if (draft.loans.indexOf(tx.extraField) >= 0 &&
                        ((tx.isIncome() && LOAN_DISBURSEMENT.equals(tx.category)) ||
                         (tx.isExpense() && LOAN_REPAYMENT.equals(tx.category)))) {
                    throw new FinanceException(409, "Loan disbursements and repayments cannot be deleted.");
                }
                tx.reverseFromAccount(draft.accounts.require(tx.accountId), destination(draft, tx));
                draft.transactions.remove(id);
                new BillSchedule(draft).unlinkPayments(null, id);
                result = deleted(id);
            }
            case "sync" -> {
                Account account = draft.accounts.require(fields.get("accountId"));
                // Stable per-account feed IDs make repeated imports safe across JVM restarts.
                String feedId = UUID.nameUUIDFromBytes(("duitnow-demo-v1:" + account.id).getBytes(StandardCharsets.UTF_8)).toString();
                if (draft.transactions.indexOf(feedId) >= 0) {
                    Transaction existing = draft.transactions.require(feedId);
                    if (!existing.accountId.equals(account.id) || !"DuitNow demo feed".equals(existing.extraField))
                        throw new FinanceException(409, "Feed transaction ID is already in use.");
                    return "{\"imported\":0,\"transactionId\":" + quote(feedId) + "}";
                }
                Transaction sample = Transaction.create("INCOME", feedId, account, "Allowance", "25.00", "2026-11-01",
                    "Mock DuitNow student allowance", false, "DuitNow demo feed");
                post(draft, sample, false);
                result = "{\"imported\":1,\"transaction\":" + sample.toJson() + "}";
            }
            case "createBudget", "updateBudget" -> {
                boolean update = operation.equals("updateBudget");
                Budget b = new Budget(update ? id : idOrNew(fields.get("id")), fields.get("category"),
                    fields.get("monthlyLimit"), fields.get("alertThresholdPct"), fields.get("month"));
                draft.putBudget(b, update);
                result = b.toJson();
            }
            case "deleteBudget" -> {
                draft.budgets.remove(id);
                result = deleted(id);
            }
            case "deposit", "withdraw" -> {
                String bodyAccount = fields.get("accountId");
                if (bodyAccount != null && !bodyAccount.equals(id)) {
                    throw new IllegalArgumentException("accountId in the body must match the URL.");
                }
                Account account = draft.accounts.require(id);
                String category = "deposit".equals(operation) ? "Cash Deposit" : "Cash Withdrawal";
                Transaction tx = Transaction.create("deposit".equals(operation) ? "INCOME" : "EXPENSE", idOrNew(fields.get("id")), account, category,
                    fields.get("amount"), dateOrToday(fields.get("date")),
                    fields.get("description") == null ? category : fields.get("description"), false, null);
                if (tx.isExpense()) {
                    alertTx = tx;
                    alertBefore = categoryMonthSpend(state, tx.category, YearMonth.from(tx.date));
                }
                beatOverride = post(draft, tx, "withdraw".equals(operation) && fields.allowOverBudget());
                result = pair(tx, account);
            }
            case "monthlyInterest" -> {
                String month = FinanceFields.required(fields.get("month"), "month");
                if (!month.matches("[0-9]{4}-(0[1-9]|1[0-2])")) throw new IllegalArgumentException("Month must be YYYY-MM.");
                if (YearMonth.parse(month).isAfter(YearMonth.now())) throw new IllegalArgumentException("Interest cannot be credited for a future month.");
                String creditDate = YearMonth.parse(month).atEndOfMonth().toString();
                StringBuilder credited = new StringBuilder();
                int creditedCount = 0;
                for (int i = 0; i < draft.accounts.size(); i++) {
                    Account account = draft.accounts.at(i);
                    if (!"SAVINGS".equals(account.getRecordType()) || account.balance().signum() <= 0) continue;
                    BigDecimal interest = account.balance().multiply(SAVINGS_RATE_PCT)
                        .divide(new BigDecimal("1200"), 2, RoundingMode.HALF_UP);
                    if (interest.signum() <= 0) continue;
                    String txId = "INT-" + account.id + "-" + month;
                    if (draft.transactions.indexOf(txId) >= 0) {
                        if (SAVINGS_INTEREST.equals(draft.transactions.require(txId).category)) continue;
                        throw new FinanceException(409, "Transaction ID " + txId + " is already used by another transaction.");
                    }
                    Transaction tx = Transaction.create("INCOME", FinanceFields.id(txId), account, SAVINGS_INTEREST,
                        interest.toPlainString(), creditDate, "Monthly savings interest " + month, false, null);
                    post(draft, tx, false);
                    if (creditedCount > 0) credited.append(',');
                    credited.append(tx.toJson());
                    creditedCount++;
                }
                result = "{\"month\":" + quote(month) + ",\"credited\":" + creditedCount + ",\"transactions\":[" + credited + "]}";
            }
            case "payBill" -> {
                String scheduledBillId = fields.get("scheduledBillId");
                String scheduledDueDate = fields.get("scheduledDueDate");
                boolean scheduled = scheduledBillId != null || scheduledDueDate != null;
                String description;
                String reference = "";
                if (scheduled) {
                    description = draft.bills.require(FinanceFields.id(scheduledBillId)).name;
                    reference = description;
                    scheduledDueDate = FinanceFields.required(scheduledDueDate, "scheduledDueDate");
                } else {
                    String savedBillId = fields.get("savedBillId");
                    String billerCode;
                    String accountNo;
                    if (savedBillId != null && !savedBillId.isBlank()) {
                        SavedBill saved = draft.savedBills.require(FinanceFields.id(savedBillId));
                        billerCode = saved.biller;
                        accountNo = saved.accountNo;
                    } else {
                        billerCode = BillerDirectory.code(fields.get("biller"));
                        accountNo = BillerDirectory.validateAccount(billerCode,
                            FinanceFields.required(fields.get("billAccountNo"), "billAccountNo"));
                    }
                    description = billerCode + " bill";
                    reference = BillerDirectory.label(billerCode) + " · " + accountNo;
                }
                String paymentDate = fields.get("date");
                Account account = draft.accounts.require(fields.get("accountId"));
                Transaction tx = Transaction.create("EXPENSE", idOrNew(fields.get("id")), account, "Bills", fields.get("amount"),
                    paymentDate == null ? BillSchedule.today().toString() : paymentDate, description, false, reference);
                alertTx = tx;
                alertBefore = categoryMonthSpend(state, tx.category, YearMonth.from(tx.date));
                beatOverride = post(draft, tx, fields.allowOverBudget());
                if (scheduled) {
                    new BillSchedule(draft).linkPayment(scheduledBillId.trim(), scheduledDueDate, tx.id, tx.amount);
                }
                result = pair(tx, account);
            }
            case "addPayee" -> {
                // A4: stored payees get the same canonical digits and bank as one-off transfers.
                String storedType = proxyUppercase(fields.get("proxyType"));
                String storedDigits = DuitNowDirectory.normalize(storedType, fields.get("proxyValue"),
                    fields.get("bankName"));
                String storedBank = "ACCOUNT".equals(storedType)
                    ? DuitNowDirectory.canonicalBank(fields.get("bankName")) : "";
                Payee payee = new Payee(idOrNew(fields.get("id")), fields.get("name"), storedType,
                    storedDigits, storedBank);
                draft.addPayee(payee);
                result = payee.toJson();
            }
            case "deletePayee" -> {
                draft.payees.require(id);
                draft.payees.remove(id);
                result = deleted(id);
            }
            case "addSavedBill" -> {
                SavedBill bill = new SavedBill(idOrNew(fields.get("id")), fields.get("biller"),
                    fields.get("accountNo"), fields.get("nickname"));
                draft.addSavedBill(bill);
                result = bill.toJson();
            }
            case "deleteSavedBill" -> {
                draft.savedBills.require(id);
                draft.savedBills.remove(id);
                result = deleted(id);
            }
            case "duitNowTransfer" -> {
                String payeeId = fields.get("payeeId");
                Payee payee;
                if (payeeId != null && !payeeId.trim().isEmpty()) {
                    payee = draft.payees.require(payeeId.trim());
                } else {
                    // One-off recipient typed in the DuitNow flow: validated like a payee, never stored.
                    String type = proxyUppercase(fields.get("proxyType"));
                    String digits = DuitNowDirectory.normalize(type, fields.get("proxyValue"),
                        fields.get("bankName"));
                    String bank = "ACCOUNT".equals(type) ? DuitNowDirectory.canonicalBank(fields.get("bankName")) : "";
                    payee = new Payee("ONE-OFF", fields.get("recipientName"), type, digits, bank);
                }
                Account account = draft.accounts.require(fields.get("accountId"));
                String d = fields.get("description");
                String description = d == null || d.trim().isEmpty() ? "DuitNow to " + payee.name : d;
                String recipient = payee.name + " · " + proxyLabel(payee.proxyType) + " "
                    + DuitNowDirectory.display(payee.proxyType, payee.proxyValue)
                    + (payee.bankName.isEmpty() ? "" : " · " + payee.bankName);
                Transaction tx = Transaction.create("EXPENSE", idOrNew(fields.get("id")), account, "DuitNow Transfer", fields.get("amount"),
                    dateOrToday(fields.get("date")), description, false, recipient);
                alertTx = tx;
                alertBefore = categoryMonthSpend(state, tx.category, YearMonth.from(tx.date));
                beatDuitNow = true;
                beatOverride = post(draft, tx, fields.allowOverBudget());
                result = pair(tx, account, payee);
            }
            case "applyLoan" -> {
                Account account = draft.accounts.require(fields.get("accountId"));
                Loan loan = new Loan(idOrNew(fields.get("id")), account.id, fields.get("loanType"),
                    fields.get("principal"), fields.get("termMonths"));
                if (draft.loans.indexOf(loan.id) >= 0) throw new FinanceException(409, "Loan already exists: " + loan.id);
                BigDecimal pendingTotal = BigDecimal.ZERO;
                for (int i = 0; i < draft.loans.size(); i++) {
                    Loan other = draft.loans.at(i);
                    if (other.accountId.equals(account.id) && other.isPending()) pendingTotal = pendingTotal.add(other.principal);
                }
                account.validateCredit(pendingTotal.add(loan.principal));
                draft.loans.add(loan);
                result = loan.toJson();
            }
            case "approveLoan" -> {
                Loan loan = draft.loans.require(id);
                LocalDate today = LocalDate.now();
                loan.approve(today);
                Account account = draft.accounts.require(loan.accountId);
                Transaction tx = Transaction.create("INCOME", idOrNew(fields.get("id")), account, LOAN_DISBURSEMENT,
                    loan.principal.toPlainString(), today.toString(), "Loan disbursement " + loan.id, false, loan.id);
                post(draft, tx, false);
                result = loan.toJson();
            }
            case "rejectLoan" -> {
                Loan loan = draft.loans.require(id);
                loan.reject();
                result = loan.toJson();
            }
            case "payLoan" -> {
                Loan loan = draft.loans.require(id);
                if (!loan.isActive()) throw new FinanceException(422, "Loan is not ACTIVE: " + loan.id);
                String payerId = fields.get("accountId") == null ? loan.accountId : fields.get("accountId");
                Account account = draft.accounts.require(payerId);
                BigDecimal requested = FinanceFields.money(fields.get("amount"));
                BigDecimal pay = requested.compareTo(loan.outstanding) <= 0 ? requested : loan.outstanding;
                Transaction tx = Transaction.create("EXPENSE", idOrNew(fields.get("id")), account, LOAN_REPAYMENT, pay.toPlainString(),
                    dateOrToday(fields.get("date")), "Loan repayment " + loan.id, false, loan.id);
                post(draft, tx, true);
                loan.pay(pay);
                result = "{\"loan\":" + loan.toJson() + ",\"transaction\":" + tx.toJson() + ",\"paid\":" + quote(pay.toPlainString()) + "}";
            }
            case "linkProvider" -> {
                BankConnector c = ConnectorDirectory.require(id);
                for (int i = 0; i < draft.links.size(); i++) {
                    ProviderLink link = draft.links.at(i);
                    if (link.provider.equals(c.code()) && link.connected()) {
                        throw new FinanceException(409, c.label() + " is already connected.");
                    }
                }
                for (int k = 0; k < c.accounts().length; k++) {
                    ConnectorAccount a = c.accounts()[k];
                    int byRef = -1;
                    for (int j = 0; j < draft.links.size(); j++) {
                        ProviderLink l = draft.links.at(j);
                        if (l.provider.equals(c.code()) && l.remoteRef.equals(a.remoteRef)) { byRef = j; break; }
                    }
                    if (byRef >= 0) {
                        ProviderLink l = draft.links.at(byRef);
                        draft.links.replace(byRef, l.with(l.lastSynced, "CONNECTED", now()));
                        continue;
                    }
                    int idx = draft.links.indexOf(a.accountId);
                    if (idx >= 0) {
                        ProviderLink link = draft.links.at(idx);
                        if (!link.provider.equals(c.code()) || link.connected()) {
                            throw new FinanceException(409, "Account ID " + a.accountId
                                + " is already used by an account that is not linked to " + c.label() + ".");
                        }
                        draft.links.replace(idx, link.with(link.lastSynced, "CONNECTED", now()));
                    } else if (draft.accounts.indexOf(a.accountId) >= 0) {
                        throw new FinanceException(409, "Account ID " + a.accountId
                            + " is already used by an account that is not linked to " + c.label() + ".");
                    } else {
                        draft.addAccount(Account.create(a.type, a.accountId, a.name, a.openingBalance, a.extra));
                        draft.addLink(new ProviderLink(a.accountId, c.code(), a.remoteRef, now(), "", "CONNECTED"));
                    }
                }
                int n = syncConnector(draft, c);
                result = "{\"provider\":" + providerJson(draft, c) + ",\"imported\":" + n + "}";
            }
            case "syncProvider" -> {
                StringBuilder list = new StringBuilder();
                int total = 0;
                if (id != null) {
                    BankConnector c = ConnectorDirectory.require(id);
                    if (!isConnected(draft, c)) throw new FinanceException(409, c.label() + " is not connected.");
                    total = syncConnector(draft, c);
                    list.append(providerJson(draft, c));
                } else {
                    for (int i = 0; i < ConnectorDirectory.count(); i++) {
                        BankConnector c = ConnectorDirectory.at(i);
                        if (!isConnected(draft, c)) continue;
                        total += syncConnector(draft, c);
                        if (list.length() > 0) list.append(',');
                        list.append(providerJson(draft, c));
                    }
                }
                result = "{\"imported\":" + total + ",\"providers\":[" + list + "]}";
            }
            case "unlinkProvider" -> {
                BankConnector c = ConnectorDirectory.require(id);
                if (!isConnected(draft, c)) throw new FinanceException(409, c.label() + " is not connected.");
                for (int i = 0; i < draft.links.size(); i++) {
                    ProviderLink link = draft.links.at(i);
                    if (link.provider.equals(c.code()) && link.connected()) {
                        draft.links.replace(i, link.with(link.lastSynced, "DISCONNECTED", link.linkedAt));
                    }
                }
                result = "{\"provider\":" + providerJson(draft, c) + "}";
            }
            default -> throw new IllegalArgumentException("Unknown finance operation.");
        }
        store.save(draft);
        state = draft;
        // Checklist beats tick only for user-facing commits, never Director commits.
        if (!directorCommitting) {
            if (beatExpense) noteBeat("expense");
            if (beatOverride) noteBeat("budget_override");
            if (beatDuitNow) noteBeat("duitnow");
        }
        // Post-commit: evaluate assistant alerts against real before/after spending.
        // alertTx/alertBefore are set by the expense-producing cases above.
        if (assistant != null && alertTx != null) {
            try {
                assistant.evaluateMutation(alertTx, alertBefore, alertBefore.add(alertTx.amount));
            } catch (my.um.fop.exception.FinanceException ex) {
                System.err.println("Transaction saved, assistant update failed: " + ex.getMessage());
            }
        }
        return result;
    }

    private static String dateOrToday(String date) { return date == null ? LocalDate.now().toString() : date; }

    /** Canonical uppercase proxy type (MOBILE/NRIC/ACCOUNT). */
    private static String proxyUppercase(String type) {
        return type == null ? "" : type.trim().toUpperCase(Locale.ROOT);
    }

    /** Display name of a DuitNow proxy type. */
    private static String proxyLabel(String t) {
        return switch (t) {
            case "MOBILE" -> "Mobile";
            case "NRIC" -> "NRIC";
            default -> "Account";
        };
    }

    private static String now() { return Instant.now().truncatedTo(ChronoUnit.SECONDS).toString(); }

    /** The contract JSON for one provider and its link rows, in links-table order. */
    private static String providerJson(LedgerState s, BankConnector c) {
        boolean anyRow = false;
        boolean connected = false;
        String lastSynced = null;
        for (int i = 0; i < s.links.size(); i++) {
            ProviderLink link = s.links.at(i);
            if (!link.provider.equals(c.code())) continue;
            anyRow = true;
            if (link.connected()) {
                connected = true;
                if (!link.lastSynced.isEmpty() && (lastSynced == null || link.lastSynced.compareTo(lastSynced) > 0)) {
                    lastSynced = link.lastSynced;
                }
            }
        }
        StringBuilder accounts = new StringBuilder();
        for (int i = 0; i < s.links.size(); i++) {
            ProviderLink link = s.links.at(i);
            if (!link.provider.equals(c.code())) continue;
            if (accounts.length() > 0) accounts.append(',');
            accounts.append("{\"accountId\":").append(quote(link.accountId))
                .append(",\"name\":").append(quote(s.accounts.require(link.accountId).name))
                .append(",\"status\":").append(quote(link.status))
                .append(",\"lastSynced\":").append(link.lastSynced.isEmpty() ? "null" : quote(link.lastSynced))
                .append('}');
        }
        String status = anyRow ? (connected ? "CONNECTED" : "DISCONNECTED") : "NOT_CONNECTED";
        return "{\"code\":" + quote(c.code()) + ",\"label\":" + quote(c.label())
            + ",\"kind\":" + quote(c.kind()) + ",\"logo\":" + quote(c.logo())
            + ",\"status\":" + quote(status)
            + ",\"lastSynced\":" + (lastSynced == null ? "null" : quote(lastSynced))
            + ",\"accounts\":[" + accounts + "]}";
    }

    private static String providersJson(LedgerState s) {
        StringBuilder list = new StringBuilder();
        for (int i = 0; i < ConnectorDirectory.count(); i++) {
            if (list.length() > 0) list.append(',');
            list.append(providerJson(s, ConnectorDirectory.at(i)));
        }
        return "{\"providers\":[" + list + "]}";
    }

    private static boolean isConnected(LedgerState s, BankConnector c) {
        for (int i = 0; i < s.links.size(); i++) {
            ProviderLink link = s.links.at(i);
            if (link.provider.equals(c.code()) && link.connected()) return true;
        }
        return false;
    }

    /** Imports every unseen feed entry of one link into the draft ledger; the bank already recorded them. */
    private int importFeed(LedgerState draft, BankConnector c, ProviderLink link) {
        Account account = draft.accounts.require(link.accountId);
        int count = 0;
        FeedEntry[] entries = c.feed(link.remoteRef);
        for (int i = 0; i < entries.length; i++) {
            FeedEntry e = entries[i];
            String txId = UUID.nameUUIDFromBytes(("connector-v1:" + c.code() + ":" + link.remoteRef + ":" + e.ref)
                .getBytes(StandardCharsets.UTF_8)).toString();
            int existing = draft.transactions.indexOf(txId);
            if (existing >= 0) {
                if (!draft.transactions.at(existing).accountId.equals(account.id)) {
                    throw new FinanceException(409, "Feed transaction ID is already in use.");
                }
                continue;
            }
            Transaction tx = Transaction.create(e.type, txId, account, e.category, e.amount,
                BillSchedule.today().minusDays(e.daysAgo).toString(), e.description, false, c.label() + " feed");
            post(draft, tx, true);
            count++;
        }
        return count;
    }

    private int syncConnector(LedgerState draft, BankConnector c) {
        int count = 0;
        for (int i = 0; i < draft.links.size(); i++) {
            ProviderLink link = draft.links.at(i);
            if (!link.provider.equals(c.code()) || !link.connected()) continue;
            count += importFeed(draft, c, link);
            draft.links.replace(i, link.with(now(), "CONNECTED", link.linkedAt));
        }
        return count;
    }

    private static String pair(Transaction tx, Account account) {
        return "{\"transaction\":" + tx.toJson() + ",\"account\":" + account.toJson() + "}";
    }

    private static String pair(Transaction tx, Account account, Payee payee) {
        return "{\"transaction\":" + tx.toJson() + ",\"account\":" + account.toJson() + ",\"payee\":" + payee.toJson() + "}";
    }

    private static String idOrNew(String id) { return id == null ? UUID.randomUUID().toString() : FinanceFields.id(id); }
    private static String deleted(String id) { return "{\"deleted\":" + quote(id) + "}"; }
    private static Account destination(LedgerState draft, Transaction tx) {
        return tx.targetAccountId() == null ? null : draft.accounts.require(tx.targetAccountId());
    }

    private boolean post(LedgerState draft, Transaction tx, boolean override) {
        boolean over = tx.isExpense() && new AnalyticsService(draft).exceedsBudget(tx);
        if (over && !override) throw new BudgetLimitExceededException("Monthly limit exceeded for " + tx.category);
        draft.addTransaction(tx);
        tx.applyToAccount(draft.accounts.require(tx.accountId), destination(draft, tx));
        return over;
    }

    /** Ticks a director checklist beat when a demo persona is active. */
    private void noteBeat(String beat) {
        if (director != null && activePersonaId != null) director.markBeat(beat);
    }
}
