package my.um.fop.service;

import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.Locale;
import java.util.UUID;
import my.um.fop.exception.BudgetLimitExceededException;
import my.um.fop.exception.CorruptedDataFileException;
import my.um.fop.exception.FinanceException;
import my.um.fop.model.Account;
import my.um.fop.model.Bill;
import my.um.fop.model.BillPaymentLink;
import my.um.fop.model.Budget;
import my.um.fop.model.FinanceFields;
import my.um.fop.model.Loan;
import my.um.fop.model.Payee;
import my.um.fop.model.Transaction;
import my.um.fop.model.SavingsGoal;
import my.um.fop.repository.LedgerState;
import my.um.fop.repository.LedgerStore;
import my.um.fop.util.FinanceInput;
import my.um.fop.util.Json;
import static my.um.fop.util.Json.quote;

/** Shared by the MCP callbacks and browser. Each mutation publishes a complete, persisted snapshot. */
public final class LedgerService {
    private static final String LOAN_DISBURSEMENT = "Loan Disbursement";
    private static final String LOAN_REPAYMENT = "Loan Repayment";
    private static final String SAVINGS_INTEREST = "Savings Interest";
    private static final BigDecimal SAVINGS_RATE_PCT = new BigDecimal("2.50");
    private static final String REVIEWED_FEED_NOTE = "DuitNow/TNG reviewed feed";
    private static final ReviewedFeedFixture[] REVIEWED_FEED = {
        new ReviewedFeedFixture("allowance", "INCOME", "Allowance", "120.00",
            "Monthly student allowance via DuitNow"),
        new ReviewedFeedFixture("food", "EXPENSE", "Food", "12.80",
            "Lunch at a campus nasi lemak stall"),
        new ReviewedFeedFixture("transport", "EXPENSE", "Transport", "3.00",
            "Rapid KL LRT fare")
    };
    private final LedgerStore store;
    private volatile LedgerState state = new LedgerState();
    private Exception loadError;
    private AssistantService assistant;
    private DemoTemplateService personas;
    private DemoDirectorService director;
    private final File ownDataDirectory;
    private String activePersonaId;
    private volatile LocalDate todayOverride;

    private static final class ReviewedFeedFixture {
        final String key, type, category, amount, description;
        ReviewedFeedFixture(String key, String type, String category, String amount, String description) {
            this.key = key;
            this.type = type;
            this.category = category;
            this.amount = amount;
            this.description = description;
        }
    }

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
        return edit("createTransaction", null, fields);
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

    /** Test seam for deterministic Malaysian-date acceptance checks. */
    public void setTodayOverride(String iso) {
        todayOverride = iso == null || iso.trim().isEmpty() ? null : LocalDate.parse(iso.trim());
    }

    private LocalDate today() {
        LocalDate override = todayOverride;
        return override == null ? LocalDate.now(ZoneId.of("Asia/Kuala_Lumpur")) : override;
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
        return list(table, "");
    }

    /** Lists a table; the bills view accepts an optional YYYY-MM occurrence filter. */
    public synchronized String list(String table, String monthFilter) throws IOException {
        ready();
        return switch (table) {
            case "accounts" -> state.accounts.toJson();
            case "budgets" -> state.budgets.toJson();
            case "loans" -> state.loans.toJson();
            case "payees" -> state.payees.toJson();
            case "goals" -> state.goals.toJson();
            case "bills" -> new BillService(state, today()).billsJson(monthFilter == null ? "" : monthFilter);
            case "summary" -> new AnalyticsService(state).summary();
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
            default -> throw new IllegalArgumentException("Unknown financial table.");
        };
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
            .append(",\"reportFile\":").append(quote(report.getPath()))
            .append(",\"reportText\":").append(quote(text))
            .append(",\"reportCsv\":").append(quote(transactionCsv(lines, count))).append(",\"transactions\":[");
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

    public synchronized AnalyticsService.BudgetSnapshot budgetSnapshot(String budgetId, String month) throws IOException {
        ready();
        if (month == null || month.trim().isEmpty()) throw new IllegalArgumentException("A budget month is required.");
        return new AnalyticsService(state).budgetSnapshot(budgetId, month.trim());
    }

    /** Structured Java ledger values used by the Assistant's explicit budget review action. */
    public synchronized String budgetReview(String budgetId, String month) throws IOException {
        ready();
        if (month == null || month.trim().isEmpty()) throw new IllegalArgumentException("A budget month is required.");
        YearMonth selectedMonth = YearMonth.parse(month.trim());
        Budget budget = state.budgets.require(FinanceFields.required(budgetId, "budgetId"));
        if (!budget.month.equals(selectedMonth)) throw new FinanceException(404, "Budget is not available for " + selectedMonth + ".");
        AnalyticsService.BudgetSnapshot snapshot = new AnalyticsService(state).budgetSnapshot(budget.id, selectedMonth.toString());
        if (snapshot == null) throw new FinanceException(404, "Budget is no longer available for the selected month.");
        return "{\"id\":" + quote(budget.id) + ",\"category\":" + quote(snapshot.category)
            + ",\"month\":" + quote(snapshot.month) + ",\"monthlyLimit\":" + quote(snapshot.limit)
            + ",\"alertThresholdPct\":" + snapshot.thresholdPct + ",\"spent\":" + quote(snapshot.spent)
            + ",\"remaining\":" + quote(snapshot.remaining) + ",\"burnRatePct\":" + snapshot.burnRatePct
            + ",\"overBudget\":" + snapshot.overBudget + ",\"thresholdReached\":" + snapshot.thresholdReached + "}";
    }

    /** Proposes a new category limit from current spending without editing the ledger. */
    public synchronized String suggestBudget(String prompt) throws IOException {
        String query = prompt.toLowerCase(Locale.ROOT);
        if (!query.contains("budget") || !(query.contains("suggest") || query.contains("create")
            || query.contains("set up") || query.contains("propose"))) return null;
        ready();
        String words = " " + query.replaceAll("[^\\p{L}\\p{N} ]", " ") + " ";
        YearMonth month = YearMonth.from(today());
        String category = null;
        BigDecimal spent = BigDecimal.ZERO;
        boolean explicitlyNamed = false;
        for (int i = 0; i < state.transactions.size(); i++) {
            Transaction tx = state.transactions.at(i);
            if (!tx.isExpense() || !month.equals(YearMonth.from(tx.date))) continue;
            boolean named = words.contains(" " + tx.category.toLowerCase(Locale.ROOT) + " ");
            if (explicitlyNamed && !named) continue;
            BigDecimal categorySpend = categoryMonthSpend(state, tx.category, month);
            if (named && !explicitlyNamed || categorySpend.compareTo(spent) > 0) {
                category = tx.category;
                spent = categorySpend;
                explicitlyNamed = named;
            }
        }
        if (category == null) return null;
        for (int i = 0; i < state.budgets.size(); i++) {
            Budget existing = state.budgets.at(i);
            if (existing.matches(category, month)) {
                return "{\"kind\":\"reviewBudget\",\"id\":" + quote(existing.id)
                    + ",\"category\":" + quote(existing.category) + ",\"month\":" + quote(month.toString()) + "}";
            }
        }
        return "{\"kind\":\"createBudget\",\"category\":" + quote(category) + ",\"month\":" + quote(month.toString())
            + ",\"monthlyLimit\":" + quote(spent.toPlainString()) + ",\"alertThresholdPct\":80}";
    }

    /** Java-owned proposed items for an explicit, user-reviewed simulated DuitNow/TNG import. */
    public synchronized String previewReviewedFeed(String accountId) throws IOException {
        ready();
        Account account = state.accounts.require(FinanceFields.required(accountId, "accountId"));
        if ("STABLECOIN".equals(account.getRecordType())) {
            throw new IllegalArgumentException("Choose a savings or student e-wallet account for a DuitNow/TNG feed.");
        }
        LocalDate date = today();
        YearMonth month = YearMonth.from(date);
        Transaction[] existingBatch = new Transaction[REVIEWED_FEED.length];
        int existingCount = 0;
        boolean compatibleBatch = true;
        String importedDate = "";
        for (int i = 0; i < REVIEWED_FEED.length; i++) {
            ReviewedFeedFixture fixture = REVIEWED_FEED[i];
            int index = state.transactions.indexOf(reviewedTransactionId(account.id, month, fixture.key));
            if (index < 0) continue;
            Transaction tx = state.transactions.at(index);
            existingBatch[i] = tx;
            existingCount++;
            if (!compatibleReviewedFeedItem(tx, account.id, fixture, month)) compatibleBatch = false;
            if (importedDate.isEmpty()) importedDate = tx.date.toString();
            else if (!importedDate.equals(tx.date.toString())) compatibleBatch = false;
        }
        String batchStatus = existingCount == 0 ? "ready"
            : existingCount == REVIEWED_FEED.length && compatibleBatch ? "alreadyImported"
            : existingCount < REVIEWED_FEED.length ? "partial" : "conflict";
        StringBuilder out = new StringBuilder("{\"accountId\":").append(quote(account.id))
            .append(",\"accountName\":").append(quote(account.name))
            .append(",\"date\":").append(quote(date.toString()))
            .append(",\"month\":").append(quote(month.toString()))
            .append(",\"previewId\":").append(quote(reviewedPreviewId(account.id, date)))
            .append(",\"batchStatus\":").append(quote(batchStatus))
            .append(",\"importedDate\":").append(quote(importedDate))
            .append(",\"transactions\":[");
        for (int i = 0; i < REVIEWED_FEED.length; i++) {
            ReviewedFeedFixture fixture = REVIEWED_FEED[i];
            if (i > 0) out.append(',');
            out.append("{\"key\":").append(quote(fixture.key)).append(",\"type\":").append(quote(fixture.type))
                .append(",\"amount\":").append(quote(fixture.amount)).append(",\"description\":").append(quote(fixture.description))
                .append(",\"suggestedCategory\":").append(quote(
                    "alreadyImported".equals(batchStatus) ? existingBatch[i].category
                        : merchantCategory(fixture.description, fixture.category))).append('}');
        }
        return out.append("]}").toString();
    }

    private static boolean compatibleReviewedFeedItem(Transaction tx, String accountId,
        ReviewedFeedFixture fixture, YearMonth month) {
        return tx.id.equals(reviewedTransactionId(accountId, month, fixture.key))
            && tx.getRecordType().equals(fixture.type) && tx.accountId.equals(accountId)
            && tx.amount.compareTo(new BigDecimal(fixture.amount)) == 0
            && YearMonth.from(tx.date).equals(month) && tx.description.equals(fixture.description)
            && tx.extraField.equals(REVIEWED_FEED_NOTE) && !tx.flagged && tx.targetAccountId() == null;
    }

    /** Estimates the outstanding balance without posting a transaction or saving files. */
    public synchronized String previewLoanPayment(String id, String amount) throws IOException {
        ready();
        Loan loan = state.loans.require(id);
        if (!loan.isActive()) throw new FinanceException(422, "Loan is not ACTIVE: " + id);
        BigDecimal requested = FinanceFields.money(amount);
        if (requested.signum() <= 0 || requested.compareTo(loan.outstanding) > 0) {
            throw new FinanceException(422, "Payment must be positive and no more than the outstanding balance.");
        }
        return "{\"remaining\":" + quote(loan.outstanding.subtract(requested).toPlainString()) + "}";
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

    public synchronized String exportTransactions(String account, String category, String type, String query, String sortBy,
        String order, String month) throws IOException {
        ready();
        if (!month.isEmpty()) YearMonth.parse(month);
        Transaction[] rows = filterAndSort(account, category, type, query, sortBy, order, month);
        return "{\"csv\":" + quote(transactionCsv(rows, rows.length)) + "}";
    }

    private static String transactionCsv(Transaction[] rows, int count) {
        StringBuilder csv = new StringBuilder("Date,Type,Category,Account,Destination,Amount (MYR),Fee (MYR),Description\r\n");
        for (int i = 0; i < count; i++) {
            Transaction tx = rows[i];
            csv.append(tx.date).append(',').append(tx.getRecordType()).append(',')
                .append(csvText(tx.category)).append(',').append(csvText(tx.accountId)).append(',')
                .append(csvText(tx.targetAccountId())).append(',').append(tx.amount.toPlainString()).append(',')
                .append(tx.calculateFee().toPlainString()).append(',').append(csvText(tx.description)).append("\r\n");
        }
        return csv.toString();
    }

    private static String csvText(String value) {
        if (value == null) return "\"\"";
        String trimmed = value.stripLeading();
        String prefix = !trimmed.isEmpty() && "=+-@".indexOf(trimmed.charAt(0)) >= 0 ? "'" : "";
        return "\"" + prefix + value.replace("\"", "\"\"") + "\"";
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
        ready();
        LedgerState draft = state.copy();
        // Pre-mutation category spend for alert transitions; computed from the committed state.
        BigDecimal alertBefore = BigDecimal.ZERO;
        Transaction alertTx = null;
        Transaction[] alertBatch = null;
        BigDecimal[] alertBatchBefore = null;
        String result;
        switch (operation) {
            case "createAccount" -> {
                Account a = Account.create(fields.get("type"), fields.get("id"), fields.get("name"), fields.get("balance"), fields.get("extraField"));
                draft.addAccount(a);
                result = a.toJson();
            }
            case "deleteAccount" -> {
                draft.accounts.require(id);
                for (int i = 0; i < draft.goals.size(); i++) {
                    if (id.equals(draft.goals.at(i).accountId)) throw new FinanceException(409, "Remove this account's Tabung goals first.");
                }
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
                String metadata = Transaction.expenseMetadata(type, fields.get("reliefTag"), fields.get("extraField"));
                Transaction tx = Transaction.create(type, idOrNew(fields.get("id")), draft.accounts.require(fields.get("accountId")),
                    category, fields.get("amount"), fields.get("date"), fields.get("description"),
                    false, transfer ? FinanceFields.id(fields.get("targetAccountId")) : metadata);
                if (tx.isExpense()) {
                    alertTx = tx;
                    alertBefore = categoryMonthSpend(state, tx.category, YearMonth.from(tx.date));
                }
                post(draft, tx, fields.allowOverBudget());
                result = tx.toJson(new AnalyticsService(draft).flagged(tx));
            }
            case "createGoal" -> {
                SavingsGoal goal = new SavingsGoal(idOrNew(fields.get("id")), fields.get("name"), fields.get("target"),
                    "0.00", fields.get("accountId"), fields.get("deadline"));
                draft.putGoal(goal, false);
                result = goal.toJson();
            }
            case "contributeGoal" -> {
                SavingsGoal goal = draft.goals.require(id).contribute(FinanceFields.money(fields.get("amount")));
                draft.putGoal(goal, true);
                result = goal.toJson();
            }
            case "deleteGoal" -> {
                draft.goals.remove(id);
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
            case "reviewedFeedImport" -> {
                String accountId = FinanceFields.required(fields.get("accountId"), "accountId");
                LocalDate reviewDate = LocalDate.parse(FinanceFields.required(fields.get("reviewDate"), "reviewDate"));
                YearMonth reviewMonth = YearMonth.parse(FinanceFields.required(fields.get("reviewMonth"), "reviewMonth"));
                if (!reviewMonth.equals(YearMonth.from(reviewDate))) {
                    throw new FinanceException(409, "Feed preview month and date do not match. Load a fresh preview.");
                }
                Account account = draft.accounts.require(accountId);
                if ("STABLECOIN".equals(account.getRecordType())) {
                    throw new IllegalArgumentException("Choose a savings or student e-wallet account for a DuitNow/TNG feed.");
                }
                String previewId = FinanceFields.required(fields.get("previewId"), "previewId");
                if (!reviewedPreviewId(account.id, reviewDate).equals(previewId)) {
                    throw new FinanceException(409, "This feed review is no longer valid. Load a fresh preview.");
                }

                Transaction[] reviewed = new Transaction[REVIEWED_FEED.length];
                for (int i = 0; i < REVIEWED_FEED.length; i++) {
                    ReviewedFeedFixture fixture = REVIEWED_FEED[i];
                    String category = FinanceFields.required(fields.get("category" + i), "category" + i);
                    if (category.equalsIgnoreCase(LOAN_DISBURSEMENT) || category.equalsIgnoreCase(LOAN_REPAYMENT)
                            || category.equalsIgnoreCase(SAVINGS_INTEREST)) {
                        throw new IllegalArgumentException("Category " + category + " is reserved for bank operations.");
                    }
                    reviewed[i] = Transaction.create(fixture.type,
                        reviewedTransactionId(account.id, reviewMonth, fixture.key), account, category,
                        fixture.amount, reviewDate.toString(), fixture.description, false, REVIEWED_FEED_NOTE);
                }

                // A complete matching batch is safe to acknowledge after a lost response, including after midnight/restart.
                int matchingExisting = 0;
                for (Transaction expected : reviewed) {
                    int existingIndex = state.transactions.indexOf(expected.id);
                    if (existingIndex < 0) continue;
                    matchingExisting++;
                    if (!sameReviewedTransaction(state.transactions.at(existingIndex), expected)) {
                        throw new FinanceException(409, "This feed batch ID is already used with different reviewed details.");
                    }
                }
                if (matchingExisting == reviewed.length) {
                    StringBuilder existingJson = new StringBuilder("[");
                    for (int i = 0; i < reviewed.length; i++) {
                        if (i > 0) existingJson.append(',');
                        existingJson.append(state.transactions.require(reviewed[i].id).toJson());
                    }
                    return "{\"imported\":0,\"alreadyImported\":true,\"date\":" + quote(reviewDate.toString())
                        + ",\"month\":" + quote(reviewMonth.toString()) + ",\"transactions\":" + existingJson.append(']') + "}";
                }
                if (matchingExisting > 0) {
                    throw new FinanceException(409, "Only part of this feed batch exists; no additional transactions were written.");
                }
                if (!today().equals(reviewDate)) {
                    throw new FinanceException(409, "This feed preview is for " + reviewDate + ". Refresh it before importing.");
                }

                alertBatch = reviewed;
                alertBatchBefore = new BigDecimal[reviewed.length];
                for (int i = 0; i < reviewed.length; i++) {
                    Transaction tx = reviewed[i];
                    alertBatchBefore[i] = tx.isExpense()
                        ? categoryMonthSpend(draft, tx.category, reviewMonth) : BigDecimal.ZERO;
                    // No override is accepted here: every expense passes the ordinary budget rule.
                    post(draft, tx, false);
                }
                AnalyticsService committedAnalytics = new AnalyticsService(draft);
                StringBuilder importedJson = new StringBuilder("[");
                for (int i = 0; i < reviewed.length; i++) {
                    if (i > 0) importedJson.append(',');
                    importedJson.append(reviewed[i].toJson(committedAnalytics.flagged(reviewed[i])));
                }
                result = "{\"imported\":" + reviewed.length + ",\"alreadyImported\":false,\"date\":"
                    + quote(reviewDate.toString()) + ",\"month\":" + quote(reviewMonth.toString())
                    + ",\"transactions\":" + importedJson.append(']') + "}";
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
                post(draft, tx, "withdraw".equals(operation) && fields.allowOverBudget());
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
                String biller = biller(fields.get("biller"));
                String accountNo = fields.get("billAccountNo");
                if (accountNo == null || !accountNo.trim().matches("[0-9]{6,20}"))
                    throw new IllegalArgumentException("Bill account number must be 6-20 digits.");
                Account account = draft.accounts.require(fields.get("accountId"));
                Transaction tx = Transaction.create("EXPENSE", idOrNew(fields.get("id")), account, "Bills", fields.get("amount"),
                    dateOrToday(fields.get("date")), biller + " bill", false, accountNo.trim());
                alertTx = tx;
                alertBefore = categoryMonthSpend(state, tx.category, YearMonth.from(tx.date));
                post(draft, tx, fields.allowOverBudget());
                result = pair(tx, account);
            }
            case "createBill" -> {
                boolean monthly = fields.getBoolean("monthly") != null && Boolean.parseBoolean(fields.getBoolean("monthly"));
                Bill bill = Bill.create(idOrNew(fields.get("id")), FinanceFields.required(fields.get("name"), "name"),
                    monthly, FinanceFields.required(fields.get("amount"), "amount"),
                    FinanceFields.required(fields.get("dueDate"), "dueDate"));
                draft.addBill(bill);
                result = bill.toJson();
            }
            case "updateBill" -> {
                Bill existing = draft.bills.require(id);
                String scope = fields.get("scope") == null ? "thisMonth" : fields.get("scope").trim();
                String month = FinanceFields.required(fields.get("month"), "month");
                YearMonth target = YearMonth.parse(month);
                BillService service = new BillService(draft, today());
                if (service.occurrence(id, target) == null) {
                    throw new FinanceException(404, "Bill " + id + " has no occurrence in " + target + ".");
                }
                BigDecimal newAmount = FinanceFields.money(FinanceFields.required(fields.get("amount"), "amount"));
                String newName = fields.get("name") == null || fields.get("name").trim().isEmpty()
                    ? existing.name : fields.get("name").trim();
                switch (scope) {
                    case "thisMonth" -> {
                        // Only the selected occurrence changes; the previous schedule resumes
                        // next month. The series is split into before / override / after
                        // pieces, each with its own id, so every month still has exactly
                        // one occurrence and payment links keep their original months.
                        BigDecimal paid = service.paidFor(id, target);
                        if (newAmount.compareTo(paid) < 0) {
                            throw new FinanceException(422, "This occurrence already has RM " + paid.toPlainString()
                                + " paid. Reduce the payment links first or choose an amount of at least that value.");
                        }
                        LocalDate date = existing.occurrenceIn(target);
                        Bill override = new Bill(existing.monthly ? "BILL-" + UUID.randomUUID().toString() : id, newName, false,
                            newAmount.toPlainString(), date.toString(), date.getDayOfMonth(), null);
                        if (existing.monthly && (existing.lastMonth == null || existing.lastMonth.isAfter(target))) {
                            // The series continues after the override month with the original schedule.
                            LocalDate after = existing.occurrenceIn(target.plusMonths(1));
                            Bill continuation = new Bill("BILL-" + UUID.randomUUID().toString(), existing.name, true,
                                existing.amount.toPlainString(), after.toString(), existing.scheduledDay,
                                existing.lastMonth == null ? null : existing.lastMonth.toString());
                            splitSeries(draft, existing, target, target, new Bill[]{override, continuation});
                        } else if (existing.monthly) {
                            splitSeries(draft, existing, target, target, new Bill[]{override});
                        } else {
                            // Preserve the occurrence identity so existing payment links remain attached.
                            draft.bills.replace(draft.bills.indexOf(id), override);
                        }
                        result = "{\"scope\":\"thisMonth\",\"billId\":" + quote(id) + ",\"month\":" + quote(month)
                            + ",\"amount\":" + quote(newAmount.toPlainString()) + "}";
                    }
                    case "thisMonthOnward" -> {
                        // Earlier months keep their original amounts and payment links; the
                        // selected month and every following month change to the new amount.
                        BigDecimal paidFromTarget = BigDecimal.ZERO;
                        for (YearMonth m = target; ; m = m.plusMonths(1)) {
                            BigDecimal paid = service.paidFor(id, m);
                            if (paid.signum() > 0) paidFromTarget = paidFromTarget.max(paid);
                            if (existing.lastMonth != null && !m.isBefore(existing.lastMonth)) break;
                            if (m.isAfter(YearMonth.from(today()).plusMonths(1))) break;
                        }
                        if (newAmount.compareTo(paidFromTarget) < 0) {
                            throw new FinanceException(422, "Occurrences from " + target + " already have up to RM "
                                + paidFromTarget.toPlainString() + " paid. Choose an amount of at least that value.");
                        }
                        LocalDate date = existing.occurrenceIn(target);
                        Bill onwardSeries = new Bill(id, newName, true, newAmount.toPlainString(), date.toString(),
                            existing.scheduledDay, existing.lastMonth == null ? null : existing.lastMonth.toString());
                        if (target.equals(YearMonth.from(existing.dueDate))) {
                            // Editing from the first month: one series, replaced in place.
                            draft.bills.replace(draft.bills.indexOf(id), onwardSeries);
                        } else {
                            // Cap the original at the month before, then start the new series.
                            splitSeries(draft, existing, target, null, new Bill[]{onwardSeries});
                        }
                        result = "{\"scope\":\"thisMonthOnward\",\"billId\":" + quote(id) + ",\"month\":" + quote(month)
                            + ",\"amount\":" + quote(newAmount.toPlainString()) + "}";
                    }
                    default -> throw new IllegalArgumentException("Edit scope must be thisMonth or thisMonthOnward.");
                }
            }
            case "deleteBill" -> {
                Bill existing = draft.bills.require(id);
                for (int i = 0; i < draft.billLinks.size(); i++) {
                    if (draft.billLinks.at(i).billId.equals(id)) {
                        throw new FinanceException(409, "Bill " + id + " has payment links. Remove the linked expenses first.");
                    }
                }
                draft.bills.remove(id);
                result = deleted(id);
            }
            case "recordBillPayment" -> {
                // One operation: posts the expense and applies its payment links atomically.
                String accountId = FinanceFields.required(fields.get("accountId"), "accountId");
                Account account = draft.accounts.require(accountId);
                BigDecimal amount = FinanceFields.money(FinanceFields.required(fields.get("amount"), "amount"));
                String date = fields.get("date") == null ? today().toString() : fields.get("date");
                String billId = FinanceFields.required(fields.get("billId"), "billId");
                String month = FinanceFields.required(fields.get("billMonth"), "billMonth");
                String description = fields.get("description") == null ? "Bill payment" : fields.get("description");
                Transaction tx = Transaction.create("EXPENSE", idOrNew(fields.get("id")), account, "Bills",
                    amount.toPlainString(), date, description, false, "BILLPAY:" + billId);
                alertTx = tx;
                alertBefore = categoryMonthSpend(state, tx.category, YearMonth.from(tx.date));
                post(draft, tx, fields.allowOverBudget());
                BillPaymentLink[] links = new BillPaymentLink[] {
                    new BillPaymentLink(BillService.linkId(tx.id, billId, month), billId, month, tx.id,
                        amount.toPlainString())
                };
                new BillService(draft, today()).validateSplit(links, links.length);
                draft.addBillLink(links[0]);
                result = "{\"transaction\":" + tx.toJson() + ",\"billId\":" + quote(billId)
                    + ",\"billMonth\":" + quote(month) + ",\"allocated\":" + quote(amount.toPlainString()) + "}";
            }
            case "linkBillPayment" -> {
                // Links an existing expense to bill occurrences without any additional debit.
                String transactionId = FinanceFields.required(fields.get("transactionId"), "transactionId");
                String[] pairs = allocationPairs(fields);
                // Rows addressing the same occurrence merge into one allocation with the summed
                // amount, so a split is always one row per (bill, month) and retries stay
                // idempotent on stable ids.
                BillPaymentLink[] merged = new BillPaymentLink[pairs.length / 3];
                int mergedCount = 0;
                for (int i = 0; i + 2 < pairs.length; i += 3) {
                    String billId = pairs[i];
                    String month = pairs[i + 1];
                    BigDecimal rowAmount = FinanceFields.money(pairs[i + 2]);
                    int existingIndex = -1;
                    for (int j = 0; j < mergedCount; j++) {
                        if (merged[j].billId.equals(billId) && merged[j].occurrenceMonth.equals(month)) {
                            existingIndex = j;
                            break;
                        }
                    }
                    if (existingIndex >= 0) {
                        merged[existingIndex] = new BillPaymentLink(merged[existingIndex].id, billId, month,
                            transactionId, merged[existingIndex].amount.add(rowAmount).toPlainString());
                    } else {
                        merged[mergedCount++] = new BillPaymentLink(
                            BillService.linkId(transactionId, billId, month), billId, month,
                            transactionId, rowAmount.toPlainString());
                    }
                }
                BillPaymentLink[] links = new BillPaymentLink[mergedCount];
                for (int i = 0; i < mergedCount; i++) links[i] = merged[i];
                int linkCount = mergedCount;
                // Idempotent retry: a fully matching existing batch is acknowledged, not duplicated.
                int alreadyLinked = 0;
                for (int i = 0; i < linkCount; i++) {
                    int index = state.billLinks.indexOf(links[i].id);
                    if (index < 0) continue;
                    BillPaymentLink existing = state.billLinks.at(index);
                    if (existing.amount.compareTo(links[i].amount) == 0
                            && existing.billId.equals(links[i].billId)
                            && existing.occurrenceMonth.equals(links[i].occurrenceMonth)) alreadyLinked++;
                    else throw new FinanceException(409, "Allocation id already exists with different details.");
                }
                if (alreadyLinked == linkCount) {
                    result = "{\"linked\":" + alreadyLinked + ",\"alreadyLinked\":true}";
                } else if (alreadyLinked > 0) {
                    throw new FinanceException(409, "Only part of this allocation batch exists; nothing was written.");
                } else {
                    new BillService(draft, today()).validateSplit(links, linkCount);
                    for (int i = 0; i < linkCount; i++) draft.addBillLink(links[i]);
                    result = "{\"linked\":" + linkCount + ",\"alreadyLinked\":false}";
                }
            }
            case "deleteTransaction" -> {
                Transaction tx = draft.transactions.require(id);
                if (draft.loans.indexOf(tx.extraField) >= 0 &&
                        ((tx.isIncome() && LOAN_DISBURSEMENT.equals(tx.category)) ||
                         (tx.isExpense() && LOAN_REPAYMENT.equals(tx.category)))) {
                    throw new FinanceException(409, "Loan disbursements and repayments cannot be deleted.");
                }
                // Removing a linked expense reopens its bills: reverse the expense and
                // remove all its allocations in the same atomic operation.
                BillService billEngine = new BillService(draft, today());
                BillService.ReopenedBill[] reopened = billEngine.reopenedByDeleting(id);
                Account primary = draft.accounts.require(tx.accountId);
                Account secondary = destination(draft, tx);
                tx.reverseFromAccount(primary, secondary);
                draft.validateGoalFunds(primary);
                if (secondary != null) draft.validateGoalFunds(secondary);
                billEngine.removeLinksOf(id);
                draft.transactions.remove(id);
                StringBuilder reopenedJson = new StringBuilder("[");
                for (int i = 0; i < reopened.length; i++) {
                    if (i > 0) reopenedJson.append(',');
                    reopenedJson.append("{\"billId\":").append(quote(reopened[i].billId))
                        .append(",\"month\":").append(quote(reopened[i].month))
                        .append(",\"amount\":").append(quote(reopened[i].amount.toPlainString())).append('}');
                }
                result = "{\"deleted\":" + quote(id) + ",\"reopenedBills\":" + reopenedJson.append(']').toString() + "}";
            }
            case "addPayee" -> {
                Payee payee = new Payee(idOrNew(fields.get("id")), fields.get("name"), fields.get("proxyType"),
                    fields.get("proxyValue"), fields.get("bankName"));
                draft.addPayee(payee);
                result = payee.toJson();
            }
            case "deletePayee" -> {
                draft.payees.require(id);
                draft.payees.remove(id);
                result = deleted(id);
            }
            case "duitNowTransfer" -> {
                Payee payee = draft.payees.require(fields.get("payeeId"));
                Account account = draft.accounts.require(fields.get("accountId"));
                String description = fields.get("description") == null ? "DuitNow to " + payee.name : fields.get("description");
                Transaction tx = Transaction.create("EXPENSE", idOrNew(fields.get("id")), account, "DuitNow Transfer", fields.get("amount"),
                    dateOrToday(fields.get("date")), description, false, payee.proxyType + ":" + payee.proxyValue);
                alertTx = tx;
                alertBefore = categoryMonthSpend(state, tx.category, YearMonth.from(tx.date));
                post(draft, tx, fields.allowOverBudget());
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
            default -> throw new IllegalArgumentException("Unknown finance operation.");
        }
        store.save(draft);
        state = draft;
        // Post-commit: evaluate assistant alerts against real before/after spending.
        // alertTx/alertBefore are set by the expense-producing cases above.
        if (assistant != null && alertTx != null) {
            try {
                assistant.evaluateMutation(alertTx, alertBefore, alertBefore.add(alertTx.amount));
            } catch (my.um.fop.exception.FinanceException ex) {
                System.err.println("Transaction saved, assistant update failed: " + ex.getMessage());
            }
        }
        if (assistant != null && alertBatch != null) {
            for (int i = 0; i < alertBatch.length; i++) {
                Transaction tx = alertBatch[i];
                if (!tx.isExpense()) continue;
                try {
                    assistant.evaluateMutation(tx, alertBatchBefore[i], alertBatchBefore[i].add(tx.amount));
                } catch (my.um.fop.exception.FinanceException ex) {
                    System.err.println("Feed saved, assistant update failed: " + ex.getMessage());
                }
            }
        }
        return result;
    }

    private static String dateOrToday(String date) { return date == null ? LocalDate.now().toString() : date; }

    /**
     * Splits one bill series around a window of months ({@code from} inclusive, {@code to}
     * inclusive or null for "through the series end"). The original series is capped just
     * before {@code from} (or removed entirely when the window starts at its first month);
     * months inside the window are covered by the replacement series; months after the
     * window keep the original schedule when the series continues there. Payment links for
     * months that stay on the original series keep their bill id; links are keyed by
     * (bill id, month), so months moving to a new series keep their links because the
     * replacement reuses the original id when it is the only continuing series.
     *
     * <p>When the window leaves months after it on the original schedule, the original id
     * stays with the pre-window months, and the replacement receives a fresh id. Payment
     * links attached to months inside the window are re-pointed to the replacement id so
     * each occurrence is still counted once.</p>
     */
    private static void splitSeries(LedgerState draft, Bill existing, YearMonth from, YearMonth to, Bill[] replacements) {
        YearMonth first = YearMonth.from(existing.dueDate);
        String seriesId = existing.id;
        String windowTarget;
        if (from.equals(first)) {
            // The window starts at the series' first month: the original has no pre-window
            // months, so it is removed and the first replacement carries the identity.
            draft.bills.remove(seriesId);
            for (int i = 0; i < replacements.length; i++) {
                draft.addBill(replacements[i]);
            }
            windowTarget = replacements[0].id;
        } else {
            // The capped original keeps the series id and covers the months before the window.
            // Every replacement (override and/or onward series) receives a fresh id.
            Bill capped = existing.cappedAt(from.minusMonths(1));
            draft.bills.replace(draft.bills.indexOf(seriesId), capped);
            windowTarget = "BILL-" + UUID.randomUUID().toString();
            for (int i = 0; i < replacements.length; i++) {
                Bill replacement = replacements[i];
                String assignedId = i == 0 ? windowTarget : replacement.id;
                draft.addBill(new Bill(assignedId, replacement.name, replacement.monthly,
                    replacement.amount.toPlainString(), replacement.dueDate.toString(),
                    replacement.scheduledDay, replacement.lastMonth == null ? null : replacement.lastMonth.toString()));
            }
        }
        // Payment links whose months fall inside the window move to the replacement that
        // now owns those months, so each (bill, month) occurrence is still counted once.
        if (!windowTarget.equals(seriesId)) {
            for (int i = 0; i < draft.billLinks.size(); i++) {
                BillPaymentLink link = draft.billLinks.at(i);
                if (!link.billId.equals(seriesId)) continue;
                YearMonth linkMonth = YearMonth.parse(link.occurrenceMonth);
                boolean inWindow = !linkMonth.isBefore(from) && (to == null || !linkMonth.isAfter(to));
                String destinationId = null;
                if (inWindow) destinationId = windowTarget;
                else if (to != null && linkMonth.isAfter(to) && replacements.length > 1) {
                    destinationId = replacements[1].id;
                }
                if (destinationId != null && !destinationId.equals(seriesId)) {
                    BillPaymentLink moved = new BillPaymentLink(BillService.linkId(link.transactionId, destinationId, link.occurrenceMonth), destinationId, link.occurrenceMonth,
                        link.transactionId, link.amount.toPlainString());
                    draft.billLinks.replace(i, moved);
                }
            }
        }
    }

    /**
     * Allocation triples from a link request: billId0, billMonth0, amount0, billId1, ...
     * FinanceInput is flat, so allocations arrive as indexed fields allocationBill0 / allocationMonth0 /
     * allocationAmount0 and so on. Missing indices stop the scan.
     */
    private static String[] allocationPairs(FinanceInput fields) {
        String[] triples = new String[12];
        int count = 0;
        for (int i = 0; ; i++) {
            String billId = fields.get("allocationBill" + i);
            if (billId == null || billId.trim().isEmpty()) break;
            String month = fields.get("allocationMonth" + i);
            String amount = fields.get("allocationAmount" + i);
            if (month == null || month.trim().isEmpty() || amount == null || amount.trim().isEmpty()) {
                throw new IllegalArgumentException("Each allocation needs billId, month and amount.");
            }
            if (count == triples.length) {
                String[] grown = new String[count * 2];
                for (int j = 0; j < count; j++) grown[j] = triples[j];
                triples = grown;
            }
            triples[count++] = billId;
            triples[count++] = month;
            triples[count++] = amount;
        }
        String[] exact = new String[count];
        for (int i = 0; i < count; i++) exact[i] = triples[i];
        return exact;
    }

    /** Spendable funds across eligible accounts (the existing safe-to-spend eligibility rules). */
    private BigDecimal spendableFunds() {
        BigDecimal available = BigDecimal.ZERO;
        for (int i = 0; i < state.accounts.size(); i++) {
            Account account = state.accounts.at(i);
            String type = account.getRecordType();
            if ("SAVINGS".equals(type) || "STUDENT_EWALLET".equals(type)) {
                BigDecimal spendable = account.balance().subtract(account.minimumBalance())
                    .subtract(state.reservedForGoals(account.id));
                if (spendable.signum() > 0) available = available.add(spendable);
            }
        }
        return available;
    }

    /** Safe-to-spend-after-bills JSON for the ledger dashboard. */
    public synchronized String safeToSpendAfterBills() throws IOException {
        ready();
        return new BillService(state, today()).safeToSpendAfterBillsJson(spendableFunds());
    }

    /**
     * Pure Java preview of an ordinary expense: the projected bill shortfall if the expense
     * is saved. Nothing is written; the GUI offers "Go back" or "Save anyway".
     */
    public synchronized String expenseBillPreview(String amount) throws IOException {
        ready();
        return new BillService(state, today())
            .expensePreviewJson(spendableFunds(), FinanceFields.money(FinanceFields.required(amount, "amount")));
    }

    /**
     * Pure Java preview of a bill payment: the debit and its allocations evaluated together,
     * so a fee-free payment toward a reserved bill shows the shortfall staying unchanged.
     */
    public synchronized String billPaymentPreview(String billId, String month, String amount) throws IOException {
        ready();
        BillService engine = new BillService(state, today());
        BigDecimal payment = FinanceFields.money(FinanceFields.required(amount, "amount"));
        BillPaymentLink[] links = new BillPaymentLink[] {
            new BillPaymentLink(BillService.linkId("preview", billId, month), billId, month, "preview",
                payment.toPlainString())
        };
        return engine.paymentPreviewJson(spendableFunds(), payment, links, links.length);
    }

    /** The billers the mock bank accepts payments for. */
    private static String biller(String biller) {
        String code = biller == null ? "" : biller.trim().toUpperCase(Locale.ROOT);
        return switch (code) {
            case "TNB", "AIR_SELANGOR", "UNIFI", "MAXIS", "CELCOM", "DIGI", "ASTRO" -> code;
            default -> throw new IllegalArgumentException("Unknown biller: " + biller);
        };
    }

    private static String pair(Transaction tx, Account account) {
        return "{\"transaction\":" + tx.toJson() + ",\"account\":" + account.toJson() + "}";
    }

    private static String pair(Transaction tx, Account account, Payee payee) {
        return "{\"transaction\":" + tx.toJson() + ",\"account\":" + account.toJson() + ",\"payee\":" + payee.toJson() + "}";
    }

    private static String idOrNew(String id) { return id == null ? UUID.randomUUID().toString() : FinanceFields.id(id); }
    private static String reviewedPreviewId(String accountId, LocalDate date) {
        return "DNV-" + UUID.nameUUIDFromBytes(("duitnow-review-v1|" + accountId + "|" + date)
            .getBytes(StandardCharsets.UTF_8));
    }

    private static String merchantCategory(String merchant, String defaultCategory) {
        String name = merchant.toLowerCase(Locale.ROOT);
        if (name.contains("mamak") || name.contains("grabfood") || name.contains("nasi lemak")) return "Food";
        if (name.contains("rapidkl") || name.contains("rapid kl")) return "Transport";
        if (name.contains("popular") || name.contains("bookstore")) return "Study";
        return defaultCategory;
    }
    private static String reviewedTransactionId(String accountId, YearMonth month, String fixtureKey) {
        return "DN-" + UUID.nameUUIDFromBytes(("duitnow-reviewed-v1|" + accountId + "|" + month + "|" + fixtureKey)
            .getBytes(StandardCharsets.UTF_8));
    }
    private static boolean sameReviewedTransaction(Transaction existing, Transaction expected) {
        return existing.id.equals(expected.id) && existing.getRecordType().equals(expected.getRecordType())
            && existing.accountId.equals(expected.accountId) && existing.category.equals(expected.category)
            && existing.amount.compareTo(expected.amount) == 0 && existing.date.equals(expected.date)
            && existing.description.equals(expected.description) && existing.extraField.equals(expected.extraField)
            && !existing.flagged && existing.targetAccountId() == null;
    }
    private static String deleted(String id) { return "{\"deleted\":" + quote(id) + "}"; }
    private static Account destination(LedgerState draft, Transaction tx) {
        return tx.targetAccountId() == null ? null : draft.accounts.require(tx.targetAccountId());
    }

    private static void post(LedgerState draft, Transaction tx, boolean override) {
        if (tx.isExpense() && !override && new AnalyticsService(draft).exceedsBudget(tx)) {
            throw new BudgetLimitExceededException("Monthly limit exceeded for " + tx.category);
        }
        draft.addTransaction(tx);
        Account account = draft.accounts.require(tx.accountId);
        tx.applyToAccount(account, destination(draft, tx));
        draft.validateGoalFunds(account);
    }
}
