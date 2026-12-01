package my.um.fop.service;

import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.Locale;
import java.util.UUID;
import my.um.fop.exception.BudgetLimitExceededException;
import my.um.fop.exception.CorruptedDataFileException;
import my.um.fop.exception.FinanceException;
import my.um.fop.model.Account;
import my.um.fop.model.Budget;
import my.um.fop.model.FinanceFields;
import my.um.fop.model.Loan;
import my.um.fop.model.Payee;
import my.um.fop.model.Transaction;
import my.um.fop.repository.LedgerState;
import my.um.fop.repository.LedgerStore;
import my.um.fop.util.FinanceInput;
import static my.um.fop.util.Json.quote;

/** Shared by the MCP callbacks and browser. Each mutation publishes a complete, persisted snapshot. */
public final class LedgerService {
    private static final String LOAN_DISBURSEMENT = "Loan Disbursement";
    private static final String LOAN_REPAYMENT = "Loan Repayment";
    private final LedgerStore store;
    private LedgerState state = new LedgerState();
    private Exception loadError;

    public LedgerService(File directory) throws IOException {
        store = new LedgerStore(directory);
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
        File reports = new File(store.directory(), "reports");
        if (!reports.isDirectory() && !reports.mkdirs()) throw new IOException("Cannot create " + reports);
        File report = new File(reports, "statement_" + statementAccountKey(account.id) + "_" + period + ".txt");
        String text = buildReport(account, period, lines, count, totalIn, totalOut);
        try (java.io.FileOutputStream stream = new java.io.FileOutputStream(report);
             java.io.OutputStreamWriter out = new java.io.OutputStreamWriter(stream, StandardCharsets.UTF_8)) {
            out.write(text);
        }
        StringBuilder json = new StringBuilder("{\"accountId\":").append(quote(account.id))
            .append(",\"month\":").append(quote(period)).append(",\"count\":").append(count)
            .append(",\"totalIn\":").append(quote(totalIn.toPlainString()))
            .append(",\"totalOut\":").append(quote(totalOut.toPlainString()))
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
                                      BigDecimal totalIn, BigDecimal totalOut) {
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
        text.append("Balance:    ").append(account.balance().toPlainString()).append(" MYR\r\n");
        return text.toString();
    }

    public synchronized String transactions(String account, String category, String type, String query, String sortBy, String order)
            throws IOException {
        ready();
        if (!sortBy.isEmpty() && !sortBy.equals("amount") && !sortBy.equals("date")) throw new IllegalArgumentException("Invalid sortBy.");
        if (!order.isEmpty() && !order.equals("asc") && !order.equals("desc")) throw new IllegalArgumentException("Invalid order.");
        Transaction[] matched = new Transaction[state.transactions.size()];
        int count = 0;
        String needle = query.toLowerCase(Locale.ROOT);
        for (int i = 0; i < state.transactions.size(); i++) {
            Transaction tx = state.transactions.at(i);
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
                if ("asc".equals(order) ? cmp <= 0 : cmp >= 0) break;
                sorted[j] = sorted[j - 1];
                j--;
            }
            sorted[j] = next;
        }
        AnalyticsService analytics = new AnalyticsService(state);
        StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < count; i++) {
            if (i > 0) json.append(',');
            json.append(sorted[i].toJson(analytics.flagged(sorted[i])));
        }
        return json.append(']').toString();
    }

    public synchronized String edit(String operation, String id, FinanceInput fields) throws IOException {
        ready();
        LedgerState draft = state.copy();
        String result;
        switch (operation) {
            case "createAccount" -> {
                Account a = Account.create(fields.get("type"), fields.get("id"), fields.get("name"), fields.get("balance"), fields.get("extraField"));
                draft.addAccount(a);
                result = a.toJson();
            }
            case "deleteAccount" -> {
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
                draft.accounts.remove(id);
                result = deleted(id);
            }
            case "createTransaction" -> {
                String type = fields.get("type");
                boolean transfer = "TRANSFER".equals(type);
                String category = fields.get("category");
                Transaction tx = Transaction.create(type, idOrNew(fields.get("id")), draft.accounts.require(fields.get("accountId")),
                    transfer && category == null ? "Transfer" : category, fields.get("amount"), fields.get("date"), fields.get("description"),
                    false, transfer ? FinanceFields.id(fields.get("targetAccountId")) : fields.get("extraField"));
                post(draft, tx, fields.allowOverBudget());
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
                Account account = draft.accounts.require(fields.get("accountId") == null ? id : fields.get("accountId"));
                String category = "deposit".equals(operation) ? "Cash Deposit" : "Cash Withdrawal";
                Transaction tx = Transaction.create("deposit".equals(operation) ? "INCOME" : "EXPENSE", idOrNew(fields.get("id")), account, category,
                    fields.get("amount"), dateOrToday(fields.get("date")),
                    fields.get("description") == null ? category : fields.get("description"), false, null);
                post(draft, tx, "withdraw".equals(operation) && fields.allowOverBudget());
                result = pair(tx, account);
            }
            case "payBill" -> {
                String biller = biller(fields.get("biller"));
                String accountNo = fields.get("billAccountNo");
                if (accountNo == null || !accountNo.trim().matches("[0-9]{6,20}"))
                    throw new IllegalArgumentException("Bill account number must be 6-20 digits.");
                Account account = draft.accounts.require(fields.get("accountId"));
                Transaction tx = Transaction.create("EXPENSE", idOrNew(fields.get("id")), account, "Bills", fields.get("amount"),
                    dateOrToday(fields.get("date")), biller + " bill", false, accountNo.trim());
                post(draft, tx, fields.allowOverBudget());
                result = pair(tx, account);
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
        return result;
    }

    private static String dateOrToday(String date) { return date == null ? LocalDate.now().toString() : date; }

    /** The billers the mock bank accepts payments for. */
    private static String biller(String biller) {
        String code = biller == null ? "" : biller.trim().toUpperCase();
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
    private static String deleted(String id) { return "{\"deleted\":" + quote(id) + "}"; }
    private static Account destination(LedgerState draft, Transaction tx) {
        return tx.targetAccountId() == null ? null : draft.accounts.require(tx.targetAccountId());
    }

    private static void post(LedgerState draft, Transaction tx, boolean override) {
        if (tx.isExpense() && !override && new AnalyticsService(draft).exceedsBudget(tx)) {
            throw new BudgetLimitExceededException("Monthly limit exceeded for " + tx.category);
        }
        draft.addTransaction(tx);
        tx.applyToAccount(draft.accounts.require(tx.accountId), destination(draft, tx));
    }
}
