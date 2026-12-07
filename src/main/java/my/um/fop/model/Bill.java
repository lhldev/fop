package my.um.fop.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import static my.um.fop.util.Json.quote;

/**
 * A scheduled bill the student must pay. One-time bills fall on a single due date; monthly
 * bills repeat every month, clamped to the last day of shorter months while remembering the
 * original scheduled day. Scheduling a bill never creates an expense or moves money.
 *
 * <p>Recurrence identity: an occurrence belongs to one bill series and one month, so a
 * (bill id, YYYY-MM) pair is stable across reloads, JVM restarts and month re-opens. The
 * day-of-month used for a short month is derived, never persisted, so 31 January 2027
 * recurs on 28 February 2027 and again on 31 March 2027 without any stored duplicates.</p>
 *
 * <p>Series end: a monthly bill may carry a {@code lastMonth} bound (inclusive) so an edit
 * can cap one series and start another, keeping exactly one occurrence per month. A null
 * {@code lastMonth} means the series is open-ended. Splitting a series re-keys its payment
 * links to the new series id so every (bill, month) occurrence stays paid exactly once.</p>
 */
public final class Bill implements FinanceRecord {
    public final String id, name;
    public final boolean monthly;
    public final BigDecimal amount;
    public final LocalDate dueDate;
    public final int scheduledDay;
    /** Inclusive last month of a monthly series, or null when the series is open-ended. */
    public final YearMonth lastMonth;

    public Bill(String id, String name, boolean monthly, String amount, String dueDate, int scheduledDay) {
        this(id, name, monthly, amount, dueDate, scheduledDay, null);
    }

    public Bill(String id, String name, boolean monthly, String amount, String dueDate, int scheduledDay,
                String lastMonth) {
        this.id = FinanceFields.id(id);
        this.name = FinanceFields.required(name, "name");
        this.monthly = monthly;
        this.amount = FinanceFields.money(amount);
        if (this.amount.signum() <= 0) {
            throw new IllegalArgumentException("Bill amount must be positive.");
        }
        this.dueDate = LocalDate.parse(FinanceFields.required(dueDate, "dueDate"));
        if (scheduledDay < 1 || scheduledDay > 31) {
            throw new IllegalArgumentException("Scheduled day must be within 1 to 31.");
        }
        this.scheduledDay = scheduledDay;
        if (this.dueDate.getDayOfMonth() != clampDay(YearMonth.from(this.dueDate), scheduledDay)) {
            throw new IllegalArgumentException("Due date day must match the scheduled day for its month.");
        }
        this.lastMonth = lastMonth == null || lastMonth.trim().isEmpty()
            ? null : YearMonth.parse(lastMonth.trim());
        if (this.lastMonth != null) {
            if (!monthly) {
                throw new IllegalArgumentException("A last month applies to monthly bills only.");
            }
            if (this.lastMonth.isBefore(YearMonth.from(this.dueDate))) {
                throw new IllegalArgumentException("The last month cannot precede the first occurrence.");
            }
        }
    }

    public static Bill create(String id, String name, boolean monthly, String amount, String dueDate) {
        LocalDate due = LocalDate.parse(FinanceFields.required(dueDate, "dueDate"));
        return new Bill(id, name, monthly, amount, dueDate, due.getDayOfMonth(), null);
    }

    /** The effective due day in a month: the scheduled day clamped to the month's length. */
    public static int clampDay(YearMonth month, int scheduledDay) {
        return Math.min(scheduledDay, month.lengthOfMonth());
    }

    /**
     * The occurrence date of this bill in the given month, or null when the month is before
     * the first due month, after the series end, or (for one-time bills) not its own month.
     */
    public LocalDate occurrenceIn(YearMonth month) {
        if (YearMonth.from(dueDate).isAfter(month)) return null;
        if (!monthly && !YearMonth.from(dueDate).equals(month)) return null;
        if (monthly && lastMonth != null && month.isAfter(lastMonth)) return null;
        if (monthly && month.isAfter(YearMonth.from(dueDate).plusMonths(36))) return null;
        return month.atDay(clampDay(month, scheduledDay));
    }

    /**
     * A copy of this series with an inclusive last month (null clears the bound). The id,
     * amount and schedule stay the same so occurrences before the bound are unchanged.
     */
    public Bill cappedAt(YearMonth newLastMonth) {
        return new Bill(id, name, monthly, amount.toPlainString(), dueDate.toString(), scheduledDay,
            newLastMonth == null ? null : newLastMonth.toString());
    }

    @Override public String id() { return id; }

    /**
     * BILL|ID|NAME|MONTHLY|AMOUNT_MYR|DUE_DATE|SCHEDULED_DAY|LAST_MONTH (8 columns;
     * LAST_MONTH is empty for open-ended series, and legacy 7-column lines load the same way).
     */
    @Override public String toFileRecord() {
        return String.join("|", "BILL", id, name, Boolean.toString(monthly), amount.toPlainString(),
            dueDate.toString(), Integer.toString(scheduledDay),
            lastMonth == null ? "" : lastMonth.toString());
    }

    @Override public String toJson() {
        return "{\"id\":" + quote(id) + ",\"name\":" + quote(name) + ",\"monthly\":" + monthly
            + ",\"amount\":" + quote(amount.toPlainString()) + ",\"dueDate\":" + quote(dueDate.toString())
            + ",\"scheduledDay\":" + scheduledDay
            + ",\"lastMonth\":" + quote(lastMonth == null ? "" : lastMonth.toString()) + "}";
    }
}
