package my.um.fop.connector;

/** One account a connector exposes: the local ledger ID and the provider-side reference. */
public final class ConnectorAccount {
    public final String accountId, remoteRef, type, name, openingBalance, extra;

    public ConnectorAccount(String accountId, String remoteRef, String type, String name, String openingBalance, String extra) {
        this.accountId = accountId;
        this.remoteRef = remoteRef;
        this.type = type;
        this.name = name;
        this.openingBalance = openingBalance;
        this.extra = extra;
    }
}
