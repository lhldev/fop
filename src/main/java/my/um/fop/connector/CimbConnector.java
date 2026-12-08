package my.um.fop.connector;

/** Mock CIMB connection: one OctoSavers account and its recent statement. */
public final class CimbConnector extends BankConnector {
    public CimbConnector() { super("CIMB", "CIMB Bank", "BANK", "banks/cimb-bank.png"); }

    @Override public ConnectorAccount[] accounts() {
        return new ConnectorAccount[] {new ConnectorAccount("CIMB-SAV", "cimb-octo-01", "SAVINGS",
            "CIMB OctoSavers", "420.00", "")};
    }

    @Override public FeedEntry[] feed(String remoteRef) {
        if (!"cimb-octo-01".equals(remoteRef)) return new FeedEntry[0];
        return new FeedEntry[] {
            new FeedEntry("c1", "INCOME", "Part-time Income", "180.00", 14, "Library shift pay"),
            new FeedEntry("c2", "EXPENSE", "Bills", "49.00", 6, "Unifi Mobile"),
        };
    }
}
