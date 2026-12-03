package my.um.fop.model;

import java.math.BigDecimal;

/**
 * A bank savings account. Its minimum balance is the reserve stored in extraField (0 when blank),
 * the reserve may not be negative, and outgoing transactions carry no fee.
 */
public final class SavingsAccount extends Account {
    public SavingsAccount(String id, String name, BigDecimal balance, String extra) {
        super(id, name, balance, extra);
        if (minimumBalance().signum() < 0) throw new IllegalArgumentException("Negative savings reserve.");
    }

    @Override public String getRecordType() { return "SAVINGS"; }
    @Override public BigDecimal minimumBalance() { return extraField.isEmpty() ? BigDecimal.ZERO : FinanceFields.money(extraField); }
    @Override public BigDecimal outgoingFee() { return BigDecimal.ZERO.setScale(2); }
    @Override public String toFileRecord() { return record(getRecordType()); }
}
