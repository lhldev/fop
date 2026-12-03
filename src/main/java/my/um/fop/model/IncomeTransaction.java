package my.um.fop.model;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Money coming in: credits the amount (fees are zero) to the primary account and never touches a
 * secondary account. Reversing debits the same amount back out.
 */
public final class IncomeTransaction extends Transaction {
    IncomeTransaction(String id, Account source, String category, BigDecimal amount, LocalDate date,
                       String description, boolean flagged, String extra) {
        super(id, source, category, amount, date, description, flagged, extra);
    }

    @Override public String getRecordType() { return "INCOME"; }
    @Override public String toFileRecord() { return record(getRecordType()); }
    @Override public String getCategorySummary() { return "Income: " + category; }
    @Override public BigDecimal calculateFee() { return BigDecimal.ZERO.setScale(2); }
    @Override public boolean isIncome() { return true; }

    @Override public void validateTransaction(Account primary, Account secondary) {
        if (secondary != null) throw new IllegalArgumentException("Unexpected secondary account for income.");
    }

    @Override public void applyToAccount(Account primary, Account secondary) {
        validateTransaction(primary, secondary);
        primary.credit(amount.subtract(calculateFee()));
    }

    @Override public void reverseFromAccount(Account primary, Account secondary) {
        primary.debit(amount.subtract(calculateFee()));
    }
}
