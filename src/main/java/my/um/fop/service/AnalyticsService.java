package my.um.fop.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import my.um.fop.model.Account;
import my.um.fop.model.Budget;
import my.um.fop.model.Transaction;
import my.um.fop.repository.LedgerState;
import static my.um.fop.util.Json.quote;

/** Aggregates the current ledger using MYR decimals and bounded arrays. Transfers are internal cash movements. */
public final class AnalyticsService {
    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final BigDecimal TWO = new BigDecimal("2");
    private static final BigDecimal ZERO = new BigDecimal("0.00");

    public static final class BudgetSnapshot {
        public final String category;
        public final String month;
        public final String spent;
        public final String limit;
        public final String remaining;
        public final String thresholdPct;
        public final String burnRatePct;
        public final boolean overBudget;
        public final boolean thresholdReached;

        private BudgetSnapshot(String category, String month, BigDecimal spent, BigDecimal limit,
            int thresholdPct, BigDecimal burnRatePct, boolean overBudget, boolean thresholdReached) {
            this.category = category;
            this.month = month;
            this.spent = spent.setScale(2, RoundingMode.HALF_UP).toPlainString();
            this.limit = limit.setScale(2, RoundingMode.HALF_UP).toPlainString();
            this.remaining = limit.subtract(spent).setScale(2, RoundingMode.HALF_UP).toPlainString();
            this.thresholdPct = Integer.toString(thresholdPct);
            this.burnRatePct = burnRatePct.toPlainString();
            this.overBudget = overBudget;
            this.thresholdReached = thresholdReached;
        }

        public String offlineAnswer() {
            StringBuilder answer = new StringBuilder(category).append(" budget for ").append(month)
                .append(": spent RM ").append(spent).append(" of RM ").append(limit).append(". ");
            if (overBudget) {
                answer.append("You are RM ").append(new BigDecimal(remaining).negate().toPlainString())
                    .append(" over budget. ");
            } else {
                answer.append("You have RM ").append(remaining).append(" remaining. ");
            }
            answer.append(burnRatePct).append("% used. Alert threshold is ").append(thresholdPct).append("%, ");
            answer.append(thresholdReached ? "and it has been reached." : "and it has not been reached.");
            return answer.toString();
        }

        public String promptContext() {
            return "Authoritative current ledger data for the selected budget. Category: " + category
                + ". Month: " + month + ". Spent MYR: " + spent + ". Limit MYR: " + limit
                + ". Remaining MYR: " + remaining + ". Usage percent: " + burnRatePct
                + ". Alert threshold percent: " + thresholdPct + ". Over budget: " + overBudget
                + ". Threshold reached: " + thresholdReached
                + ". Use these exact figures and do not calculate them from conversation history.";
        }
    }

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
    private final BigDecimal[] budgetSpend;

    public AnalyticsService(LedgerState state) {
        this.state = state;
        categories = new Groups(state.transactions.size());
        months = new Groups(state.transactions.size());
        accountTypes = new Groups(state.accounts.size());
        budgetSpend = new BigDecimal[state.budgets.size()];
        for (int i = 0; i < budgetSpend.length; i++) budgetSpend[i] = ZERO;
        for (int i = 0; i < state.transactions.size(); i++) {
            Transaction tx = state.transactions.at(i);
            YearMonth month = YearMonth.from(tx.date);
            Total flow = months.group(month.toString());
            if (tx.isExpense()) {
                Total category = categories.group(tx.category);
                category.count++;
                category.amount = category.amount.add(tx.amount);
                flow.amount = flow.amount.add(tx.amount);
                int budget = budgetIndex(tx.category, month);
                if (budget >= 0) budgetSpend[budget] = budgetSpend[budget].add(tx.amount);
            } else if (tx.isIncome()) flow.income = flow.income.add(tx.amount);
        }
        for (int i = 0; i < state.accounts.size(); i++) {
            Account account = state.accounts.at(i);
            Total total = accountTypes.group(account.getRecordType());
            total.count++;
            total.amount = total.amount.add(account.balance());
        }
    }

    private int budgetIndex(String category, YearMonth month) {
        for (int i = 0; i < state.budgets.size(); i++) if (state.budgets.at(i).matches(category, month)) return i;
        return -1;
    }

    public boolean exceedsBudget(Transaction next) {
        int index = budgetIndex(next.category, YearMonth.from(next.date));
        return index >= 0 && budgetSpend[index].add(next.amount).compareTo(state.budgets.at(index).monthlyLimit) > 0;
    }

    /** Remaining allowance in this category after posted expenses and any reserved bills. */
    public BigDecimal remainingBudget(int index, BigDecimal unpaidBills) {
        Budget budget = state.budgets.at(index);
        BigDecimal remaining = budget.monthlyLimit.subtract(budgetSpend[index]);
        if (budget.category.equalsIgnoreCase("Bills")) remaining = remaining.subtract(unpaidBills);
        return remaining.max(ZERO);
    }

    public boolean flagged(Transaction tx) {
        if (!tx.isExpense()) return false;
        if (tx.flagged) return true;
        Total category = categories.find(tx.category);
        if (tx.amount.multiply(BigDecimal.valueOf(category.count)).compareTo(category.amount.multiply(TWO)) > 0) return true;
        int index = budgetIndex(tx.category, YearMonth.from(tx.date));
        if (index < 0) return false;
        Budget budget = state.budgets.at(index);
        return budgetSpend[index].multiply(HUNDRED).compareTo(budget.monthlyLimit.multiply(BigDecimal.valueOf(budget.alertThresholdPct))) >= 0;
    }

    public BudgetSnapshot budgetSnapshot(String budgetId, String month) {
        if (budgetId == null || month == null || month.isEmpty()) return null;
        YearMonth selectedMonth = YearMonth.parse(month);
        for (int i = 0; i < state.budgets.size(); i++) {
            Budget budget = state.budgets.at(i);
            if (!budget.id().equals(budgetId) || !budget.month.toString().equals(selectedMonth.toString())) continue;
            BigDecimal spent = budgetSpend[i];
            BigDecimal usage = spent.multiply(HUNDRED).divide(budget.monthlyLimit, 2, RoundingMode.HALF_UP);
            boolean overBudget = spent.compareTo(budget.monthlyLimit) > 0;
            boolean thresholdReached = spent.multiply(HUNDRED).compareTo(
                budget.monthlyLimit.multiply(BigDecimal.valueOf(budget.alertThresholdPct))) >= 0;
            return new BudgetSnapshot(budget.category, selectedMonth.toString(), spent, budget.monthlyLimit,
                budget.alertThresholdPct, usage, overBudget, thresholdReached);
        }
        return null;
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
        for (int i = 0; i < budgetSpend.length; i++) {
            Budget b = state.budgets.at(i);
            if (!month.isEmpty() && !b.month.toString().equals(month)) continue;
            BigDecimal pct = budgetSpend[i].multiply(HUNDRED).divide(b.monthlyLimit, 2, RoundingMode.HALF_UP);
            if (!firstBudget) out.append(',');
            firstBudget = false;
            out.append("{\"id\":").append(quote(b.id)).append(",\"category\":").append(quote(b.category))
                .append(",\"month\":").append(quote(b.month.toString())).append(",\"monthlyLimit\":").append(quote(b.monthlyLimit.toPlainString()))
                .append(",\"spent\":").append(quote(budgetSpend[i].toPlainString())).append(",\"alertThresholdPct\":").append(b.alertThresholdPct)
                .append(",\"burnRatePct\":").append(pct.toPlainString())
                .append(",\"overBudget\":").append(budgetSpend[i].compareTo(b.monthlyLimit) > 0).append('}');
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
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Kuala_Lumpur"));
        return out.append("],\"netWorth\":").append(quote(netWorth.toPlainString()))
            .append(",\"safeToSpend\":").append(safeToSpendJson(today))
            .append(",\"benchmark\":").append(StudentFinance.benchmark(state, month.isEmpty() ? YearMonth.from(today) : YearMonth.parse(month)))
            .append(",\"activeStudyLoan\":").append(StudentFinance.activeStudyLoan(state))
            .append(",\"relief\":").append(StudentFinance.relief(state, today)).append('}').toString();
    }

    /**
     * Current-month cash estimate for Malaysian local time. Stablecoin is excluded; savings reserves
     * and any other polymorphic minimum balance remain unavailable. The daily figure is rounded down
     * to a whole ringgit and the remaining-day count includes today.
     */
    public String safeToSpendJson(LocalDate today) {
        if (today == null) throw new IllegalArgumentException("A safe-to-spend date is required.");
        BigDecimal available = ZERO, liquidBalance = ZERO;
        for (int i = 0; i < state.accounts.size(); i++) {
            Account account = state.accounts.at(i);
            String type = account.getRecordType();
            if ("SAVINGS".equals(type) || "STUDENT_EWALLET".equals(type)) {
                liquidBalance = liquidBalance.add(account.balance());
                BigDecimal spendable = account.balance().subtract(account.minimumBalance()).subtract(state.reservedForGoals(account.id));
                if (spendable.signum() > 0) available = available.add(spendable);
            }
        }
        YearMonth month = YearMonth.from(today);
        int daysRemaining = month.lengthOfMonth() - today.getDayOfMonth() + 1;
        BigDecimal daily = available.divide(BigDecimal.valueOf(daysRemaining), 2, RoundingMode.FLOOR);
        return "{\"month\":" + quote(month.toString())
            + ",\"asOf\":" + quote(today.toString())
            + ",\"liquidBalance\":" + quote(liquidBalance.toPlainString())
            + ",\"liquidSpendable\":" + quote(available.setScale(2, RoundingMode.HALF_UP).toPlainString())
            + ",\"daysRemaining\":" + daysRemaining
            + ",\"safeDailySpend\":" + quote(available.divide(BigDecimal.valueOf(daysRemaining), 2, RoundingMode.HALF_UP).toPlainString())
            + ",\"dailyLimit\":" + quote(daily.toPlainString()) + "}";
    }
}
