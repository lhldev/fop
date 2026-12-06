package my.um.fop.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import static my.um.fop.util.Json.quote;

/** Money earmarked within a savings account for a student goal. */
public final class SavingsGoal implements FinanceRecord {
    public final String id, name, accountId;
    public final BigDecimal target, saved;
    public final LocalDate deadline;

    public SavingsGoal(String id, String name, String target, String saved, String accountId, String deadline) {
        this.id = FinanceFields.id(id);
        this.name = FinanceFields.required(name, "name");
        this.target = FinanceFields.money(target);
        this.saved = FinanceFields.money(saved);
        this.accountId = FinanceFields.id(accountId);
        this.deadline = LocalDate.parse(FinanceFields.required(deadline, "deadline"));
        if (this.target.signum() <= 0 || this.saved.signum() < 0 || this.saved.compareTo(this.target) > 0) {
            throw new IllegalArgumentException("The goal target must be positive and saved money must be within the target.");
        }
    }

    public SavingsGoal contribute(BigDecimal amount) {
        if (amount.signum() <= 0) throw new IllegalArgumentException("Contribution must be positive.");
        return new SavingsGoal(id, name, target.toPlainString(), saved.add(amount).toPlainString(), accountId, deadline.toString());
    }

    @Override public String id() { return id; }

    @Override public String toFileRecord() {
        return String.join("|", "GOAL", id, name, target.toPlainString(), saved.toPlainString(), accountId, deadline.toString());
    }

    @Override public String toJson() {
        BigDecimal progress = saved.multiply(BigDecimal.valueOf(100)).divide(target, 2, RoundingMode.HALF_UP);
        return "{\"id\":" + quote(id) + ",\"name\":" + quote(name) + ",\"target\":" + quote(target.toPlainString())
            + ",\"saved\":" + quote(saved.toPlainString()) + ",\"accountId\":" + quote(accountId)
            + ",\"deadline\":" + quote(deadline.toString()) + ",\"progressPct\":" + progress.toPlainString() + "}";
    }
}
