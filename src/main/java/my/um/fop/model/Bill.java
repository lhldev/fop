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
 */
public final class Bill implements FinanceRecord {
    public final String id, name;
    public final boolean monthly;
    public final BigDecimal amount;
    public final LocalDate dueDate;
    public final int scheduledDay;

    public Bill(String id, String name, boolean monthly, String amount, String dueDate, int scheduledDay) {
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
    }

    public static Bill create(String id, String name, boolean monthly, String amount, String dueDate) {
        LocalDate due = LocalDate.parse(FinanceFields.required(dueDate, "dueDate"));
        return new Bill(id, name, monthly, amount, dueDate, due.getDayOfMonth());
    }

    /** The effective due day in a month: the scheduled day clamped to the month's length. */
    public static int clampDay(YearMonth month, int scheduledDay) {
        return Math.min(scheduledDay, month.lengthOfMonth());
    }

    /**
     * The occurrence date of this bill in the given month, or null when the month is before
     * the first due month (a monthly series never back-fills; a one-time bill only exists in
     * its own month). Months after the series start clamp the day as described above.
     */
    public LocalDate occurrenceIn(YearMonth month) {
        if (YearMonth.from(dueDate).isAfter(month)) return null;
        if (!monthly && !YearMonth.from(dueDate).equals(month)) return null;
        if (monthly && month.isAfter(YearMonth.from(dueDate).plusMonths(36))) return null;
        return month.atDay(clampDay(month, scheduledDay));
    }

    /**
     * Edit scoped to a single month: same series identity, single occurrence with a new amount
     * (and optionally a moved date within that month). Earlier and later months keep the series.
     */
    public Bill forMonthOverride(YearMonth month, String newAmount, LocalDate newDate) {
        LocalDate date = newDate != null ? newDate : occurrenceIn(month);
        if (date == null) throw new IllegalArgumentException("This bill has no occurrence in " + month + ".");
        return new Bill(id, name, false, newAmount, date.toString(), date.getDayOfMonth());
    }

    /** Edit from a month onward: the series continues with the new name/amount. */
    public Bill onward(YearMonth fromMonth, String newName, String newAmount) {
        LocalDate first = occurrenceIn(fromMonth);
        if (first == null) throw new IllegalArgumentException("This bill has no occurrence in " + fromMonth + ".");
        return new Bill(id, FinanceFields.required(newName, "name"), monthly,
            FinanceFields.money(newAmount).toPlainString(), first.toString(), scheduledDay);
    }

    @Override public String id() { return id; }

    /** BILL|ID|NAME|MONTHLY|AMOUNT_MYR|DUE_DATE|SCHEDULED_DAY (7 columns, pipe-delimited). */
    @Override public String toFileRecord() {
        return String.join("|", "BILL", id, name, Boolean.toString(monthly), amount.toPlainString(),
            dueDate.toString(), Integer.toString(scheduledDay));
    }

    @Override public String toJson() {
        return "{\"id\":" + quote(id) + ",\"name\":" + quote(name) + ",\"monthly\":" + monthly
            + ",\"amount\":" + quote(amount.toPlainString()) + ",\"dueDate\":" + quote(dueDate.toString())
            + ",\"scheduledDay\":" + scheduledDay + "}";
    }
}
