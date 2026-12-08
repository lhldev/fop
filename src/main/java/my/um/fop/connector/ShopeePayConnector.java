package my.um.fop.connector;

/** Mock ShopeePay connection: one wallet and its recent statement. */
public final class ShopeePayConnector extends BankConnector {
    public ShopeePayConnector() { super("SHOPEEPAY", "ShopeePay", "EWALLET", "banks/shopeepay.png"); }

    @Override public ConnectorAccount[] accounts() {
        return new ConnectorAccount[] {new ConnectorAccount("SPAY-EW", "spay-main", "STUDENT_EWALLET",
            "ShopeePay Wallet", "45.00", "")};
    }

    @Override public FeedEntry[] feed(String remoteRef) {
        if (!"spay-main".equals(remoteRef)) return new FeedEntry[0];
        return new FeedEntry[] {
            new FeedEntry("s1", "INCOME", "Top Up", "30.00", 14, "ShopeePay reload"),
            new FeedEntry("s2", "EXPENSE", "Shopping", "18.90", 6, "Shopee checkout"),
            new FeedEntry("s3", "EXPENSE", "Food", "8.00", 2, "Kopi Kenangan DT"),
        };
    }
}