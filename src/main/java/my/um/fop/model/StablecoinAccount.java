package my.um.fop.model;

import java.math.BigDecimal;

/**
 * A stablecoin wallet. Charges a flat RM1.00 fee on every outgoing transaction and requires a
 * minimum balance of zero, so the whole balance is always spendable.
 */
public final class StablecoinAccount extends Account {
    public StablecoinAccount(String id, String name, BigDecimal balance, String extra) {
        super(id, name, balance, extra);
    }

    @Override public String getRecordType() { return "STABLECOIN"; }
    @Override public BigDecimal minimumBalance() { return BigDecimal.ZERO; }
    @Override public BigDecimal outgoingFee() { return new BigDecimal("1.00"); }
    @Override public String toFileRecord() { return record(getRecordType()); }
}
