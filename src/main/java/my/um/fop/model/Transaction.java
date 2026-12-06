package my.um.fop.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import my.um.fop.exception.InsufficientBalanceException;
import my.um.fop.exception.InvalidTransactionAmountException;
import static my.um.fop.util.Json.quote;

/**
 * Abstract parent of every transaction. Subclasses decide the fee, validation and how
 * applyToAccount / reverseFromAccount move money, so LedgerService can apply them polymorphically
 * through a Transaction[] without any instanceof branching.
 */
public abstract class Transaction implements FinanceRecord {
    public final String id, accountId, category, description, extraField;
    public final BigDecimal amount;
    public final LocalDate date;
    public final boolean flagged;
    protected final BigDecimal outgoingFee;

    protected Transaction(String id, Account source, String category, BigDecimal amount, LocalDate date,
                          String description, boolean flagged, String extra) {
        this.id = FinanceFields.id(id);
        this.accountId = source.id;
        this.category = FinanceFields.required(category, "category");
        this.amount = amount;
        this.date = date;
        this.description = FinanceFields.text(description);
        this.flagged = flagged;
        this.extraField = FinanceFields.text(extra);
        this.outgoingFee = source.outgoingFee();
    }

    public static Transaction create(String type, String id, Account source, String category, String rawAmount,
                                     String date, String description, boolean flagged, String extra) {
        BigDecimal amount = FinanceFields.money(rawAmount);
        if (amount.signum() <= 0 || amount.compareTo(new BigDecimal("1000000.00")) > 0) {
            throw new InvalidTransactionAmountException("Transaction amount must be above zero and at most RM1000000.");
        }
        LocalDate day = LocalDate.parse(FinanceFields.required(date, "date"));
        return switch (FinanceFields.required(type, "type")) {
            case "EXPENSE" -> new ExpenseTransaction(id, source, category, amount, day, description, flagged, extra);
            case "INCOME" -> new IncomeTransaction(id, source, category, amount, day, description, flagged, extra);
            case "TRANSFER" -> new TransferTransaction(id, source, category, amount, day, description, flagged, extra);
            default -> throw new IllegalArgumentException("Unknown transaction type.");
        };
    }

    public String id() { return id; }
    /** Type keyword written as the first column of the pipe-delimited record. */
    public abstract String getRecordType();
    /** Fee this transaction adds on top of its amount when it leaves the account. */
    public abstract BigDecimal calculateFee();
    /** Checks pairing rules (e.g. transfers need a distinct target) before any money moves. */
    public abstract void validateTransaction(Account primary, Account secondary);
    /** Moves the money for this transaction on the affected accounts. */
    public abstract void applyToAccount(Account primary, Account secondary)
        throws InsufficientBalanceException, InvalidTransactionAmountException;
    /** Undoes applyToAccount when a transaction is deleted. */
    public abstract void reverseFromAccount(Account primary, Account secondary) throws InsufficientBalanceException;
    /** Short human-readable summary of this transaction for its category. */
    public abstract String getCategorySummary();
    public String targetAccountId() { return null; }
    public boolean isExpense() { return false; }
    public boolean isIncome() { return false; }
    public String reliefTag() {
        if (!isExpense() || !extraField.startsWith("RELIEF:")) return "NONE";
        String tag = extraField.substring(7).split(";", 2)[0];
        return switch (tag) {
            case "LIFESTYLE_TECH", "BOOKS", "INTERNET", "SPORTS", "SSPN" -> tag;
            default -> "NONE";
        };
    }

    public static String expenseMetadata(String type, String tag, String note) {
        String text = FinanceFields.text(note);
        if (tag == null || tag.isBlank() || "NONE".equals(tag)) return text;
        if (!"EXPENSE".equals(type)) throw new IllegalArgumentException("Relief tags apply to expenses only.");
        return switch (tag) {
            case "LIFESTYLE_TECH", "BOOKS", "INTERNET", "SPORTS", "SSPN" -> "RELIEF:" + tag + ";" + text;
            default -> throw new IllegalArgumentException("Unknown relief tag.");
        };
    }
    /** Pipe-delimited line persisted to data/transactions.txt. */
    public abstract String toFileRecord();

    protected String record(String type) {
        return String.join("|", type, id, accountId, category, amount.toPlainString(), date.toString(),
            description, Boolean.toString(flagged), extraField);
    }

    public String toJson() { return toJson(flagged); }
    public String toJson(boolean unusual) {
        return "{\"id\":" + quote(id) + ",\"type\":" + quote(getRecordType()) + ",\"accountId\":" + quote(accountId)
            + ",\"category\":" + quote(category) + ",\"amount\":" + quote(amount.toPlainString())
            + ",\"fee\":" + quote(calculateFee().toPlainString()) + ",\"date\":" + quote(date.toString())
            + ",\"description\":" + quote(description) + ",\"flagged\":" + unusual + ",\"extraField\":" + quote(extraField)
            + ",\"targetAccountId\":" + quote(targetAccountId()) + ",\"reliefTag\":" + quote(reliefTag()) + "}";
    }
}
