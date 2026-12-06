package my.um.fop.service;

import java.math.BigDecimal;

/**
 * One scripted Director Mode event for a persona: identity, ledger classification and the
 * amount range the deterministic engine draws from. Replaces the old String[][] rows so
 * event data is typed (min/max as BigDecimal, flags as booleans) instead of positional.
 */
public final class DirectorEvent {
    /** Lowercase snake_case id, unique per persona script. */
    private final String id;
    /** Plain-text label shown in the GUI and the director log. */
    private final String label;
    /** "INCOME" or "EXPENSE". */
    private final String type;
    /** Ledger category the committed transaction is recorded under. */
    private final String category;
    /** Minimum staged amount in MYR (inclusive). */
    private final BigDecimal min;
    /** Maximum staged amount in MYR (inclusive). */
    private final BigDecimal max;
    /** True when the amount exceeds the auto-record limit and must be approved. */
    private final boolean needsApproval;
    /** True when the expense intentionally breaches the category budget (live 422 demo). */
    private final boolean budgetBuster;

    public DirectorEvent(String id, String label, String type, String category, String min, String max,
                         boolean needsApproval, boolean budgetBuster) {
        this.id = id;
        this.label = label;
        this.type = type;
        this.category = category;
        this.min = new BigDecimal(min);
        this.max = new BigDecimal(max);
        this.needsApproval = needsApproval;
        this.budgetBuster = budgetBuster;
    }

    public String id() { return id; }
    public String label() { return label; }
    public String type() { return type; }
    public String category() { return category; }
    public BigDecimal min() { return min; }
    public BigDecimal max() { return max; }
    public boolean needsApproval() { return needsApproval; }
    public boolean budgetBuster() { return budgetBuster; }

    /** Mid-point of the amount range, the deterministic amount when randomize is off. */
    public BigDecimal mid() {
        return min.add(max).divide(new BigDecimal("2"), 2, java.math.RoundingMode.HALF_UP);
    }
}
