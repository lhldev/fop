package my.um.fop.connector;

/** Mock AmBank connection: one savings account and its recent statement. */
public final class AmBankConnector extends BankConnector {
    public AmBankConnector() { super("AMBANK", "AmBank", "BANK", "banks/ambank.svg"); }

    @Override public ConnectorAccount[] accounts() {
        return new ConnectorAccount[] {new ConnectorAccount("AMB-SAV", "amb-sav-01", "SAVINGS",
            "AmBank Savings", "220.00", "10.00")};
    }

    @Override public FeedEntry[] feed(String remoteRef) {
        if (!"amb-sav-01".equals(remoteRef)) return new FeedEntry[0];
        return new FeedEntry[] {
            new FeedEntry("a1", "INCOME", "Cashback", "5.00", 11, "AmBonus cashback"),
            new FeedEntry("a2", "EXPENSE", "Food", "13.20", 6, "Sushi Mentai TTDI"),
            new FeedEntry("a3", "EXPENSE", "Bills", "30.00", 2, "Unifi Home bill"),
        };
    }
}