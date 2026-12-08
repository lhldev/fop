package my.um.fop.connector;

/**
 * A read-only mock connection to one bank or e-wallet. Subclasses supply that provider's
 * accounts and transaction feed from fixed data; no network access ever happens and money
 * can never be sent through a connector.
 */
public abstract class BankConnector {
    private final String code, label, kind, logo;

    protected BankConnector(String code, String label, String kind, String logo) {
        this.code = code;
        this.label = label;
        this.kind = kind;
        this.logo = logo;
    }

    public String code() { return code; }
    public String label() { return label; }
    public String kind() { return kind; }
    public String logo() { return logo; }

    public abstract ConnectorAccount[] accounts();

    public abstract FeedEntry[] feed(String remoteRef);
}
