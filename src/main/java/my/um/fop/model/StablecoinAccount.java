package my.um.fop.model;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * A stablecoin account with no minimum above zero, no balance cap, and a
 * 0.5 percent fee (rounded HALF_UP to 2 decimals) on outgoing money.
 */
public class StablecoinAccount extends Account {
    /** Lowest allowed balance for the stablecoin account. */
    private static final BigDecimal MINIMUM = new BigDecimal("0.00");
    /** Fee rate of 0.5 percent applied to outgoing amounts. */
    private static final BigDecimal FEE_RATE = new BigDecimal("0.005");

    /**
     * Creates a stablecoin account.
     *
     * @param id unique account id
     * @param name holder name
     * @param balance opening balance
     * @param extraField free-text extra field, may be null or empty
     */
    public StablecoinAccount(String id, String name, BigDecimal balance, String extraField) {
        super(id, name, balance, extraField);
    }

    /**
     * Creates a stablecoin account with an empty extra field.
     *
     * @param id unique account id
     * @param name holder name
     * @param balance opening balance
     */
    public StablecoinAccount(String id, String name, BigDecimal balance) {
        super(id, name, balance, "");
    }

    /**
     * Returns the STABLECOIN record type tag.
     *
     * @return "STABLECOIN"
     */
    @Override
    public String getRecordType() {
        return "STABLECOIN";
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
     * Stablecoin accounts have no maximum balance.
     *
     * @return null, meaning no cap
     */
    @Override
    public BigDecimal getMaximumBalance() {
        return null;
    }

    /**
     * Charges 0.5 percent of the outgoing amount, rounded HALF_UP to 2
     * decimal places.
     *
     * @param amount the outgoing amount
     * @return the fee, scale 2
     */
    @Override
    public BigDecimal calculateFee(BigDecimal amount) {
        if (amount == null) {
            return new BigDecimal("0.00");
        }
        return amount.multiply(FEE_RATE).setScale(2, RoundingMode.HALF_UP);
    }
}
