package my.um.fop.model;

import my.um.fop.exception.InsufficientBalanceException;
import my.um.fop.exception.InvalidTransactionAmountException;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * A transfer between two accounts. The extra field stores the target
 * account id. The primary account is debited the amount plus its fee and
 * the target is credited the amount; if the credit fails the debit is
 * rolled back so no half transfer is left behind.
 */
public class TransferTransaction extends Transaction {
    /** Fixed category for transfers. */
    public static final String CATEGORY = "Transfer";

    /**
     * Creates a transfer transaction towards the target account id.
     *
     * @param id unique transaction id
     * @param accountId id of the sending account
     * @param amount amount to transfer
     * @param date transfer date
     * @param description free-text description
     * @param flagged whether the transaction is flagged
     * @param targetAccountId id of the receiving account, may be null or
     *        empty (rejected when applied)
     */
    public TransferTransaction(String id, String accountId, BigDecimal amount, LocalDate date,
            String description, boolean flagged, String targetAccountId) {
        super(id, accountId, CATEGORY, amount, date, description, flagged, targetAccountId);
    }

    /**
     * Creates an unflagged transfer transaction towards the target
     * account id.
     *
     * @param id unique transaction id
     * @param accountId id of the sending account
     * @param amount amount to transfer
     * @param date transfer date
     * @param description free-text description
     * @param targetAccountId id of the receiving account, may be null or
     *        empty (rejected when applied)
     */
    public TransferTransaction(String id, String accountId, BigDecimal amount, LocalDate date,
            String description, String targetAccountId) {
        super(id, accountId, CATEGORY, amount, date, description, false, targetAccountId);
    }

    /**
     * Returns the TRANSFER record type tag.
     *
     * @return "TRANSFER"
     */
    @Override
    public String getRecordType() {
        return "TRANSFER";
    }

    /**
     * Returns the target account id stored in the extra field.
     *
     * @return the target account id, "" when missing
     */
    public String getTargetAccountId() {
        return extraField;
    }

    /**
     * Applies the transfer: rejects a missing or identical target, debits
     * the primary account for amount plus fee, then credits the target.
     * If the credit throws, the primary account is credited back the full
     * debited amount and the exception is rethrown.
     *
     * @param primary the sending account
     * @param secondary the receiving account
     * @throws InvalidTransactionAmountException when the secondary account
     *         is null, has the same id as the sender, or cannot receive
     *         the amount
     * @throws InsufficientBalanceException when the sending account cannot
     *         cover the amount plus fee
     */
    @Override
    public void applyToAccount(Account primary, Account secondary)
            throws InsufficientBalanceException, InvalidTransactionAmountException {
        if (secondary == null || secondary.getId().isEmpty()) {
            throw new InvalidTransactionAmountException(
                    "Transfer " + id + " requires a target account");
        }
        if (secondary.getId().equals(primary.getId())
                || secondary.getId().equals(accountId)) {
            throw new InvalidTransactionAmountException(
                    "Transfer " + id + " cannot target the same account " + secondary.getId());
        }
        BigDecimal fee = primary.calculateFee(amount);
        BigDecimal total = amount.add(fee);
        primary.debit(total);
        try {
            secondary.credit(amount);
        } catch (InvalidTransactionAmountException ex) {
            primary.credit(total);
            throw ex;
        }
    }
}
