package my.um.fop.model;

import java.math.BigDecimal;
import my.um.fop.exception.InsufficientBalanceException;
import my.um.fop.exception.InvalidTransactionAmountException;
import static my.um.fop.util.Json.quote;

public abstract class Account implements FinanceRecord {
    public final String id, name, extraField;
    private BigDecimal balance;

    protected Account(String id, String name, BigDecimal balance, String extra) {
        this.id = FinanceFields.id(id);
        this.name = FinanceFields.required(name, "name");
        this.balance = balance;
        this.extraField = FinanceFields.text(extra);
    }

    public static Account create(String type, String id, String name, String balance, String extra) {
        Account account = restore(type, id, name, balance, extra);
        account.requireWithinMaximum(account.balance);
        return account;
    }

    /** Preserves existing wallet balances so customers can spend down amounts above today's cap. */
    public static Account restore(String type, String id, String name, String balance, String extra) {
        BigDecimal amount = FinanceFields.money(balance);
        Account account = switch (FinanceFields.required(type, "type")) {
            case "SAVINGS" -> new SavingsAccount(id, name, amount, extra);
            case "STUDENT_EWALLET" -> new StudentEWalletAccount(id, name, amount, extra);
            case "STABLECOIN" -> new StablecoinAccount(id, name, amount, extra);
            default -> throw new IllegalArgumentException("Unknown account type.");
        };
        if (amount.compareTo(account.minimumBalance()) < 0) {
            throw new InsufficientBalanceException("Balance below minimum for " + id);
        }
        return account;
    }

    public String id() { return id; }
    public BigDecimal balance() { return balance; }
    public abstract String getRecordType();
    public abstract BigDecimal minimumBalance();
    public abstract BigDecimal outgoingFee();
    public abstract String toFileRecord();
    protected BigDecimal maximumBalance() { return null; }

    protected String record(String type) {
        return String.join("|", type, id, name, balance.toPlainString(), extraField);
    }

    public void debit(BigDecimal amount) {
        BigDecimal result = balance.subtract(amount);
        if (result.compareTo(minimumBalance()) < 0) {
            throw new InsufficientBalanceException("Insufficient spendable balance in " + id);
        }
        balance = result;
    }

    public void validateCredit(BigDecimal amount) { requireWithinMaximum(balance.add(amount)); }

    public void credit(BigDecimal amount) {
        BigDecimal result = balance.add(amount);
        requireWithinMaximum(result);
        balance = result;
    }

    private void requireWithinMaximum(BigDecimal amount) {
        BigDecimal maximum = maximumBalance();
        if (maximum != null && amount.compareTo(maximum) > 0) {
            throw new InvalidTransactionAmountException("Balance would exceed RM" + maximum.toPlainString() + " for " + id);
        }
    }

    public String toJson() {
        return "{\"id\":" + quote(id) + ",\"type\":" + quote(getRecordType()) + ",\"name\":" + quote(name)
            + ",\"balance\":" + quote(balance.toPlainString()) + ",\"extraField\":" + quote(extraField) + "}";
    }
}
