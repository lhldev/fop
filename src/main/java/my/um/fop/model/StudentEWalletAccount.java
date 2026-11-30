package my.um.fop.model;

import java.math.BigDecimal;

/**
 * A student e-wallet account that may go to zero but is capped at
 * 1500.00, with no fee on outgoing money.
 */
public class StudentEWalletAccount extends Account {
    /** Lowest allowed balance for the e-wallet. */
    private static final BigDecimal MINIMUM = new BigDecimal("0.00");
    /** Highest allowed balance for the e-wallet. */
    private static final BigDecimal MAXIMUM = new BigDecimal("1500.00");
    /** Zero fee, scale 2. */
    private static final BigDecimal ZERO_FEE = new BigDecimal("0.00");

    /**
     * Creates a student e-wallet account.
     *
     * @param id unique account id
     * @param name holder name
     * @param balance opening balance
     * @param extraField free-text extra field, may be null or empty
     */
    public StudentEWalletAccount(String id, String name, BigDecimal balance, String extraField) {
        super(id, name, balance, extraField);
    }

    /**
     * Creates a student e-wallet account with an empty extra field.
     *
     * @param id unique account id
     * @param name holder name
     * @param balance opening balance
     */
    public StudentEWalletAccount(String id, String name, BigDecimal balance) {
        super(id, name, balance, "");
    }

    /**
     * Returns the STUDENT_EWALLET record type tag.
     *
     * @return "STUDENT_EWALLET"
     */
    @Override
    public String getRecordType() {
        return "STUDENT_EWALLET";
    }

    /**
     * Returns the 0.00 minimum balance.
     *
     * @return the minimum balance
     */
    @Override
    public BigDecimal getMinimumBalance() {
        return MINIMUM;
    }

    /**
     * Returns the 1500.00 maximum balance.
     *
     * @return the maximum balance
     */
    @Override
    public BigDecimal getMaximumBalance() {
        return MAXIMUM;
    }

    /**
     * The e-wallet charges no fee on outgoing money.
     *
     * @param amount the outgoing amount, ignored
     * @return 0.00
     */
    @Override
    public BigDecimal calculateFee(BigDecimal amount) {
        return ZERO_FEE;
    }
}
