package my.um.fop.connector;

/** One read-only mock statement entry a connector reports for a linked account. */
public final class FeedEntry {
    public final String ref, type, category, amount, description;
    public final int daysAgo;

    public FeedEntry(String ref, String type, String category, String amount, int daysAgo, String description) {
        this.ref = ref;
        this.type = type;
        this.category = category;
        this.amount = amount;
        this.daysAgo = daysAgo;
        this.description = description;
    }
}
