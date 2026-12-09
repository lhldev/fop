package my.um.fop.connector;

/** Mock Ryt Bank connection: one digital savings account and its recent statement. */
public final class RytBankConnector extends BankConnector {
    public RytBankConnector() { super("RYT", "Ryt Bank", "BANK", "banks/ryt-bank.ico"); }

    @Override public ConnectorAccount[] accounts() {
        return new ConnectorAccount[] {new ConnectorAccount("RYT-SAV", "ryt-01", "SAVINGS",
            "Ryt Savings", "90.00", "")};
    }

    @Override public FeedEntry[] feed(String remoteRef) {
        if (!"ryt-01".equals(remoteRef)) return new FeedEntry[0];
        return new FeedEntry[] {
            new FeedEntry("ry1", "INCOME", "Cashback", "2.00", 8, "Ryt reward payout"),
            new FeedEntry("ry2", "EXPENSE", "Transport", "4.50", 2, "MRT token top-up"),
        };
    }
}