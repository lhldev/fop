package my.um.fop.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import my.um.fop.exception.InsufficientBalanceException;
import my.um.fop.exception.InvalidTransactionAmountException;
import static my.um.fop.util.Json.quote;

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
    public abstract String getRecordType();
    public abstract BigDecimal calculateFee();
    public abstract void validateTransaction(Account primary, Account secondary);
    public abstract void applyToAccount(Account primary, Account secondary)
        throws InsufficientBalanceException, InvalidTransactionAmountException;
    public abstract void reverseFromAccount(Account primary, Account secondary) throws InsufficientBalanceException;
    public abstract String getCategorySummary();
    public String targetAccountId() { return null; }
    public boolean isExpense() { return false; }
    public boolean isIncome() { return false; }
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
            + ",\"targetAccountId\":" + quote(targetAccountId()) + "}";
    }
}
