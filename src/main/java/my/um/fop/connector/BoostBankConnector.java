package my.um.fop.connector;

/** Mock Boost Bank connection: one digital savings account and its recent statement. */
public final class BoostBankConnector extends BankConnector {
    public BoostBankConnector() { super("BOOSTBANK", "Boost Bank", "BANK", "banks/boost-bank.png"); }

    @Override public ConnectorAccount[] accounts() {
        return new ConnectorAccount[] {new ConnectorAccount("BOOSTB-SAV", "boostb-01", "SAVINGS",
            "Boost Bank Savings", "150.00", "")};
    }

    @Override public FeedEntry[] feed(String remoteRef) {
        if (!"boostb-01".equals(remoteRef)) return new FeedEntry[0];
        return new FeedEntry[] {
            new FeedEntry("bb1", "INCOME", "Allowance", "120.00", 13, "Parents transfer"),
            new FeedEntry("bb2", "EXPENSE", "Shopping", "21.00", 5, "Shopee top-up spend"),
        };
    }
}