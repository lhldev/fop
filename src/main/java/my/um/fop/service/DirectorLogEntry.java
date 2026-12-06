package my.um.fop.service;

/**
 * One structured Director Mode timeline entry. Replaces the five parallel String[] arrays
 * (kinds, texts, tx ids, balances) with a single typed row; nullable fields are rendered
 * conditionally by DemoDirectorService.logJson.
 */
public final class DirectorLogEntry {
    /** Timeline kind driving the GUI styling and icon (event, pending, approved, rejected, director). */
    private final String kind;
    /** Timestamped display text. */
    private final String text;
    /** Transaction id when the entry refers to a committed row, otherwise null. */
    private final String txId;
    /** Account balance before the entry's transaction, otherwise null. */
    private final String balanceBefore;
    /** Account balance after the entry's transaction, otherwise null. */
    private final String balanceAfter;

    public DirectorLogEntry(String kind, String text, String txId, String balanceBefore, String balanceAfter) {
        this.kind = kind;
        this.text = text;
        this.txId = txId;
        this.balanceBefore = balanceBefore;
        this.balanceAfter = balanceAfter;
    }

    public String kind() { return kind; }
    public String text() { return text; }
    public String txId() { return txId; }
    public String balanceBefore() { return balanceBefore; }
    public String balanceAfter() { return balanceAfter; }
}
