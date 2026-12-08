package my.um.fop.connector;

/** Mock Maybank connection: one savings account and its recent statement. */
public final class MaybankConnector extends BankConnector {
    public MaybankConnector() { super("MAYBANK", "Maybank", "BANK", "banks/maybank.ico"); }

    @Override public ConnectorAccount[] accounts() {
        return new ConnectorAccount[] {new ConnectorAccount("MBB-SAV", "mbb-sav-01", "SAVINGS",
            "Maybank Savings Account-i", "850.00", "20.00")};
    }

    @Override public FeedEntry[] feed(String remoteRef) {
        if (!"mbb-sav-01".equals(remoteRef)) return new FeedEntry[0];
        return new FeedEntry[] {
            new FeedEntry("m1", "INCOME", "Allowance", "300.00", 18, "PTPTN allowance credit"),
            new FeedEntry("m2", "EXPENSE", "Food", "14.50", 9, "Restoran Al-Bismi"),
            new FeedEntry("m3", "EXPENSE", "Transport", "25.00", 4, "Grab ride to KL Sentral"),
            new FeedEntry("m4", "EXPENSE", "Shopping", "39.90", 1, "Watsons Mid Valley"),
        };
    }
}
