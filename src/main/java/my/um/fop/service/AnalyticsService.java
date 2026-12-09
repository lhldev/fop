package my.um.fop.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import my.um.fop.model.Account;
import my.um.fop.model.Budget;
import my.um.fop.model.SavingsAccount;
import my.um.fop.model.StudentEWalletAccount;
import my.um.fop.model.Transaction;
import my.um.fop.repository.LedgerState;
import static my.um.fop.util.Json.quote;

/** Aggregates the current ledger using MYR decimals and bounded arrays. Transfers are internal cash movements. */
public final class AnalyticsService {
    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final BigDecimal TWO = new BigDecimal("2");
    private static final BigDecimal ZERO = new BigDecimal("0.00");

    private static final class Total {
        final String key;
        BigDecimal amount = ZERO;
        BigDecimal income = ZERO;
        int count;
        Total(String key) { this.key = key; }
    }

    private static final class Groups {
        final Total[] rows;
        int count;
        Groups(int capacity) { rows = new Total[capacity]; }
        Total find(String key) {
            for (int i = 0; i < count; i++) if (rows[i].key.equalsIgnoreCase(key)) return rows[i];
            return null;
        }
        Total group(String key) {
            Total result = find(key);
            if (result == null) {
                result = new Total(key);
                rows[count++] = result;
            }
            return result;
        }
    }

    private final LedgerState state;
    private final Groups categories, months, accountTypes;

    public AnalyticsService(LedgerState state) {
        this.state = state;
        categories = new Groups(state.transactions.size());
        months = new Groups(state.transactions.size());
        accountTypes = new Groups(state.accounts.size());
        for (int i = 0; i < state.transactions.size(); i++) {
            Transaction tx = state.transactions.at(i);
            YearMonth month = YearMonth.from(tx.date);
            Total flow = months.group(month.toString());
            if (tx.isExpense()) {
                Total category = categories.group(tx.category);
                category.count++;
                category.amount = category.amount.add(tx.amount);
                flow.amount = flow.amount.add(tx.amount);
            } else if (tx.isIncome()) flow.income = flow.income.add(tx.amount);
        }
        for (int i = 0; i < state.accounts.size(); i++) {
            Account account = state.accounts.at(i);
            Total total = accountTypes.group(account.getRecordType());
            total.count++;
            total.amount = total.amount.add(account.balance());
        }
    }

    public boolean exceedsBudget(Transaction next) {
        Budget b = state.budgetFor(next.category, YearMonth.from(next.date));
        return b != null && state.spentIn(b.category, b.month).add(next.amount).compareTo(b.monthlyLimit) > 0;
    }

    public boolean flagged(Transaction tx) {
        if (!tx.isExpense()) return false;
        if (tx.flagged) return true;
        Total category = categories.find(tx.category);
        if (tx.amount.multiply(BigDecimal.valueOf(category.count)).compareTo(category.amount.multiply(TWO)) > 0) return true;
        Budget budget = state.budgetFor(tx.category, YearMonth.from(tx.date));
        if (budget == null) return false;
        return state.spentIn(budget.category, budget.month).multiply(HUNDRED).compareTo(budget.monthlyLimit.multiply(BigDecimal.valueOf(budget.alertThresholdPct))) >= 0;
    }

    private BigDecimal safeToSpendPerDay(LocalDate today) {
        BigDecimal available = ZERO;
        for (int i = 0; i < state.accounts.size(); i++) {
            Account account = state.accounts.at(i);
            if (account instanceof SavingsAccount || account instanceof StudentEWalletAccount) {
                available = available.add(account.balance().subtract(account.minimumBalance()).max(ZERO));
            }
        }
        YearMonth currentMonth = YearMonth.from(today);
        BigDecimal budgetRemaining = ZERO;
        BigDecimal billsBudgetRemaining = ZERO;
        boolean hasSpendingBudget = false;
        for (int i = 0; i < state.budgets.size(); i++) {
            Budget row = state.budgets.at(i);
            Budget budget = state.budgetFor(row.category, currentMonth);
            if (budget == null || !budget.id.equals(row.id)) continue;
            BigDecimal remaining = budget.monthlyLimit.subtract(state.spentIn(budget.category, currentMonth)).max(ZERO);
            if (budget.category.equalsIgnoreCase("Bills")) {
                billsBudgetRemaining = remaining;
            } else {
                budgetRemaining = budgetRemaining.add(remaining);
                hasSpendingBudget = true;
            }
        }
        BigDecimal billsDue = new BillSchedule(state).unpaidThrough(currentMonth);
        // The Bills budget and the scheduled amount can cover the same expenses.
        BigDecimal spendingLimit = available.subtract(billsDue.max(billsBudgetRemaining)).max(ZERO);
        if (hasSpendingBudget) spendingLimit = spendingLimit.min(budgetRemaining);
        int daysRemaining = currentMonth.lengthOfMonth() - today.getDayOfMonth() + 1;
        return spendingLimit.divide(BigDecimal.valueOf(daysRemaining), 2, RoundingMode.DOWN);
    }

    /** Builds the analytics summary JSON, including netWorth (sum of all account balances) computed in Java. */
    public String summary() {
        return summary("");
    }

    /** A selected month scopes category totals, budgets and anomalies; cashflow retains its history. */
    public String summary(String month) {
        if (!month.isEmpty()) YearMonth.parse(month);
        StringBuilder out = new StringBuilder("{\"categorySpending\":[");
        for (int i = 0; i < categories.count; i++) {
            Total t = categories.rows[i];
            BigDecimal spent = t.amount;
            if (!month.isEmpty()) {
                spent = ZERO;
                for (int j = 0; j < state.transactions.size(); j++) {
                    Transaction tx = state.transactions.at(j);
                    if (tx.isExpense() && tx.category.equalsIgnoreCase(t.key) && YearMonth.from(tx.date).toString().equals(month))
                        spent = spent.add(tx.amount);
                }
            }
            if (i > 0) out.append(',');
            out.append("{\"category\":").append(quote(t.key)).append(",\"spent\":").append(quote(spent.toPlainString())).append('}');
        }
        out.append("],\"monthlyCashflow\":[");
        for (int i = 0; i < months.count; i++) {
            Total t = months.rows[i];
            if (i > 0) out.append(',');
            out.append("{\"month\":").append(quote(t.key)).append(",\"income\":").append(quote(t.income.toPlainString()))
                .append(",\"expense\":").append(quote(t.amount.toPlainString())).append('}');
        }
        out.append("],\"budgetBurnRates\":[");
        boolean firstBudget = true;
        for (int i = 0; i < state.budgets.size(); i++) {
            Budget row = state.budgets.at(i);
            Budget b = row;
            BigDecimal spent;
            if (month.isEmpty()) {
                spent = state.spentIn(row.category, row.month);
            } else {
                YearMonth ym = YearMonth.parse(month);
                b = state.budgetFor(row.category, ym);
                if (b == null || !b.id.equals(row.id)) continue;
                spent = state.spentIn(b.category, ym);
            }
            BigDecimal pct = spent.multiply(HUNDRED).divide(b.monthlyLimit, 2, RoundingMode.HALF_UP);
            if (!firstBudget) out.append(',');
            firstBudget = false;
            out.append("{\"id\":").append(quote(b.id)).append(",\"category\":").append(quote(b.category))
                .append(",\"month\":").append(quote(b.month.toString())).append(",\"monthlyLimit\":").append(quote(b.monthlyLimit.toPlainString()))
                .append(",\"spent\":").append(quote(spent.toPlainString())).append(",\"alertThresholdPct\":").append(b.alertThresholdPct)
                .append(",\"burnRatePct\":").append(pct.toPlainString())
                .append(",\"overBudget\":").append(spent.compareTo(b.monthlyLimit) > 0).append('}');
        }
        out.append("],\"accountDistribution\":[");
        for (int i = 0; i < accountTypes.count; i++) {
            Total t = accountTypes.rows[i];
            if (i > 0) out.append(',');
            out.append("{\"type\":").append(quote(t.key)).append(",\"count\":").append(t.count)
                .append(",\"balance\":").append(quote(t.amount.toPlainString())).append('}');
        }
        out.append("],\"flaggedAnomalies\":[");
        boolean first = true;
        for (int i = 0; i < state.transactions.size(); i++) {
            Transaction tx = state.transactions.at(i);
            if (flagged(tx) && (month.isEmpty() || YearMonth.from(tx.date).toString().equals(month))) {
                if (!first) out.append(',');
                out.append(tx.toJson(true));
                first = false;
            }
        }
        BigDecimal netWorth = ZERO;
        for (int i = 0; i < state.accounts.size(); i++) netWorth = netWorth.add(state.accounts.at(i).balance());
        BigDecimal safeDaily = safeToSpendPerDay(BillSchedule.today());
        return out.append("],\"netWorth\":").append(quote(netWorth.toPlainString()))
            .append(",\"safeToSpendPerDay\":").append(quote(safeDaily.toPlainString())).append('}').toString();
    }
}
