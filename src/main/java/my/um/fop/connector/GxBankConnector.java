package my.um.fop.connector;

/** Mock GXBank connection: one digital savings account and its recent statement. */
public final class GxBankConnector extends BankConnector {
    public GxBankConnector() { super("GXBANK", "GXBank", "BANK", "banks/gxbank.png"); }

    @Override public ConnectorAccount[] accounts() {
        return new ConnectorAccount[] {new ConnectorAccount("GX-SAV", "gx-main-01", "SAVINGS",
            "GX Account", "180.00", "")};
    }

    @Override public FeedEntry[] feed(String remoteRef) {
        if (!"gx-main-01".equals(remoteRef)) return new FeedEntry[0];
        return new FeedEntry[] {
            new FeedEntry("g1", "INCOME", "Cashback", "1.50", 9, "GXPoints cashback"),
            new FeedEntry("g2", "EXPENSE", "Food", "7.90", 4, "Aiskrim Malaysia Bangsar"),
            new FeedEntry("g3", "EXPENSE", "Transport", "14.00", 1, "Grab to Sunway"),
        };
    }
}