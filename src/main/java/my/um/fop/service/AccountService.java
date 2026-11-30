package my.um.fop.service;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;

import my.um.fop.exception.DuplicateAccountException;
import my.um.fop.exception.EntityNotFoundException;
import my.um.fop.exception.InsufficientBalanceException;
import my.um.fop.exception.InvalidRequestException;
import my.um.fop.exception.InvalidTransactionAmountException;
import my.um.fop.model.Account;
import my.um.fop.model.ExpenseTransaction;
import my.um.fop.model.IncomeTransaction;
import my.um.fop.model.SavingsAccount;
import my.um.fop.model.StablecoinAccount;
import my.um.fop.model.StudentEWalletAccount;
import my.um.fop.model.Transaction;
import my.um.fop.util.Json;

/**
 * Account operations: listing, creating, deleting, deposits and withdrawals.
 */
public class AccountService {

    /** Shared core service holding the repositories. */
    private final BankService core;

    /**
     * Creates the account service on top of a shared core.
     *
     * @param core the shared bank service
     */
    public AccountService(BankService core) {
        this.core = core;
    }

    /**
     * Returns all accounts as an exact-sized array.
     *
     * @return all accounts
     */
    public Account[] getAccounts() {
        return core.getAccountRepository().getAll();
    }

    /**
     * Lists all accounts as JSON.
     *
     * @return {"accounts":[...],"count":n}
     */
    public String listAccounts() {
        Account[] accounts = core.getAccountRepository().getAll();
        StringBuilder sb = new StringBuilder();
        sb.append("{\"accounts\":[");
        for (int i = 0; i < accounts.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(accounts[i].toJson());
        }
        sb.append("],\"count\":").append(accounts.length).append('}');
        return sb.toString();
    }

    /**
     * Returns one account as JSON.
     *
     * @param id the account id
     * @return the account JSON
     * @throws EntityNotFoundException if the account does not exist
     */
    public String getAccount(String id) throws EntityNotFoundException {
        return core.requireAccount(id).toJson();
    }

    /**
     * Creates a new account and saves it.
     *
     * @ id optional id, generated when blank
     * @param type SAVINGS, STUDENT_EWALLET or STABLECOIN
     * @param name account holder name
     * @param balance optional opening balance string
     * @param extraField optional free-text extra field
     * @return the new account JSON
     * @throws InvalidRequestException for a bad type, blank name or unsafe id
     * @throws InvalidTransactionAmountException for a bad opening balance
     * @throws DuplicateAccountException if the id already exists
     * @throws IOException if persistence fails
     */
    public String createAccount(String id, String type, String name, String balance,
            String extraField) throws InvalidRequestException, InvalidTransactionAmountException,
            DuplicateAccountException, IOException {
        synchronized (core) {
            BankService.requireSafeText(id, "Account id");
            String accType = type == null ? "" : type.trim().toUpperCase();
            String accName = name == null ? "" : name.trim();
            if (accName.length() == 0) {
                throw new InvalidRequestException("Account name is required");
            }

            String accId = BankService.blankToNull(id);
            if (accId == null) {
                accId = BankService.newId("ACC");
            }

            Account account;
            if ("SAVINGS".equals(accType)) {
                account = new SavingsAccount(accId, accName, BigDecimal.ZERO);
            } else if ("STUDENT_EWALLET".equals(accType)) {
                account = new StudentEWalletAccount(accId, accName, BigDecimal.ZERO);
            } else if ("STABLECOIN".equals(accType)) {
                account = new StablecoinAccount(accId, accName, BigDecimal.ZERO);
            } else {
                throw new InvalidRequestException("Unknown account type: " + type);
            }
            account = rebuildWithBalance(account, balance);
            applyOpeningBalance(account);

            if (core.getAccountRepository().findById(accId) != null) {
                throw new DuplicateAccountException("Duplicate account id: " + accId);
            }

            String extra = extraField == null ? "" : extraField.trim();
            Account stored = rebuildWithExtra(account, extra);
            core.getAccountRepository().add(stored);
            core.getAccountRepository().save();
            return stored.toJson();
        }
    }

    /**
     * Deletes an account and saves the change.
     *
     * @param id the account id
     * @return {"deleted":"<id>"}
     * @throws EntityNotFoundException if the account does not exist
     * @throws InvalidRequestException if the balance is non-zero or a loan is
     *         ACTIVE or PENDING on it
     * @throws IOException if persistence fails
     */
    public String deleteAccount(String id) throws EntityNotFoundException,
            InvalidRequestException, IOException {
        synchronized (core) {
            Account account = core.requireAccount(id);
            if (account.getBalance().compareTo(BigDecimal.ZERO) != 0) {
                throw new InvalidRequestException("Account balance must be zero before deletion: "
                        + account.getBalance().toPlainString());
            }
            my.um.fop.model.Loan[] loans = core.getLoanRepository().getAll();
            for (int i = 0; i < loans.length; i++) {
                if (account.getId().equals(loans[i].getAccountId())
                        && ("ACTIVE".equals(loans[i].getStatus()) || "PENDING".equals(loans[i].getStatus()))) {
                    throw new InvalidRequestException("Account has a " + loans[i].getStatus()
                            + " loan: " + loans[i].getId());
                }
            }
            core.getAccountRepository().removeById(id);
            core.getAccountRepository().save();
            return "{\"deleted\":" + Json.quote(id) + "}";
        }
    }

    /**
     * Deposits money into an account.
     *
     * @param accountId the account id
     * @param amount the amount string
     * @param description optional description, defaults to the category
     * @param date optional ISO date, defaults to today
     * @return {"transaction":...,"account":...}
     * @throws EntityNotFoundException if the account does not exist
     * @throws InvalidTransactionAmountException for a bad amount
     * @throws InvalidRequestException for a bad date
     * @throws InsufficientBalanceException if the account cap is breached
     * @throws DuplicateAccountException if the generated id exists
     * @throws IOException if persistence fails
     */
    public String deposit(String accountId, String amount, String description,
            String date) throws EntityNotFoundException, InvalidTransactionAmountException,
            InvalidRequestException, InsufficientBalanceException, DuplicateAccountException,
            IOException {
        synchronized (core) {
            Account account = core.requireAccount(accountId);
            BigDecimal value = BankService.parseAmount(amount);
            LocalDate when = BankService.parseDate(date);
            String desc = BankService.blankToNull(description);
            if (desc == null) {
                desc = "Cash Deposit";
            }
            Transaction tx = new IncomeTransaction(BankService.newId("TX"), account.getId(),
                    "Cash Deposit", value, when, desc, null);
            core.record(tx, account, null);
            StringBuilder sb = new StringBuilder();
            sb.append("{\"transaction\":").append(tx.toJson());
            sb.append(",\"account\":").append(account.toJson()).append('}');
            return sb.toString();
        }
    }

    /**
     * Withdraws money from an account.
     *
     * @param accountId the account id
     * @param amount the amount string
     * @param description optional description, defaults to the category
     * @param date optional ISO date, defaults to today
     * @return {"transaction":...,"account":...}
     * @throws EntityNotFoundException if the account does not exist
     * @throws InvalidTransactionAmountException for a bad amount
     * @throws InvalidRequestException for a bad date
     * @throws InsufficientBalanceException if the balance is insufficient
     * @throws DuplicateAccountException if the generated id exists
     * @throws IOException if persistence fails
     */
    public String withdraw(String accountId, String amount, String description,
            String date) throws EntityNotFoundException, InvalidTransactionAmountException,
            InvalidRequestException, InsufficientBalanceException, DuplicateAccountException,
            IOException {
        synchronized (core) {
            Account account = core.requireAccount(accountId);
            BigDecimal value = BankService.parseAmount(amount);
            LocalDate when = BankService.parseDate(date);
            String desc = BankService.blankToNull(description);
            if (desc == null) {
                desc = "Cash Withdrawal";
            }
            Transaction tx = new ExpenseTransaction(BankService.newId("TX"), account.getId(),
                    "Cash Withdrawal", value, when, desc, null);
            core.record(tx, account, null);
            StringBuilder sb = new StringBuilder();
            sb.append("{\"transaction\":").append(tx.toJson());
            sb.append(",\"account\":").append(account.toJson()).append('}');
            return sb.toString();
        }
    }

    /**
     * Parses the opening balance and returns a copy of the account with it.
     *
     * @param account the account to rebuild
     * @param balance the raw opening balance string
     * @return an account holding the parsed balance
     * @throws InvalidTransactionAmountException for a bad opening balance
     */
    private static Account rebuildWithBalance(Account account, String balance)
            throws InvalidTransactionAmountException {
        BigDecimal opening = parseOpeningBalance(balance);
        if ("SAVINGS".equals(account.getRecordType())) {
            return new SavingsAccount(account.getId(), account.getName(), opening, account.getExtraField());
        }
        if ("STUDENT_EWALLET".equals(account.getRecordType())) {
            return new StudentEWalletAccount(account.getId(), account.getName(), opening, account.getExtraField());
        }
        return new StablecoinAccount(account.getId(), account.getName(), opening, account.getExtraField());
    }

    /**
     * Returns a copy of the account with the given extra field.
     *
     * @param account the account to rebuild
     * @param extra the extra field value
     * @return an account holding the extra field
     */
    private static Account rebuildWithExtra(Account account, String extra) {
        if ("SAVINGS".equals(account.getRecordType())) {
            return new SavingsAccount(account.getId(), account.getName(), account.getBalance(), extra);
        }
        if ("STUDENT_EWALLET".equals(account.getRecordType())) {
            return new StudentEWalletAccount(account.getId(), account.getName(), account.getBalance(), extra);
        }
        return new StablecoinAccount(account.getId(), account.getName(), account.getBalance(), extra);
    }

    /**
     * Parses an opening balance string.
     *
     * @param raw the raw balance string, blank means zero
     * @return the validated 2dp balance
     * @throws InvalidTransactionAmountException if unparseable, negative or
     *         more than 2 decimal places
     */
    private static BigDecimal parseOpeningBalance(String raw) throws InvalidTransactionAmountException {
        if (raw == null || raw.trim().length() == 0) {
            return new BigDecimal("0.00");
        }
        BigDecimal value;
        try {
            value = new BigDecimal(raw.trim());
        } catch (NumberFormatException e) {
            throw new InvalidTransactionAmountException("Opening balance is not numeric: " + raw);
        }
        if (value.compareTo(BigDecimal.ZERO) < 0) {
            throw new InvalidTransactionAmountException("Opening balance cannot be negative: " + raw);
        }
        if (value.stripTrailingZeros().scale() > 2) {
            throw new InvalidTransactionAmountException("Opening balance supports at most 2 decimal places: " + raw);
        }
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Credits the opening balance and validates the account limits.
     *
     * @param account the account to fund
     * @throws InvalidTransactionAmountException if the opening balance breaks
     *         the minimum or maximum balance rule
     */
    private static void applyOpeningBalance(Account account) throws InvalidTransactionAmountException {
        BigDecimal opening = account.getBalance();
        if (opening.compareTo(account.getMinimumBalance()) < 0) {
            throw new InvalidTransactionAmountException("Opening balance below the minimum of "
                    + account.getMinimumBalance().toPlainString() + ": " + opening.toPlainString());
        }
        BigDecimal max = account.getMaximumBalance();
        if (max != null && opening.compareTo(max) > 0) {
            throw new InvalidTransactionAmountException("Opening balance above the maximum of "
                    + max.toPlainString() + ": " + opening.toPlainString());
        }
    }
}
