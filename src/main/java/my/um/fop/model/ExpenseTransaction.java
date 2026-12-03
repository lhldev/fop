package my.um.fop.model;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * An outgoing payment: debits amount plus the account outgoing fee from the primary account and
 * never touches a secondary account. Reversing credits the same total back to the account.
 */
public final class ExpenseTransaction extends Transaction {
    ExpenseTransaction(String id, Account source, String category, BigDecimal amount, LocalDate date,
                       String description, boolean flagged, String extra) {
        super(id, source, category, amount, date, description, flagged, extra);
    }

    @Override public String getRecordType() { return "EXPENSE"; }
    @Override public String toFileRecord() { return record(getRecordType()); }
    @Override public String getCategorySummary() { return "Expense: " + category; }
    @Override public BigDecimal calculateFee() { return outgoingFee; }
    @Override public boolean isExpense() { return true; }

    @Override public void validateTransaction(Account primary, Account secondary) {
        if (secondary != null) throw new IllegalArgumentException("Unexpected secondary account for expense.");
    }

    @Override public void applyToAccount(Account primary, Account secondary) {
        validateTransaction(primary, secondary);
        primary.debit(amount.add(calculateFee()));
    }

    @Override public void reverseFromAccount(Account primary, Account secondary) {
        primary.credit(amount.add(calculateFee()));
    }
}
