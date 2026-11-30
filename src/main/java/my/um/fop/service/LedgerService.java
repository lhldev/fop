package my.um.fop.service;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;
import my.um.fop.exception.BudgetLimitExceededException;
import my.um.fop.exception.CorruptedDataFileException;
import my.um.fop.exception.FinanceException;
import my.um.fop.model.Account;
import my.um.fop.model.Budget;
import my.um.fop.model.FinanceFields;
import my.um.fop.model.Transaction;
import my.um.fop.repository.LedgerState;
import my.um.fop.repository.LedgerStore;
import my.um.fop.util.FinanceInput;
import static my.um.fop.util.Json.quote;

/** Shared by the MCP callbacks and browser. Each mutation publishes a complete, persisted snapshot. */
public final class LedgerService {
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
            case "summary" -> new AnalyticsService(state).summary();
            default -> throw new IllegalArgumentException("Unknown financial table.");
        };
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
            default -> throw new IllegalArgumentException("Unknown finance operation.");
        }
        store.save(draft);
        state = draft;
        return result;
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
