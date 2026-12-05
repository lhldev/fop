package my.um.fop.service;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import my.um.fop.exception.EntityNotFoundException;
import my.um.fop.model.Budget;
import my.um.fop.model.FinanceFields;
import my.um.fop.model.Transaction;
import my.um.fop.repository.LedgerState;

import static my.um.fop.util.Json.quote;

/**
 * Proactive financial assistant: budget threshold alerts on ledger mutations,
 * unusually large expense explanations, weekly/monthly reviews and what-if previews.
 *
 * All decisions, BigDecimal arithmetic, deduplication and persistence live in this
 * class. The feed survives restarts through data/assistant.txt:
 *   ALERT|ID|CREATED_AT|KIND|TITLE|BODY|TRANSACTION_ID|DATA|READ|DISMISSED
 *   STATE|KEY|VALUE (one line per preference or delivered-review marker)
 * An absent file loads silently (legacy data directories keep working) and unknown
 * record types are skipped. Loading historical records never replays alerts:
 * alerts are created only by evaluateMutation() on successful live mutations.
 */
public final class AssistantService {
    public static final String KIND_BUDGET = "BUDGET_ALERT";
    public static final String KIND_ANOMALY = "UNUSUAL_EXPENSE";
    public static final String KIND_OVER = "OVER_BUDGET";
    public static final String KIND_WEEKLY = "WEEKLY_REVIEW";
    public static final String KIND_MONTHLY = "MONTHLY_REVIEW";

    /** A date override so acceptance tests can pin "today"; the product calendar is Malaysian. */
    private volatile LocalDate todayOverride;
    private File file;
    private final LedgerService ledger;

    private AssistantMessage[] messages = new AssistantMessage[8];
    private int count;
    private String lastSaveError;

    private String weeklyOptIn = "false";
    private String monthlyOptIn = "false";
    private String lastWeeklyDelivered = "";
    private String lastMonthlyDelivered = "";

    public AssistantService(File dataDirectory, LedgerService ledger) {
        this.file = new File(dataDirectory, "assistant.txt");
        this.ledger = ledger;
        load();
    }

    /**
     * Switches the feed to another data directory for persona demos: the in-memory feed is
     * cleared and reloaded from the new directory's assistant.txt, so each persona carries its
     * own alerts and the operator's feed stays untouched in their own directory.
     */
    public synchronized void retarget(File dataDirectory) {
        this.file = new File(dataDirectory, "assistant.txt");
        messages = new AssistantMessage[8];
        count = 0;
        weeklyOptIn = "false";
        monthlyOptIn = "false";
        lastWeeklyDelivered = "";
        lastMonthlyDelivered = "";
        load();
    }

    public LocalDate today() {
        LocalDate override = todayOverride;
        return override != null ? override : LocalDate.now(java.time.ZoneId.of("Asia/Kuala_Lumpur"));
    }

    public void setTodayOverride(String iso) {
        todayOverride = iso == null || iso.trim().isEmpty()
            ? null
            : LocalDate.parse(iso.trim(), DateTimeFormatter.ISO_LOCAL_DATE);
    }

    /* ============================================================
       Message feed
       ============================================================ */

    /** Newest first. Polling this endpoint never calls the live model. */
    public synchronized String feed() {
        StringBuilder out = new StringBuilder("{\"lastSaveError\":").append(quote(lastSaveError)).append(",\"today\":").append(quote(today().toString()))
            .append(",\"unread\":").append(unreadCount())
            .append(",\"settings\":{\"weeklyReview\":").append(weeklyOptIn)
            .append(",\"monthlyReview\":").append(monthlyOptIn)
            .append("},\"messages\":[");
        int shown = 0;
        for (int i = count - 1; i >= 0; i--) {
            AssistantMessage m = messages[i];
            if (m.dismissed) continue;
            if (shown > 0) out.append(',');
            out.append(m.toJson());
            shown++;
        }
        return out.append("]}").toString();
    }

    public synchronized int unreadCount() {
        int n = 0;
        for (int i = 0; i < count; i++) {
            if (!messages[i].read && !messages[i].dismissed) n++;
        }
        return n;
    }

    public synchronized String markRead(String id) {
        find(id).read = true;
        persist();
        return "{\"read\":" + quote(id) + ",\"unread\":" + unreadCount() + "}";
    }

    public synchronized String markAllRead() {
        for (int i = 0; i < count; i++) messages[i].read = true;
        persist();
        return "{\"readAll\":true,\"unread\":0}";
    }

    public synchronized String dismiss(String id) {
        AssistantMessage m = find(id);
        m.dismissed = true;
        m.read = true;
        persist();
        return "{\"dismissed\":" + quote(id) + ",\"unread\":" + unreadCount() + "}";
    }

    private AssistantMessage find(String id) {
        for (int i = 0; i < count; i++) {
            if (messages[i].id.equals(id)) return messages[i];
        }
        throw new EntityNotFoundException("Unknown assistant message: " + id);
    }

    /* ============================================================
       Mutation alerts — called only after a successful commit
       ============================================================ */

    /**
     * Evaluates one committed expense mutation. beforeSpend is the category total for
     * the transaction's (category, month) on the pre-mutation ledger; afterSpend adds
     * the new amount. Returns at most one alert: over-budget beats threshold, and an
     * entry that is both over threshold and unusually large becomes one combined
     * message. Failed or cancelled transactions never reach this method.
     */
    public synchronized String[] evaluateMutation(Transaction tx, BigDecimal beforeSpend, BigDecimal afterSpend) {
        if (!tx.isExpense()) return new String[0];
        Budget budget = matchBudget(tx);
        String budgetAlert = null;
        boolean over = false;
        if (budget != null) {
            BigDecimal threshold = budget.monthlyLimit.multiply(BigDecimal.valueOf(budget.alertThresholdPct))
                .divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
            boolean wasAtOrAbove = beforeSpend.compareTo(threshold) >= 0;
            boolean wasOver = beforeSpend.compareTo(budget.monthlyLimit) > 0;
            boolean nowOver = afterSpend.compareTo(budget.monthlyLimit) > 0;
            boolean nowAtOrAbove = afterSpend.compareTo(threshold) >= 0;
            if (nowOver && !wasOver) {
                budgetAlert = budgetBody(budget, afterSpend);
                over = true;
            } else if (nowAtOrAbove && !wasAtOrAbove) {
                budgetAlert = budgetBody(budget, afterSpend);
            }
        }
        String anomalyExplanation = anomalyBody(tx);
        if (budgetAlert == null && anomalyExplanation == null) return new String[0];

        String kind;
        String title;
        StringBuilder body = new StringBuilder();
        boolean combined = budgetAlert != null && anomalyExplanation != null;
        if (combined) {
            kind = over ? KIND_OVER : KIND_BUDGET;
            title = (over ? "Over " : budget.alertThresholdPct + "% of ") + tx.category + " budget · unusually large";
            body.append(budgetAlert).append("\nAlso, this purchase is unusually large for ").append(tx.category)
                .append(": ").append(anomalyExplanation);
        } else if (budgetAlert != null) {
            kind = over ? KIND_OVER : KIND_BUDGET;
            title = (over ? "Over " : budget.alertThresholdPct + "% of ") + tx.category + " budget used";
            body.append(budgetAlert);
        } else {
            kind = KIND_ANOMALY;
            title = "Unusually large " + tx.category + " expense";
            body.append("RM").append(tx.amount.toPlainString()).append(" on ").append(tx.description.isEmpty() ? tx.category : tx.description)
                .append(" stands out. ").append(anomalyExplanation);
        }

        String id = stableId(kind, tx, budget);
        String data = alertData(tx, budget, afterSpend, over, combined);
        store(id, kind, title, body.toString(), tx.id, data);
        return new String[] {id};
    }

    private String budgetBody(Budget budget, BigDecimal spent) {
        BigDecimal limit = budget.monthlyLimit;
        boolean over = spent.compareTo(limit) > 0;
        StringBuilder text = new StringBuilder("You've used RM").append(spent.toPlainString()).append(" of your RM")
            .append(limit.toPlainString()).append(" ").append(budget.category).append(" budget");
        if (over) {
            text.append(" — RM").append(spent.subtract(limit).toPlainString()).append(" over budget.");
        } else {
            text.append(".");
        }
        LocalDate today = today();
        boolean currentMonth = YearMonth.from(today).equals(budget.month);
        if (!over && currentMonth) {
            BigDecimal remaining = limit.subtract(spent);
            if (remaining.signum() > 0) {
                int daysLeft = daysThroughMonthEnd(today);
                if (daysLeft > 0) {
                    BigDecimal perDay = remaining.divide(BigDecimal.valueOf(daysLeft), 2, RoundingMode.FLOOR);
                    text.append(" You have RM").append(remaining.toPlainString()).append(" left for ")
                        .append(daysLeft).append(daysLeft == 1 ? " day" : " days").append(", or RM")
                        .append(perDay.toPlainString()).append(" per day including today.");
                }
            }
        }
        return text.toString();
    }

    /** Explanation text using the same 2x-category-average comparison AnalyticsService performs. */
    private String anomalyBody(Transaction tx) {
        LedgerState state = ledger.snapshot();
        BigDecimal total = new BigDecimal("0.00");
        int entries = 0;
        for (int i = 0; i < state.transactions.size(); i++) {
            Transaction t = state.transactions.at(i);
            if (t.isExpense() && t.category.equalsIgnoreCase(tx.category)) {
                total = total.add(t.amount);
                entries++;
            }
        }
        if (entries == 0) return null;
        // The exact comparison flagged() makes: amount * count > total * 2 (total includes this entry).
        if (tx.amount.multiply(BigDecimal.valueOf(entries)).compareTo(total.multiply(new BigDecimal("2"))) <= 0) {
            return null;
        }
        BigDecimal average = total.divide(BigDecimal.valueOf(entries), 2, RoundingMode.HALF_UP);
        return "Your " + tx.category + " entries average RM" + average.toPlainString()
            + " (" + entries + " entries including this one), so this is more than double the average.";
    }

    private Budget matchBudget(Transaction tx) {
        LedgerState state = ledger.snapshot();
        YearMonth month = YearMonth.from(tx.date);
        for (int i = 0; i < state.budgets.size(); i++) {
            Budget b = state.budgets.at(i);
            if (b.matches(tx.category, month)) return b;
        }
        return null;
    }

    private String alertData(Transaction tx, Budget budget, BigDecimal spent, boolean over, boolean combined) {
        StringBuilder data = new StringBuilder("{");
        if (budget != null) {
            BigDecimal remaining = budget.monthlyLimit.subtract(spent).max(BigDecimal.ZERO);
            String daily = "";
            LocalDate today = today();
            if (!over && YearMonth.from(today).equals(budget.month) && remaining.signum() > 0) {
                int daysLeft = daysThroughMonthEnd(today);
                if (daysLeft > 0) {
                    daily = remaining.divide(BigDecimal.valueOf(daysLeft), 2, RoundingMode.FLOOR).toPlainString();
                }
            }
            data.append("\"category\":").append(quote(budget.category))
                .append(",\"month\":").append(quote(budget.month.toString()))
                .append(",\"limit\":").append(quote(budget.monthlyLimit.toPlainString()))
                .append(",\"spent\":").append(quote(spent.toPlainString()))
                .append(",\"remaining\":").append(quote(remaining.toPlainString()))
                .append(",\"daily\":").append(quote(daily))
                .append(",\"thresholdPct\":").append(budget.alertThresholdPct)
                .append(",\"over\":").append(over);
        } else {
            data.append("\"category\":").append(quote(tx.category));
        }
        return data.append(",\"transactionId\":").append(quote(tx.id))
            .append(",\"combined\":").append(combined).append('}').toString();
    }

    private static int daysThroughMonthEnd(LocalDate today) {
        return (int) (YearMonth.from(today).atEndOfMonth().toEpochDay() - today.toEpochDay()) + 1;
    }

    private static String stableId(String kind, Transaction tx, Budget budget) {
        return prefixFor(kind) + sha256Hex(kind + "|" + tx.id + "|" + (budget == null ? "" : budget.month.toString()));
    }

    private static String prefixFor(String kind) {
        if (KIND_ANOMALY.equals(kind)) return "anom-";
        if (KIND_OVER.equals(kind)) return "over-";
        if (KIND_WEEKLY.equals(kind)) return "weekly-";
        if (KIND_MONTHLY.equals(kind)) return "monthly-";
        return "alert-";
    }

    /* ============================================================
       Reviews
       ============================================================ */

    public synchronized String settings() {
        return "{\"settings\":{\"weeklyReview\":" + weeklyOptIn + ",\"monthlyReview\":" + monthlyOptIn + "}}";
    }

    public synchronized String setSettings(String weekly, String monthly) {
        if (weekly != null) weeklyOptIn = String.valueOf(Boolean.parseBoolean(weekly));
        if (monthly != null) monthlyOptIn = String.valueOf(Boolean.parseBoolean(monthly));
        persist();
        return settings();
    }

    /**
     * On the next visit after a period closes, delivers at most one review per enabled
     * kind for the latest completed Monday–Sunday week / calendar month. Delivery
     * state is persisted, so refreshes, reloads and JVM restarts never repeat a
     * delivered review. When the previous period had no spending, comparisons use RM
     * amounts only (no percentages).
     */
    public synchronized String checkReviews() {
        LocalDate today = today();
        boolean deliveredWeekly = false;
        boolean deliveredMonthly = false;
        String weeklyId = "";
        String monthlyId = "";
        if (Boolean.parseBoolean(weeklyOptIn)) {
            WeekWindow week = latestCompletedWeek(today);
            weeklyId = "weekly-" + week.start + "_" + week.end;
            if (!lastWeeklyDelivered.equals(weeklyId)) {
                String body = reviewBody(week.start, week.end);
                if (body != null) {
                    store(weeklyId, KIND_WEEKLY, "Weekly review · " + week.label, body, "",
                        "{\"period\":\"" + week.start + "_" + week.end + "\"}");
                    deliveredWeekly = true;
                }
                lastWeeklyDelivered = weeklyId; // empty periods count as seen — nothing to review
            }
        }
        if (Boolean.parseBoolean(monthlyOptIn)) {
            YearMonth month = latestCompletedMonth(today);
            monthlyId = "monthly-" + month;
            if (!lastMonthlyDelivered.equals(monthlyId)) {
                PeriodTotals totals = totalsFor(ledger.snapshot(), month.atDay(1), month.atEndOfMonth());
                PeriodTotals previous = totalsFor(ledger.snapshot(), month.minusMonths(1).atDay(1), month.minusMonths(1).atEndOfMonth());
                if (totals.entries > 0 || previous.entries > 0) {
                    store(monthlyId, KIND_MONTHLY, "Monthly review · " + month,
                        comparisonText(totals, previous, month.toString()), "",
                        "{\"period\":\"" + month + "\"}");
                    deliveredMonthly = true;
                }
                lastMonthlyDelivered = monthlyId;
            }
        }
        persist();
        return "{\"deliveredWeekly\":" + deliveredWeekly + ",\"deliveredMonthly\":" + deliveredMonthly
            + ",\"weeklyPeriod\":" + quote(weeklyId) + ",\"monthlyPeriod\":" + quote(monthlyId) + "}";
    }

    private String reviewBody(LocalDate start, LocalDate end) {
        LedgerState state = ledger.snapshot();
        PeriodTotals totals = totalsFor(state, start, end);
        PeriodTotals previous = totalsFor(state, start.minusDays(7), end.minusDays(7));
        if (totals.entries == 0 && previous.entries == 0) return null;
        return comparisonText(totals, previous, start + " to " + end);
    }

    /** Latest fully-closed Monday–Sunday week strictly before `today`. */
    private static WeekWindow latestCompletedWeek(LocalDate today) {
        LocalDate thisMonday = today.with(DayOfWeek.MONDAY);
        LocalDate monday = today.isAfter(thisMonday) ? thisMonday : thisMonday.minusWeeks(1);
        // A week is completed only once its Sunday has passed.
        if (!today.isAfter(monday.plusDays(6))) monday = monday.minusWeeks(1);
        return new WeekWindow(monday, monday.plusDays(6));
    }

    private static YearMonth latestCompletedMonth(LocalDate today) {
        return YearMonth.from(today).minusMonths(1);
    }

    private static final class WeekWindow {
        final LocalDate start, end;
        final String label;
        WeekWindow(LocalDate start, LocalDate end) {
            this.start = start;
            this.end = end;
            DateTimeFormatter fmt = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH);
            this.label = start.format(fmt) + " – " + end.format(fmt);
        }
    }

    private static final class PeriodTotals {
        BigDecimal expense = new BigDecimal("0.00");
        BigDecimal income = new BigDecimal("0.00");
        int entries;
        String topCategory = "";
        BigDecimal topCategoryAmount = new BigDecimal("0.00");
    }

    private static PeriodTotals totalsFor(LedgerState state, LocalDate start, LocalDate end) {
        PeriodTotals result = new PeriodTotals();
        String[] categories = new String[state.transactions.size()];
        BigDecimal[] amounts = new BigDecimal[state.transactions.size()];
        int used = 0;
        for (int i = 0; i < state.transactions.size(); i++) {
            Transaction tx = state.transactions.at(i);
            if (tx.date.isBefore(start) || tx.date.isAfter(end)) continue;
            result.entries++;
            if (tx.isExpense()) {
                result.expense = result.expense.add(tx.amount);
                int idx = -1;
                for (int j = 0; j < used; j++) {
                    if (categories[j].equalsIgnoreCase(tx.category)) { idx = j; break; }
                }
                if (idx < 0) {
                    categories[used] = tx.category;
                    amounts[used] = new BigDecimal("0.00");
                    idx = used++;
                }
                amounts[idx] = amounts[idx].add(tx.amount);
            } else if (tx.isIncome()) {
                result.income = result.income.add(tx.amount);
            }
        }
        for (int j = 0; j < used; j++) {
            if (amounts[j].compareTo(result.topCategoryAmount) > 0) {
                result.topCategoryAmount = amounts[j];
                result.topCategory = categories[j];
            }
        }
        return result;
    }

    private static String comparisonText(PeriodTotals current, PeriodTotals previous, String periodLabel) {
        StringBuilder out = new StringBuilder("Your ").append(periodLabel).append(" in review.\n");
        out.append("Spending: RM").append(current.expense.toPlainString());
        if (previous.expense.signum() > 0) {
            BigDecimal delta = current.expense.subtract(previous.expense);
            if (delta.signum() > 0) {
                BigDecimal pct = delta.multiply(new BigDecimal("100")).divide(previous.expense, 0, RoundingMode.HALF_UP);
                out.append(" (up RM").append(delta.toPlainString()).append(", ").append(pct.toPlainString()).append("% more)");
            } else if (delta.signum() < 0) {
                BigDecimal pct = delta.negate().multiply(new BigDecimal("100")).divide(previous.expense, 0, RoundingMode.HALF_UP);
                out.append(" (down RM").append(delta.negate().toPlainString()).append(", ").append(pct.toPlainString()).append("% less)");
            } else {
                out.append(" (level with the previous period)");
            }
        } else if (previous.entries > 0) {
            out.append(" (previous period had no spending)");
        } else {
            out.append(" — first period with records");
        }
        out.append("\nIncome: RM").append(current.income.toPlainString());
        if (!current.topCategory.isEmpty()) {
            out.append("\nTop category: ").append(current.topCategory)
                .append(" at RM").append(current.topCategoryAmount.toPlainString());
        }
        if (current.entries == 0) {
            out.append("\nNo entries recorded this period.");
        }
        return out.toString();
    }

    /* ============================================================
       What-if preview (no transaction created, ledger unchanged)
       ============================================================ */

    public synchronized String preview(String category, String amount) {
        return preview(category, amount, "");
    }

    public synchronized String preview(String category, String amount, String period) {
        BigDecimal add = FinanceFields.money(amount);
        if (add.signum() <= 0) throw new IllegalArgumentException("Preview amount must be positive.");
        LedgerState state = ledger.snapshot();
        LocalDate today = today();
        YearMonth month = period == null || period.isBlank() ? YearMonth.from(today) : YearMonth.parse(period);
        Budget budget = null;
        for (int i = 0; i < state.budgets.size(); i++) {
            Budget b = state.budgets.at(i);
            if (b.matches(category, month)) { budget = b; break; }
        }
        if (budget == null) throw new EntityNotFoundException("No budget for " + category + " in " + month + ".");
        BigDecimal spent = new BigDecimal("0.00");
        for (int i = 0; i < state.transactions.size(); i++) {
            Transaction tx = state.transactions.at(i);
            if (tx.isExpense() && tx.category.equalsIgnoreCase(category) && YearMonth.from(tx.date).equals(month)) {
                spent = spent.add(tx.amount);
            }
        }
        BigDecimal after = spent.add(add);
        BigDecimal remaining = budget.monthlyLimit.subtract(after);
        boolean over = remaining.signum() < 0;
        BigDecimal balance = remaining.max(BigDecimal.ZERO);
        BigDecimal daily = null;
        int daysLeft = 0;
        if (!over && month.equals(YearMonth.from(today))) {
            daysLeft = daysThroughMonthEnd(today);
            if (daysLeft > 0) daily = balance.divide(BigDecimal.valueOf(daysLeft), 2, RoundingMode.FLOOR);
        }
        return "{\"preview\":true,\"category\":" + quote(category)
            + ",\"month\":" + quote(month.toString())
            + ",\"hypotheticalAmount\":" + quote(add.toPlainString())
            + ",\"spentBefore\":" + quote(spent.toPlainString())
            + ",\"spentAfter\":" + quote(after.toPlainString())
            + ",\"limit\":" + quote(budget.monthlyLimit.toPlainString())
            + ",\"remainingAfter\":" + quote(remaining.toPlainString())
            + ",\"balance\":" + quote(balance.toPlainString())
            + ",\"overBudget\":" + over
            + ",\"daysRemaining\":" + daysLeft
            + ",\"dailyAllowance\":" + (daily == null ? "null" : quote(daily.toPlainString()))
            + ",\"message\":" + quote(previewMessage(category, add, after, budget, remaining, daily, daysLeft))
            + "}";
    }

    private static String previewMessage(String category, BigDecimal add, BigDecimal after, Budget budget,
                                         BigDecimal remaining, BigDecimal daily, int daysLeft) {
        StringBuilder m = new StringBuilder("Preview — no transaction recorded. Spending RM").append(add.toPlainString());
        if (remaining.signum() < 0) {
            m.append(" would take ").append(category).append(" to RM").append(after.toPlainString())
                .append(" of RM").append(budget.monthlyLimit.toPlainString())
                .append(", RM").append(remaining.negate().toPlainString()).append(" over budget.");
        } else {
            m.append(" would leave RM").append(remaining.toPlainString()).append(" in your ")
                .append(category).append(" budget");
            if (daily != null && daysLeft > 0) {
                m.append(", or RM").append(daily.toPlainString()).append(" per day for the same ")
                    .append(daysLeft).append(daysLeft == 1 ? " day" : " days").append(" including today.");
            } else {
                m.append(".");
            }
        }
        return m.toString();
    }

    /* ============================================================
       Storage
       ============================================================ */

    private void store(String id, String kind, String title, String body, String transactionId, String data) {
        for (int i = 0; i < count; i++) {
            if (messages[i].id.equals(id)) return; // stable IDs: never duplicate a delivered message
        }
        AssistantMessage m = new AssistantMessage(id, Instant.now().toString(), kind, title, body,
            transactionId, data, false, false);
        if (count == messages.length) {
            AssistantMessage[] larger = new AssistantMessage[count * 2];
            for (int i = 0; i < count; i++) larger[i] = messages[i];
            messages = larger;
        }
        messages[count++] = m;
        persist();
    }

    private void load() {
        if (!file.isFile()) return; // legacy data directories load successfully
        try (BufferedReader in = new BufferedReader(
                 new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            while ((line = in.readLine()) != null) {
                if (line.isBlank()) continue;
                String[] f = line.split("\\|", -1);
                if ("ALERT".equals(f[0]) && f.length >= 8) {
                    AssistantMessage m = new AssistantMessage(f[1], f[2], f[3], unescape(f[4]), unescape(f[5]), f[6], unescape(f[7]),
                        "true".equals(f.length > 8 ? f[8] : "false"), "true".equals(f.length > 9 ? f[9] : "false"));
                    if (count == messages.length) {
                        AssistantMessage[] larger = new AssistantMessage[count * 2];
                        for (int i = 0; i < count; i++) larger[i] = messages[i];
                        messages = larger;
                    }
                    messages[count++] = m;
                } else if ("STATE".equals(f[0]) && f.length >= 3) {
                    applyState(f[1], f[2]);
                } // unknown record types are skipped so older/newer formats stay loadable
            }
        } catch (IOException | RuntimeException ex) {
            throw new my.um.fop.exception.FinanceException(422, "Assistant feed load failed: " + ex.getMessage());
        }
    }

    private void applyState(String key, String value) {
        if ("weeklyOptIn".equals(key)) weeklyOptIn = value;
        else if ("monthlyOptIn".equals(key)) monthlyOptIn = value;
        else if ("lastWeeklyDelivered".equals(key)) lastWeeklyDelivered = value;
        else if ("lastMonthlyDelivered".equals(key)) lastMonthlyDelivered = value;
    }

    /** Atomic save: write .tmp, fsync, rename with a stream-copy fallback. */
    private synchronized void persist() {
        try {
            File tmp = new File(file.getParentFile(), "assistant.txt.tmp");
            try (FileOutputStream stream = new FileOutputStream(tmp);
                 BufferedWriter out = new BufferedWriter(new OutputStreamWriter(stream, StandardCharsets.UTF_8))) {
                for (int i = 0; i < count; i++) {
                    AssistantMessage m = messages[i];
                    out.write(String.join("|", "ALERT", m.id, m.createdAt, m.kind,
                        escape(m.title), escape(m.body), m.transactionId, escape(m.data),
                        Boolean.toString(m.read), Boolean.toString(m.dismissed)));
                    out.newLine();
                }
                writeState(out, "weeklyOptIn", weeklyOptIn);
                writeState(out, "monthlyOptIn", monthlyOptIn);
                writeState(out, "lastWeeklyDelivered", lastWeeklyDelivered);
                writeState(out, "lastMonthlyDelivered", lastMonthlyDelivered);
                out.flush();
                stream.getFD().sync();
            }
            try {
                java.nio.file.Files.move(tmp.toPath(), file.toPath(),
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } catch (java.nio.file.AtomicMoveNotSupportedException ex) {
                java.nio.file.Files.move(tmp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            lastSaveError = null;
        } catch (IOException ex) {
            count = 0;
            weeklyOptIn = "false";
            monthlyOptIn = "false";
            lastWeeklyDelivered = "";
            lastMonthlyDelivered = "";
            lastSaveError = ex.getMessage();
            load();
            throw new my.um.fop.exception.FinanceException(500, "Assistant feed save failed: " + ex.getMessage());
        }
    }

    /** Bodies legitimately span lines and may contain pipes; escape record separators for the flat file. */
    private static String escape(String value) {
        return value.replace("\\", "\\\\").replace("|", "\\p").replace("\r\n", "\n").replace("\r", "\n").replace("\n", "\\n");
    }

    private static String unescape(String value) {
        return value.replace("\\p", "|").replace("\\n", "\n").replace("\\\\", "\\");
    }

    private static void writeState(BufferedWriter out, String key, String value) throws IOException {
        out.write(String.join("|", "STATE", key, value));
        out.newLine();
    }

    private static String sha256Hex(String input) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                hex.append(Character.forDigit((b & 0xff) >>> 4, 16));
                hex.append(Character.forDigit(b & 0x0f, 16));
            }
            return hex.substring(0, 16);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("Java must support SHA-256.", ex);
        }
    }

    /** One feed item. Bodies are plain text; data is a compact JSON object. */
    private static final class AssistantMessage {
        final String id, createdAt, kind, title, body, transactionId, data;
        boolean read, dismissed;

        AssistantMessage(String id, String createdAt, String kind, String title, String body,
                         String transactionId, String data, boolean read, boolean dismissed) {
            this.id = id;
            this.createdAt = createdAt;
            this.kind = kind;
            this.title = title;
            this.body = body;
            this.transactionId = transactionId;
            this.data = data;
            this.read = read;
            this.dismissed = dismissed;
        }

        String toJson() {
            return "{\"id\":" + quote(id) + ",\"kind\":" + quote(kind) + ",\"title\":" + quote(title)
                + ",\"body\":" + quote(body) + ",\"transactionId\":" + quote(transactionId)
                + ",\"data\":" + data + ",\"read\":" + read + ",\"dismissed\":" + dismissed
                + ",\"createdAt\":" + quote(createdAt) + "}";
        }
    }
}
