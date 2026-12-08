package my.um.fop.model;

import java.time.Instant;
import my.um.fop.connector.ConnectorDirectory;
import static my.um.fop.util.Json.quote;

/**
 * One linked provider account: the local account ID, the provider, the provider-side
 * reference, when it was linked, when it last synced and the link status. Immutable;
 * use {@link #with(String, String, String)} for a replacement row.
 */
public final class ProviderLink implements FinanceRecord {
    public final String accountId, provider, remoteRef, linkedAt, lastSynced, status;

    public ProviderLink(String accountId, String provider, String remoteRef, String linkedAt, String lastSynced, String status) {
        this.accountId = FinanceFields.id(accountId);
        this.provider = ConnectorDirectory.require(provider).code();
        this.remoteRef = FinanceFields.required(remoteRef, "remoteRef");
        this.linkedAt = FinanceFields.required(linkedAt, "linkedAt");
        Instant.parse(this.linkedAt);
        this.lastSynced = FinanceFields.text(lastSynced);
        if (!this.lastSynced.isEmpty()) Instant.parse(this.lastSynced);
        if (!"CONNECTED".equals(status) && !"DISCONNECTED".equals(status)) {
            throw new IllegalArgumentException("Invalid link status.");
        }
        this.status = status;
    }

    @Override public String id() { return accountId; }

    public boolean connected() { return "CONNECTED".equals(status); }

    @Override public String toFileRecord() {
        return String.join("|", "LINK", accountId, provider, remoteRef, linkedAt, lastSynced, status);
    }

    @Override public String toJson() {
        return "{\"accountId\":" + quote(accountId) + ",\"provider\":" + quote(provider)
            + ",\"remoteRef\":" + quote(remoteRef) + ",\"linkedAt\":" + quote(linkedAt)
            + ",\"lastSynced\":" + (lastSynced.isEmpty() ? null : quote(lastSynced))
            + ",\"status\":" + quote(status) + "}";
    }

    public ProviderLink with(String lastSynced, String status, String linkedAt) {
        return new ProviderLink(accountId, provider, remoteRef, linkedAt, lastSynced, status);
    }
}
