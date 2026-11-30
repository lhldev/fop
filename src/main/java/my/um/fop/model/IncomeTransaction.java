package my.um.fop.model;

import my.um.fop.exception.InsufficientBalanceException;
import my.um.fop.exception.InvalidTransactionAmountException;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * An incoming transaction. Applying it credits the account with the full
 * amount.
 */
public class IncomeTransaction extends Transaction {
    /**
     * Creates an income transaction.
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
    public IncomeTransaction(String id, String accountId, String category, BigDecimal amount,
            LocalDate date, String description, boolean flagged, String extraField) {
        super(id, accountId, category, amount, date, description, flagged, extraField);
    }

    /**
     * Creates an unflagged income transaction.
     *
     * @param id unique transaction id
     * @param accountId owning account id
     * @param category category label
     * @param amount transaction amount
     * @param date transaction date
     * @param description free-text description
     * @param extraField free-text extra field, may be null or empty
     */
    public IncomeTransaction(String id, String accountId, String category, BigDecimal amount,
            LocalDate date, String description, String extraField) {
        super(id, accountId, category, amount, date, description, false, extraField);
    }

    /**
     * Returns the INCOME record type tag.
     *
     * @return "INCOME"
     */
    @Override
    public String getRecordType() {
        return "INCOME";
    }

    /**
     * Credits the primary account with the full amount. The secondary
     * account is ignored.
     *
     * @param primary the account money enters
     * @param secondary ignored for income
     * @throws InvalidTransactionAmountException if a cap would be exceeded
     */
    @Override
    public void applyToAccount(Account primary, Account secondary)
            throws InvalidTransactionAmountException {
        primary.credit(amount);
    }

    /**
     * Applies the transaction, declaring the balance exception for
     * interface uniformity (never thrown here).
     *
     * @param primary the account money enters
     * @param secondary ignored for income
     * @throws InvalidTransactionAmountException if a cap would be exceeded
     * @throws InsufficientBalanceException never thrown by income
     */
    void applyChecked(Account primary, Account secondary)
            throws InsufficientBalanceException, InvalidTransactionAmountException {
        applyToAccount(primary, secondary);
    }
}
