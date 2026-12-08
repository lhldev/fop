package my.um.fop.connector;

/** Mock AEON Bank connection: one digital savings account-i and its recent statement. */
public final class AeonBankConnector extends BankConnector {
    public AeonBankConnector() { super("AEON", "AEON Bank", "BANK", "banks/aeon-bank.ico"); }

    @Override public ConnectorAccount[] accounts() {
        return new ConnectorAccount[] {new ConnectorAccount("AEON-SAV", "aeon-01", "SAVINGS",
            "AEON Bank Savings Account-i", "120.00", "")};
    }

    @Override public FeedEntry[] feed(String remoteRef) {
        if (!"aeon-01".equals(remoteRef)) return new FeedEntry[0];
        return new FeedEntry[] {
            new FeedEntry("ae1", "INCOME", "Part-time Income", "95.00", 10, "Retail weekend shift"),
            new FeedEntry("ae2", "EXPENSE", "Food", "6.40", 3, "AEON food court lunch"),
        };
    }
}