package my.um.fop.model;

import my.um.fop.exception.CorruptedDataFileException;
import my.um.fop.exception.InsufficientBalanceException;
import my.um.fop.exception.InvalidTransactionAmountException;
import my.um.fop.util.Json;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Base class for all bank accounts. Holds the id, owner name, current
 * balance and a free-text extra field, and defines the record type,
 * balance limits and outgoing fee rules that subclasses provide.
 */
public abstract class Account {
    /** Unique account identifier, for example ACC-1A2B3C4D. */
    protected final String id;
    /** Display name of the account holder. */
    protected final String name;
    /** Current balance, always scale 2, HALF_UP. */
    protected BigDecimal balance;
    /** Free-text extra field, never null ("" when unused). */
    protected final String extraField;

    /**
     * Creates an account with a normalized 2-decimal balance.
     *
     * @param id unique account id
     * @param name holder name
     * @param balance opening balance
     * @param extraField free-text extra field, may be null or empty
     */
    protected Account(String id, String name, BigDecimal balance, String extraField) {
        this.id = safe(id);
        this.name = safe(name);
        this.balance = money(balance);
        this.extraField = safe(extraField);
    }

    /**
     * Rebuilds the correct Account subclass from a split line of
     * accounts.txt with columns TYPE|ID|NAME|BALANCE|EXTRA.
     *
     * @param cols the split columns of one line
     * @param fileName name of the file being read
     * @param lineNo 1-based line number of the record
     * @return the rebuilt account of the right subclass
     * @throws CorruptedDataFileException if the line is malformed
     */
    public static Account fromFileRecord(String[] cols, String fileName, int lineNo)
            throws CorruptedDataFileException {
        int found = cols == null ? 0 : cols.length;
        if (found != 5) {
            throw new CorruptedDataFileException(
                    fileName + " line " + lineNo + ": expected 5 columns, found " + found);
        }
        String type = safe(cols[0]);
        String id = safe(cols[1]);
        String name = safe(cols[2]);
        BigDecimal balance;
        try {
            balance = new BigDecimal(safe(cols[3])).setScale(2, RoundingMode.HALF_UP);
        } catch (NumberFormatException ex) {
            throw new CorruptedDataFileException(
                    fileName + " line " + lineNo + ": invalid balance '" + safe(cols[3]) + "'");
        }
        String extra = safe(cols[4]);
        if (id.isEmpty()) {
            throw new CorruptedDataFileException(
                    fileName + " line " + lineNo + ": missing account id");
        }
        switch (type) {
            case "SAVINGS":
                return new SavingsAccount(id, name, balance, extra);
            case "STUDENT_EWALLET":
                return new StudentEWalletAccount(id, name, balance, extra);
            case "STABLECOIN":
                return new StablecoinAccount(id, name, balance, extra);
            default:
                throw new CorruptedDataFileException(
                        fileName + " line " + lineNo + ": unknown account type '" + type + "'");
        }
    }

    /**
     * Returns the record type tag used in the data file, for example
     * SAVINGS.
     *
     * @return the record type tag
     */
    public abstract String getRecordType();

    /**
     * Returns the lowest balance this account may hold after a debit.
     *
     * @return the minimum balance, scale 2
     */
    public abstract BigDecimal getMinimumBalance();

    /**
     * Returns the highest balance this account may hold after a credit,
     * or null when there is no cap.
     *
     * @return the maximum balance or null for no cap
     */
    public abstract BigDecimal getMaximumBalance();

    /**
     * Returns the fee charged on outgoing money of the given amount.
     *
     * @param amount the outgoing amount
     * @return the fee, scale 2, HALF_UP
     */
    public abstract BigDecimal calculateFee(BigDecimal amount);

    /**
     * Removes money from the account, rejecting the operation if the
     * result would fall below the account minimum balance.
     *
     * @param total total amount to remove, including fees
     * @throws InsufficientBalanceException if the result is below minimum
     */
    public void debit(BigDecimal total) throws InsufficientBalanceException {
        BigDecimal remaining = balance.subtract(money(total));
        if (remaining.compareTo(getMinimumBalance()) < 0) {
            throw new InsufficientBalanceException(
                    "Account " + id + " balance would fall below the minimum "
                            + moneyString(getMinimumBalance()));
        }
        balance = remaining.setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Adds money to the account, rejecting the operation if the result
     * would exceed the account maximum balance.
     *
     * @param amount amount to add
     * @throws InvalidTransactionAmountException if a cap would be exceeded
     */
    public void credit(BigDecimal amount) throws InvalidTransactionAmountException {
        BigDecimal result = balance.add(money(amount));
        BigDecimal max = getMaximumBalance();
        if (max != null && result.compareTo(max) > 0) {
            throw new InvalidTransactionAmountException(
                    "Account " + id + " balance would exceed the maximum "
                            + moneyString(max));
        }
        balance = result.setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Restores the balance to a value captured earlier, bypassing all
     * minimum and maximum checks. Used only by the service to roll back
     * a failed operation, so the given value is trusted to be a valid
     * state of this account.
     *
     * @param previous the earlier balance to restore
     */
    public void restoreBalance(BigDecimal previous) {
        balance = money(previous);
    }

    /**
     * Returns the account id.
     *
     * @return the id
     */
    public String getId() {
        return id;
    }

    /**
     * Returns the holder name.
     *
     * @return the name
     */
    public String getName() {
        return name;
    }

    /**
     * Returns the current balance.
     *
     * @return the balance, scale 2
     */
    public BigDecimal getBalance() {
        return balance;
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
     * Builds the pipe-separated file record TYPE|ID|NAME|BALANCE|EXTRA,
     * with pipes and newlines in the id, name and extra field replaced
     * by spaces so a pipe can never add a column to accounts.txt.
     *
     * @return the file record line
     */
    public String toFileRecord() {
        return getRecordType() + "|" + sanitize(id) + "|" + sanitize(name) + "|"
                + moneyString(balance) + "|" + sanitize(extraField);
    }

    /**
     * Builds the JSON representation of the account, with money values as
     * 2-decimal strings and maximumBalance null when there is no cap.
     *
     * @return the JSON object as a string
     */
    public String toJson() {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"id\":").append(Json.quote(id));
        sb.append(",\"type\":").append(Json.quote(getRecordType()));
        sb.append(",\"name\":").append(Json.quote(name));
        sb.append(",\"balance\":\"").append(moneyString(balance)).append("\"");
        sb.append(",\"minimumBalance\":\"").append(moneyString(getMinimumBalance())).append("\"");
        BigDecimal max = getMaximumBalance();
        if (max == null) {
            sb.append(",\"maximumBalance\":null");
        } else {
            sb.append(",\"maximumBalance\":\"").append(moneyString(max)).append("\"");
        }
        sb.append(",\"extraField\":").append(Json.quote(extraField));
        sb.append("}");
        return sb.toString();
    }

    /**
     * Builds a short human-readable line for the text menu.
     *
     * @return the display line
     */
    public String toDisplayString() {
        return "[" + getRecordType() + "] " + name + " (" + id + ") balance "
                + moneyString(balance);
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
