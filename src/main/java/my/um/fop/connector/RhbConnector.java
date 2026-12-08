package my.um.fop.connector;

/** Mock RHB connection: one smart savings account and its recent statement. */
public final class RhbConnector extends BankConnector {
    public RhbConnector() { super("RHB", "RHB Bank", "BANK", "banks/rhb-bank.webp"); }

    @Override public ConnectorAccount[] accounts() {
        return new ConnectorAccount[] {new ConnectorAccount("RHB-SAV", "rhb-sav-01", "SAVINGS",
            "RHB Smart Account", "300.00", "10.00")};
    }

    @Override public FeedEntry[] feed(String remoteRef) {
        if (!"rhb-sav-01".equals(remoteRef)) return new FeedEntry[0];
        return new FeedEntry[] {
            new FeedEntry("r1", "INCOME", "Part-time Income", "190.00", 12, "Event crew pay"),
            new FeedEntry("r2", "EXPENSE", "Bills", "45.00", 6, "Digi postpaid"),
            new FeedEntry("r3", "EXPENSE", "Food", "9.50", 2, "Nasi ayam Berkat"),
        };
    }
}