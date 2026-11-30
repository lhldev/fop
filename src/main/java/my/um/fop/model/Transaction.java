package my.um.fop.model;

import my.um.fop.exception.CorruptedDataFileException;
import my.um.fop.util.Json;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;

/**
 * Base class for all bank transactions. Holds the common fields and
 * delegates the balance effect to subclasses through applyToAccount.
 */
public abstract class Transaction {
    /** Unique transaction identifier, for example TX-1A2B3C4D. */
    protected final String id;
    /** Id of the account the transaction belongs to. */
    protected final String accountId;
    /** Category label, for example Food or Bills. */
    protected final String category;
    /** Transaction amount, always scale 2, HALF_UP. */
    protected final BigDecimal amount;
    /** Transaction date. */
    protected final LocalDate date;
    /** Free-text description. */
    protected final String description;
    /** Whether the transaction has been flagged for review. */
    protected final boolean flagged;
    /** Free-text extra field, never null ("" when unused). */
    protected final String extraField;

    /**
     * Creates a transaction with a normalized 2-decimal amount.
     *
     * @param id unique transaction id
     * @param accountId owning account id
     * @param category category label
     * @param amount transaction amount
     * @param date transaction date
     * @param description free-text description
     * @param flagged whether the transaction is flagged
     * @param extraField free-text extra field, may be null or empty
     */
    protected Transaction(String id, String accountId, String category, BigDecimal amount,
            LocalDate date, String description, boolean flagged, String extraField) {
        this.id = safe(id);
        this.accountId = safe(accountId);
        this.category = safe(category);
        this.amount = money(amount);
        this.date = date;
        this.description = safe(description);
        this.flagged = flagged;
        this.extraField = safe(extraField);
    }

    /**
     * Rebuilds the correct Transaction subclass from a split line of
     * transactions.txt with columns
     * TX_TYPE|ID|ACCOUNT_ID|CATEGORY|AMOUNT|DATE_ISO|DESCRIPTION|FLAGGED|EXTRA.
     *
     * @param cols the split columns of one line
     * @param fileName name of the file being read
     * @param lineNo 1-based line number of the record
     * @return the rebuilt transaction of the right subclass
     * @throws CorruptedDataFileException if the line is malformed
     */
    public static Transaction fromFileRecord(String[] cols, String fileName, int lineNo)
            throws CorruptedDataFileException {
        int found = cols == null ? 0 : cols.length;
        if (found != 9) {
            throw new CorruptedDataFileException(
                    fileName + " line " + lineNo + ": expected 9 columns, found " + found);
        }
        String type = safe(cols[0]);
        String id = safe(cols[1]);
        String accountId = safe(cols[2]);
        String category = safe(cols[3]);
        BigDecimal amount;
        try {
            amount = new BigDecimal(safe(cols[4])).setScale(2, RoundingMode.HALF_UP);
        } catch (NumberFormatException ex) {
            throw new CorruptedDataFileException(
                    fileName + " line " + lineNo + ": invalid amount '" + safe(cols[4]) + "'");
        }
        LocalDate date;
        try {
            date = LocalDate.parse(safe(cols[5]));
        } catch (DateTimeParseException ex) {
            throw new CorruptedDataFileException(
                    fileName + " line " + lineNo + ": invalid date '" + safe(cols[5]) + "'");
        }
        String description = safe(cols[6]);
        String flaggedRaw = safe(cols[7]);
        boolean flagged;
        if (flaggedRaw.equalsIgnoreCase("true")) {
            flagged = true;
        } else if (flaggedRaw.equalsIgnoreCase("false")) {
            flagged = false;
        } else {
            throw new CorruptedDataFileException(
                    fileName + " line " + lineNo + ": invalid flagged value '" + flaggedRaw + "'");
        }
        String extra = safe(cols[8]);
        if (id.isEmpty() || accountId.isEmpty()) {
            throw new CorruptedDataFileException(
                    fileName + " line " + lineNo + ": missing transaction id or account id");
        }
        switch (type) {
            case "EXPENSE":
                return new ExpenseTransaction(id, accountId, category, amount, date,
                        description, flagged, extra);
            case "INCOME":
                return new IncomeTransaction(id, accountId, category, amount, date,
                        description, flagged, extra);
            case "TRANSFER":
                return new TransferTransaction(id, accountId, amount, date, description,
                        flagged, extra);
            default:
                throw new CorruptedDataFileException(
                        fileName + " line " + lineNo + ": unknown transaction type '" + type + "'");
        }
    }

    /**
     * Returns the record type tag used in the data file, for example
     * EXPENSE.
     *
     * @return the record type tag
     */
    public abstract String getRecordType();

    /**
     * Applies the transaction effect to the accounts, throwing on any
     * failure. Implementations must leave balances unchanged when they
     * throw.
     *
     * @param primary the account money leaves or enters
     * @param secondary the other account for transfers, otherwise null
     * @throws my.um.fop.exception.InsufficientBalanceException if a debit
     *         would go below the minimum balance
     * @throws my.um.fop.exception.InvalidTransactionAmountException if the
     *         transaction cannot be applied
     */
    public abstract void applyToAccount(Account primary, Account secondary)
            throws my.um.fop.exception.InsufficientBalanceException,
            my.um.fop.exception.InvalidTransactionAmountException;

    /**
     * Returns the transaction id.
     *
     * @return the id
     */
    public String getId() {
        return id;
    }

    /**
     * Returns the owning account id.
     *
     * @return the account id
     */
    public String getAccountId() {
        return accountId;
    }

    /**
     * Returns the category label.
     *
     * @return the category
     */
    public String getCategory() {
        return category;
    }

    /**
     * Returns the transaction amount.
     *
     * @return the amount, scale 2
     */
    public BigDecimal getAmount() {
        return amount;
    }

    /**
     * Returns the transaction date.
     *
     * @return the date, or null when never set
     */
    public LocalDate getDate() {
        return date;
    }

    /**
     * Returns the description.
     *
     * @return the description, "" when empty
     */
    public String getDescription() {
        return description;
    }

    /**
     * Returns whether the transaction is flagged.
     *
     * @return true when flagged
     */
    public boolean isFlagged() {
        return flagged;
    }

    /**
     * Returns the free-text extra field.
     *
     * @return the extra field, "" when unused
     */
    public String getExtraField() {
        return extraField;
    }

    /**
     * Builds the pipe-separated file record
     * TX_TYPE|ID|ACCOUNT_ID|CATEGORY|AMOUNT|DATE_ISO|DESCRIPTION|FLAGGED|EXTRA,
     * with pipes and newlines in free text replaced by spaces.
     *
     * @return the file record line
     */
    public String toFileRecord() {
        return getRecordType() + "|" + sanitize(id) + "|" + sanitize(accountId) + "|"
                + sanitize(category) + "|"
                + moneyString(amount) + "|" + (date == null ? "" : date.toString()) + "|"
                + sanitize(description) + "|" + flagged + "|" + sanitize(extraField);
    }

    /**
     * Builds the JSON representation of the transaction, with the amount
     * as a 2-decimal string and the flagged flag as a JSON boolean.
     *
     * @return the JSON object as a string
     */
    public String toJson() {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"id\":").append(Json.quote(id));
        sb.append(",\"type\":").append(Json.quote(getRecordType()));
        sb.append(",\"accountId\":").append(Json.quote(accountId));
        sb.append(",\"category\":").append(Json.quote(category));
        sb.append(",\"amount\":\"").append(moneyString(amount)).append("\"");
        sb.append(",\"date\":\"").append(date == null ? "" : date.toString()).append("\"");
        sb.append(",\"description\":").append(Json.quote(description));
        sb.append(",\"flagged\":").append(flagged);
        sb.append(",\"extraField\":").append(Json.quote(extraField));
        appendJsonFields(sb);
        sb.append("}");
        return sb.toString();
    }

    /**
     * Builds a short human-readable line for the text menu.
     *
     * @return the display line
     */
    public String toDisplayString() {
        return "[" + getRecordType() + "] " + (date == null ? "no date" : date.toString())
                + " " + category + " " + moneyString(amount) + " " + description
                + " (" + id + ", account " + accountId + ")"
                + (flagged ? " [FLAGGED]" : "");
    }

    /**
     * Hook allowing subclasses to append extra JSON fields before the
     * closing brace. The default appends nothing.
     *
     * @param sb the builder holding the JSON object so far
     */
    protected void appendJsonFields(StringBuilder sb) {
        // no extra fields by default
    }

    /**
     * Normalizes a BigDecimal to scale 2 HALF_UP, treating null as zero.
     *
     * @param value the value to normalize
     * @return the normalized value
     */
    protected static BigDecimal money(BigDecimal value) {
        if (value == null) {
            return new BigDecimal("0.00");
        }
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Formats a BigDecimal as a plain 2-decimal string.
     *
     * @param value the value to format
     * @return the formatted string
     */
    protected static String moneyString(BigDecimal value) {
        return money(value).toPlainString();
    }

    /**
     * Replaces pipe characters and newlines with spaces so the record
     * cannot break the file format.
     *
     * @param value the raw text
     * @return the sanitized text
     */
    protected static String sanitize(String value) {
        if (value == null) {
            return "";
        }
        return value.replace('|', ' ').replace('\n', ' ').replace('\r', ' ');
    }

    /**
     * Trims a nullable string to a non-null empty-safe value.
     *
     * @param value the raw string
     * @return the trimmed string, "" when null
     */
    protected static String safe(String value) {
        return value == null ? "" : value.trim();
    }
}
