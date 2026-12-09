package my.um.fop.connector;

/** Mock TNG eWallet connection: one wallet and its recent statement. */
public final class TngConnector extends BankConnector {
    public TngConnector() { super("TNG", "TNG eWallet", "EWALLET", "banks/tng-ewallet.png"); }

    @Override public ConnectorAccount[] accounts() {
        return new ConnectorAccount[] {new ConnectorAccount("TNG-EW", "tng-main", "STUDENT_EWALLET",
            "TNG eWallet", "60.00", "")};
    }

    @Override public FeedEntry[] feed(String remoteRef) {
        if (!"tng-main".equals(remoteRef)) return new FeedEntry[0];
        return new FeedEntry[] {
            new FeedEntry("t1", "INCOME", "Top Up", "50.00", 12, "Reload via FPX"),
            new FeedEntry("t2", "EXPENSE", "Transport", "3.20", 7, "RapidKL LRT"),
            new FeedEntry("t3", "EXPENSE", "Food", "8.90", 3, "Mixue SS15"),
            new FeedEntry("t4", "EXPENSE", "Transport", "2.00", 0, "Parking Seksyen 17"),
        };
    }
}
