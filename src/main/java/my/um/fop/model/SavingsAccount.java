package my.um.fop.model;

import java.math.BigDecimal;

/**
 * A plain savings account with a 10.00 minimum balance, no maximum
 * balance and no fee on outgoing money.
 */
public class SavingsAccount extends Account {
    /** Lowest allowed balance for a savings account. */
    private static final BigDecimal MINIMUM = new BigDecimal("10.00");
    /** Zero fee, scale 2. */
    private static final BigDecimal ZERO_FEE = new BigDecimal("0.00");

    /**
     * Creates a savings account.
     *
     * @param id unique account id
     * @param name holder name
     * @param balance opening balance
     * @param extraField free-text extra field, may be null or empty
     */
    public SavingsAccount(String id, String name, BigDecimal balance, String extraField) {
        super(id, name, balance, extraField);
    }

    /**
     * Creates a savings account with an empty extra field.
     *
     * @param id unique account id
     * @param name holder name
     * @param balance opening balance
     */
    public SavingsAccount(String id, String name, BigDecimal balance) {
        super(id, name, balance, "");
    }

    /**
     * Returns the SAVINGS record type tag.
     *
     * @return "SAVINGS"
     */
    @Override
    public String getRecordType() {
        return "SAVINGS";
    }

    /**
     * Returns the 10.00 minimum balance.
     *
     * @return the minimum balance
     */
    @Override
    public BigDecimal getMinimumBalance() {
        return MINIMUM;
    }

    /**
     * Savings accounts have no maximum balance.
     *
     * @return null, meaning no cap
     */
    @Override
    public BigDecimal getMaximumBalance() {
        return null;
    }

    /**
     * Savings accounts charge no fee on outgoing money.
     *
     * @param amount the outgoing amount, ignored
     * @return 0.00
     */
    @Override
    public BigDecimal calculateFee(BigDecimal amount) {
        return ZERO_FEE;
    }
}
