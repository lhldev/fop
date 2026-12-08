package my.um.fop.service;

/**
 * One Director event outcome shown in the History zone: what happened to a script event
 * (held for approval, recorded, refused by the budget gate, rejected by the user, or failed).
 * Immutable value class; DemoDirectorService keeps the newest 100 in a plain array.
 */
public final class DirectorOutcome {
    /** Unique, ever-increasing sequence number; the History zone uses it as a stable entry key. */
    private final long seq;
    /** Script event id, e.g. "mamak_meal". */
    private final String eventId;
    /** Human label of the event. */
    private final String label;
    /** Event type: INCOME, EXPENSE, DUITNOW or BILL. */
    private final String type;
    /** Event category, e.g. "Food". */
    private final String category;
    /** Account the event applies to, or null when it could not be resolved. */
    private final String accountId;
    /** Positive plain amount, e.g. "22.50". */
    private final String amount;
    /** One of "held", "recorded", "refused", "rejected", "failed". */
    private final String outcome;
    /** Ledger transaction id for a recorded event, otherwise null. */
    private final String txId;
    /** Wall-clock time as "HH:MM". */
    private final String time;
    /** Extra explanation (refusal or failure reason), or null. */
    private final String message;

    public DirectorOutcome(long seq, String eventId, String label, String type, String category, String accountId,
                           String amount, String outcome, String txId, String time, String message) {
        this.seq = seq;
        this.eventId = eventId;
        this.label = label;
        this.type = type;
        this.category = category;
        this.accountId = accountId;
        this.amount = amount;
        this.outcome = outcome;
        this.txId = txId;
        this.time = time;
        this.message = message;
    }

    public long seq() { return seq; }
    public String eventId() { return eventId; }
    public String label() { return label; }
    public String type() { return type; }
    public String category() { return category; }
    public String accountId() { return accountId; }
    public String amount() { return amount; }
    public String outcome() { return outcome; }
    public String txId() { return txId; }
    public String time() { return time; }
    public String message() { return message; }

    /** Copy of this entry with a different outcome and message (held -> rejected). */
    public DirectorOutcome withOutcome(String newOutcome, String newMessage) {
        return new DirectorOutcome(seq, eventId, label, type, category, accountId, amount, newOutcome, txId, time, newMessage);
    }
}
