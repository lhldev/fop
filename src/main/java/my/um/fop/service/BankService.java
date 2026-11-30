package my.um.fop.service;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import my.um.fop.exception.CorruptedDataFileException;
import my.um.fop.exception.DuplicateAccountException;
import my.um.fop.exception.EntityNotFoundException;
import my.um.fop.exception.InsufficientBalanceException;
import my.um.fop.exception.InvalidRequestException;
import my.um.fop.exception.InvalidTransactionAmountException;
import my.um.fop.model.Account;
import my.um.fop.model.Transaction;
import my.um.fop.repository.AccountRepository;
import my.um.fop.repository.LoanRepository;
import my.um.fop.repository.PayeeRepository;
import my.um.fop.repository.TransactionRepository;

/**
 * Shared core service wiring up the repositories and providing common
 * helpers (id generation, amount/date parsing, transaction recording).
 */
public class BankService {

    /** Directory holding the data files. */
    private final String dataDir;

    /** Repository of accounts. */
    private final AccountRepository accountRepository;

    /** Repository of transactions. */
    private final TransactionRepository transactionRepository;

    /** Repository of loans. */
    private final LoanRepository loanRepository;

    /** Repository of payees. */
    private final PayeeRepository payeeRepository;

    /**
     * Creates the service and loads all repositories from the given directory.
     *
     * @param dataDir directory of the data files
     * @throws IOException if a file cannot be read or written
     * @throws CorruptedDataFileException if a data file is malformed
     */
    public BankService(String dataDir) throws IOException, CorruptedDataFileException {
        this.dataDir = dataDir;
        this.accountRepository = new AccountRepository(dataDir);
        this.transactionRepository = new TransactionRepository(dataDir);
        this.loanRepository = new LoanRepository(dataDir);
        this.payeeRepository = new PayeeRepository(dataDir);
        this.accountRepository.load();
        this.transactionRepository.load();
        this.loanRepository.load();
        this.payeeRepository.load();
    }

    /**
     * Builds a service using FOP_DATA_DIR from the environment, then the
     * system properties, defaulting to "data".
     *
     * @return the initialised service
     * @throws IOException if a file cannot be read or written
     * @throws CorruptedDataFileException if a data file is malformed
     */
    public static BankService fromEnvironment() throws IOException, CorruptedDataFileException {
        String dir = System.getenv("FOP_DATA_DIR");
        if (dir == null || dir.trim().length() == 0) {
            dir = System.getProperty("FOP_DATA_DIR");
        }
        if (dir == null || dir.trim().length() == 0) {
            dir = "data";
        }
        return new BankService(dir);
    }

    /** Returns the account repository. */
    public AccountRepository getAccountRepository() {
        return accountRepository;
    }

    /** Returns the transaction repository. */
    public TransactionRepository getTransactionRepository() {
        return transactionRepository;
    }

    /** Returns the loan repository. */
    public LoanRepository getLoanRepository() {
        return loanRepository;
    }

    /** Returns the payee repository. */
    public PayeeRepository getPayeeRepository() {
        return payeeRepository;
    }

    /** Returns the data directory. */
    public String getDataDir() {
        return dataDir;
    }

    /**
     * Finds an account by id.
     *
     * @param id the account id
     * @return the account
     * @throws EntityNotFoundException if no such account exists
     */
    public Account requireAccount(String id) throws EntityNotFoundException {
        Account account = accountRepository.findById(id);
        if (account == null) {
            throw new EntityNotFoundException("Account not found: " + id);
        }
        return account;
    }

    /**
     * Parses and validates a monetary amount string.
     *
     * @param raw the raw amount string
     * @return the validated amount
     * @throws InvalidTransactionAmountException if null/blank, unparseable,
     *         non-positive, more than 2 decimal places, or above 50000.00
     */
    public static BigDecimal parseAmount(String raw) throws InvalidTransactionAmountException {
        if (raw == null || raw.trim().length() == 0) {
            throw new InvalidTransactionAmountException("Amount is missing");
        }
        BigDecimal value;
        try {
            value = new BigDecimal(raw.trim());
        } catch (NumberFormatException e) {
            throw new InvalidTransactionAmountException("Amount is not numeric: " + raw);
        }
        if (value.compareTo(BigDecimal.ZERO) <= 0) {
            throw new InvalidTransactionAmountException("Amount must be positive: " + raw);
        }
        if (value.stripTrailingZeros().scale() > 2) {
            throw new InvalidTransactionAmountException("Amount supports at most 2 decimal places: " + raw);
        }
        if (value.compareTo(new BigDecimal("50000.00")) > 0) {
            throw new InvalidTransactionAmountException("Amount exceeds the 50000.00 limit: " + raw);
        }
        return value;
    }

    /**
     * Parses an optional date; null or blank yields today.
     *
     * @param raw the raw date string
     * @return the parsed date or the current date
     * @throws InvalidRequestException if the date is unparseable
     */
    public static LocalDate parseDate(String raw) throws InvalidRequestException {
        if (raw == null || raw.trim().length() == 0) {
            return LocalDate.now();
        }
        try {
            return LocalDate.parse(raw.trim());
        } catch (java.time.format.DateTimeParseException e) {
            throw new InvalidRequestException("Invalid date: " + raw);
        }
    }

    /**
     * Generates an id from a prefix and 8 upper-case UUID characters.
     *
     * @param prefix the id prefix
     * @return the generated id
     */
    public static String newId(String prefix) {
        String hex = UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase();
        return prefix + "-" + hex;
    }

    /**
     * Trims a value and converts blank strings to null.
     *
     * @param value the raw value
     * @return the trimmed value or null when blank
     */
    public static String blankToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.length() == 0) {
            return null;
        }
        return trimmed;
    }

    /**
     * Rejects text that would corrupt the pipe-delimited .txt data files.
     * The value must not contain the pipe delimiter or line breaks, since
     * those characters would break the file format on disk.
     *
     * @param value the value to check; may be null
     * @param field the field name used in the error message
     * @throws InvalidRequestException if the value contains '|' or a line break
     */
    public static void requireSafeText(String value, String field) throws InvalidRequestException {
        if (value == null) {
            return;
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '|' || c == '\r' || c == '\n') {
                throw new InvalidRequestException(field + " must not contain '|' or line breaks");
            }
        }
    }

    /**
     * Atomically records a transaction against one or two accounts.
     *
     * @param tx the transaction to record
     * @param primary the primary account
     * @param secondary the optional secondary account
     * @throws DuplicateAccountException if the transaction id already exists
     * @throws InsufficientBalanceException if an account balance is insufficient
     * @throws InvalidTransactionAmountException if the amount is invalid
     * @throws IOException if persistence fails
     */
    public synchronized void record(Transaction tx, Account primary, Account secondary)
            throws DuplicateAccountException, InsufficientBalanceException,
            InvalidTransactionAmountException, IOException {
        if (tx == null || primary == null) {
            throw new IllegalArgumentException("Transaction and primary account are required");
        }
        if (transactionRepository.findById(tx.getId()) != null) {
            throw new DuplicateAccountException("Duplicate transaction id: " + tx.getId());
        }

        BigDecimal primaryBefore = primary.getBalance();
        BigDecimal secondaryBefore = secondary == null ? null : secondary.getBalance();
        boolean added = false;
        boolean accountsSaved = false;

        try {
            tx.applyToAccount(primary, secondary);
            transactionRepository.add(tx);
            added = true;
            accountRepository.save();
            accountsSaved = true;
            transactionRepository.save();
        } catch (Exception e) {
            primary.restoreBalance(primaryBefore);
            if (secondary != null) {
                secondary.restoreBalance(secondaryBefore);
            }
            if (added) {
                transactionRepository.removeById(tx.getId());
            }
            if (accountsSaved) {
                try {
                    accountRepository.save();
                } catch (IOException saveError) {
                    e.addSuppressed(saveError);
                }
            }
            if (e instanceof DuplicateAccountException) {
                throw (DuplicateAccountException) e;
            }
            if (e instanceof InsufficientBalanceException) {
                throw (InsufficientBalanceException) e;
            }
            if (e instanceof InvalidTransactionAmountException) {
                throw (InvalidTransactionAmountException) e;
            }
            if (e instanceof IOException) {
                throw (IOException) e;
            }
            if (e instanceof RuntimeException) {
                throw (RuntimeException) e;
            }
            throw new IOException("Failed to record transaction: " + e.getMessage(), e);
        }
    }

    /**
     * Undoes a previously successful {@link #record(Transaction, Account, Account)}
     * when the caller's own follow-up persistence failed after the money
     * movement was applied. Restores the balances, removes the transaction
     * and rewrites both files. The caller must already hold the lock on this
     * BankService. Any save failure is suppressed onto the given cause
     * instead of being thrown.
     *
     * @param tx the transaction that was recorded
     * @param primary the primary account
     * @param primaryBefore the primary account's balance before the transaction
     * @param secondary the optional secondary account, may be null
     * @param secondaryBefore the secondary account's balance before the
     *        transaction, may be null when there is no secondary account
     * @param cause the failure that triggered the undo; save errors are
     *        suppressed onto it
     */
    public synchronized void undoRecord(Transaction tx, Account primary, BigDecimal primaryBefore,
            Account secondary, BigDecimal secondaryBefore, Exception cause) {
        primary.restoreBalance(primaryBefore);
        if (secondary != null) {
            secondary.restoreBalance(secondaryBefore);
        }
        transactionRepository.removeById(tx.getId());
        try {
            accountRepository.save();
        } catch (IOException saveError) {
            cause.addSuppressed(saveError);
        }
        try {
            transactionRepository.save();
        } catch (IOException saveError) {
            cause.addSuppressed(saveError);
        }
    }
}
