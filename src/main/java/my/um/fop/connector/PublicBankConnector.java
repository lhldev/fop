package my.um.fop.connector;

/** Mock Public Bank connection: one savings account and its recent statement. */
public final class PublicBankConnector extends BankConnector {
    public PublicBankConnector() { super("PBB", "Public Bank", "BANK", "banks/public-bank.ico"); }

    @Override public ConnectorAccount[] accounts() {
        return new ConnectorAccount[] {new ConnectorAccount("PBB-SAV", "pbb-sav-01", "SAVINGS",
            "PB Savings Account", "640.00", "20.00")};
    }

    @Override public FeedEntry[] feed(String remoteRef) {
        if (!"pbb-sav-01".equals(remoteRef)) return new FeedEntry[0];
        return new FeedEntry[] {
            new FeedEntry("p1", "INCOME", "Allowance", "250.00", 16, "Family transfer"),
            new FeedEntry("p2", "EXPENSE", "Food", "11.80", 5, "Restoran Rebung"),
            new FeedEntry("p3", "EXPENSE", "Transport", "20.00", 3, "Fuel at Petron Bangsar"),
        };
    }
}