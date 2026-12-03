package my.um.fop.model;

import java.math.BigDecimal;
import java.time.YearMonth;
import my.um.fop.exception.BudgetLimitExceededException;
import static my.um.fop.util.Json.quote;

/**
 * A monthly spending limit for one (category, YYYY-MM) pair. Enforces a positive monthly limit
 * and an integer alert threshold between 1 and 100, otherwise BudgetLimitExceededException is thrown.
 */
public final class Budget implements FinanceRecord {
    public final String id, category;
    public final YearMonth month;
    public final BigDecimal monthlyLimit;
    public final int alertThresholdPct;

    public Budget(String id, String category, String limit, String threshold, String month) {
        this.id = FinanceFields.id(id);
        this.category = FinanceFields.required(category, "category");
        this.month = YearMonth.parse(FinanceFields.required(month, "month"));
        this.monthlyLimit = FinanceFields.money(limit);
        try {
            this.alertThresholdPct = Integer.parseInt(threshold);
        } catch (NumberFormatException ex) {
            throw new BudgetLimitExceededException("Expected an integer alert percentage.");
        }
        if (monthlyLimit.signum() <= 0 || alertThresholdPct < 1 || alertThresholdPct > 100) {
            throw new BudgetLimitExceededException("Limit must be positive and alert threshold must be 1 to 100.");
        }
    }

    public String id() { return id; }
    public boolean matches(String otherCategory, YearMonth otherMonth) {
        return category.equalsIgnoreCase(otherCategory) && month.equals(otherMonth);
    }
    public String toFileRecord() {
        return String.join("|", "BUDGET", id, category, monthlyLimit.toPlainString(), Integer.toString(alertThresholdPct), month.toString());
    }
    public String toJson() {
        return "{\"id\":" + quote(id) + ",\"category\":" + quote(category) + ",\"month\":" + quote(month.toString())
            + ",\"monthlyLimit\":" + quote(monthlyLimit.toPlainString()) + ",\"alertThresholdPct\":" + alertThresholdPct + "}";
    }
}
