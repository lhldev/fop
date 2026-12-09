package my.um.fop.connector;

/** Mock Hong Leong connection: one Pay&Save account and its recent statement. */
public final class HongLeongConnector extends BankConnector {
    public HongLeongConnector() { super("HLB", "Hong Leong Bank", "BANK", "banks/hong-leong-bank.ico"); }

    @Override public ConnectorAccount[] accounts() {
        return new ConnectorAccount[] {new ConnectorAccount("HLB-SAV", "hlb-sav-01", "SAVINGS",
            "HLB Pay&Save", "410.00", "20.00")};
    }

    @Override public FeedEntry[] feed(String remoteRef) {
        if (!"hlb-sav-01".equals(remoteRef)) return new FeedEntry[0];
        return new FeedEntry[] {
            new FeedEntry("h1", "INCOME", "Allowance", "300.00", 15, "Monthly allowance"),
            new FeedEntry("h2", "EXPENSE", "Transport", "12.00", 8, "RapidKL monthly pass"),
            new FeedEntry("h3", "EXPENSE", "Shopping", "35.50", 4, "Uniqlo Mid Valley"),
        };
    }
}