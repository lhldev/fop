package my.um.fop.model;

import java.math.BigDecimal;

public final class StudentEWalletAccount extends Account {
    private static final BigDecimal MAXIMUM_BALANCE = new BigDecimal("1500.00");

    public StudentEWalletAccount(String id, String name, BigDecimal balance, String extra) {
        super(id, name, balance, extra);
    }

    @Override public String getRecordType() { return "STUDENT_EWALLET"; }
    @Override public BigDecimal minimumBalance() { return BigDecimal.ZERO; }
    @Override protected BigDecimal maximumBalance() { return MAXIMUM_BALANCE; }
    @Override public BigDecimal outgoingFee() { return BigDecimal.ZERO.setScale(2); }
    @Override public String toFileRecord() { return record(getRecordType()); }
}
