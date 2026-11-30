package my.um.fop.model;

import my.um.fop.exception.InsufficientBalanceException;
import my.um.fop.exception.InvalidTransactionAmountException;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * An outgoing transaction. Applying it debits the account for the amount
 * plus the account's outgoing fee.
 */
public class ExpenseTransaction extends Transaction {
    /**
     * Creates an expense transaction.
     *
     * @param id unique transaction id
     * @param accountId owning account id
     * @param category category label
     * @param amount transaction amount
     * @param date transaction date
     * @param description free-text description
     * @param flagged whether the transaction is flagged
     * @param extraField free-text extra field, may be null or empty
     */
    public ExpenseTransaction(String id, String accountId, String category, BigDecimal amount,
            LocalDate date, String description, boolean flagged, String extraField) {
        super(id, accountId, category, amount, date, description, flagged, extraField);
    }

    /**
     * Creates an unflagged expense transaction.
     *
     * @param id unique transaction id
     * @param accountId owning account id
     * @param category category label
     * @param amount transaction amount
     * @param date transaction date
     * @param description free-text description
     * @param extraField free-text extra field, may be null or empty
     */
    public ExpenseTransaction(String id, String accountId, String category, BigDecimal amount,
            LocalDate date, String description, String extraField) {
        super(id, accountId, category, amount, date, description, false, extraField);
    }

    /**
     * Returns the EXPENSE record type tag.
     *
     * @return "EXPENSE"
     */
    @Override
    public String getRecordType() {
        return "EXPENSE";
    }

    /**
     * Debits the primary account for the amount plus its outgoing fee.
     * The secondary account is ignored.
     *
     * @param primary the account money leaves
     * @param secondary ignored for expenses
     * @throws InsufficientBalanceException if the debit goes below minimum
     */
    @Override
    public void applyToAccount(Account primary, Account secondary)
            throws InsufficientBalanceException {
        BigDecimal total = amount.add(primary.calculateFee(amount));
        primary.debit(total);
    }

    /**
     * Applies the transaction, declaring the amount validation exception
     * for interface uniformity (never thrown here).
     *
     * @param primary the account money leaves
     * @param secondary ignored for expenses
     * @throws InsufficientBalanceException if the debit goes below minimum
     * @throws InvalidTransactionAmountException never thrown by expenses
     */
    void applyChecked(Account primary, Account secondary)
            throws InsufficientBalanceException, InvalidTransactionAmountException {
        applyToAccount(primary, secondary);
    }
}
