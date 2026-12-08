package my.um.fop.connector;

/** Mock Boost connection: one wallet and its recent statement. */
public final class BoostConnector extends BankConnector {
    public BoostConnector() { super("BOOST", "Boost", "EWALLET", "banks/boost-ewallet.ico"); }

    @Override public ConnectorAccount[] accounts() {
        return new ConnectorAccount[] {new ConnectorAccount("BOOST-EW", "boost-main", "STUDENT_EWALLET",
            "Boost Wallet", "35.00", "")};
    }

    @Override public FeedEntry[] feed(String remoteRef) {
        if (!"boost-main".equals(remoteRef)) return new FeedEntry[0];
        return new FeedEntry[] {
            new FeedEntry("b1", "EXPENSE", "Food", "12.00", 10, "KFC Jaya One"),
            new FeedEntry("b2", "INCOME", "Cashback", "1.20", 10, "Boost cashback"),
        };
    }
}
