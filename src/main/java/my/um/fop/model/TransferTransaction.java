package my.um.fop.model;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Moves money between two different accounts: debits amount plus fee from the source account and
 * credits the plain amount to the target account, whose id is kept in extraField.
 */
public final class TransferTransaction extends Transaction {
    TransferTransaction(String id, Account source, String category, BigDecimal amount, LocalDate date,
                       String description, boolean flagged, String extra) {
        super(id, source, category, amount, date, description, flagged, extra);
    }

    @Override public String getRecordType() { return "TRANSFER"; }
    @Override public String toFileRecord() { return record(getRecordType()); }
    @Override public String getCategorySummary() { return "Transfer to " + extraField; }
    @Override public BigDecimal calculateFee() { return outgoingFee; }
    @Override public String targetAccountId() { return extraField; }

    @Override public void validateTransaction(Account primary, Account secondary) {
        if (secondary == null || primary.id.equals(secondary.id)) {
            throw new IllegalArgumentException("A transfer requires a different destination account.");
        }
    }

    @Override public void applyToAccount(Account primary, Account secondary) {
        validateTransaction(primary, secondary);
        secondary.validateCredit(amount);
        primary.debit(amount.add(calculateFee()));
        secondary.credit(amount);
    }

    @Override public void reverseFromAccount(Account primary, Account secondary) {
        primary.validateCredit(amount.add(calculateFee()));
        secondary.debit(amount);
        primary.credit(amount.add(calculateFee()));
    }
}
