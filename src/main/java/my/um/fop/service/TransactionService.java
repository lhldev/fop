package my.um.fop.service;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;

import my.um.fop.exception.DuplicateAccountException;
import my.um.fop.exception.EntityNotFoundException;
import my.um.fop.exception.InsufficientBalanceException;
import my.um.fop.exception.InvalidRequestException;
import my.um.fop.exception.InvalidTransactionAmountException;
import my.um.fop.model.Account;
import my.um.fop.model.ExpenseTransaction;
import my.um.fop.model.IncomeTransaction;
import my.um.fop.model.Transaction;
import my.um.fop.model.TransferTransaction;
import my.um.fop.util.Json;

/**
 * Service covering transaction listing, creation and the mock DuitNow feed.
 */
public class TransactionService {

    /** Shared core providing repositories and recording logic. */
    private final BankService core;

    /**
     * Creates the transaction service on top of a shared core.
     *
     * @param core the shared bank core
     */
    public TransactionService(BankService core) {
        this.core = core;
    }

    /**
     * Filters and sorts transactions; every filter argument is optional.
     *
     * @param accountId source or (for TRANSFER) target account id
     * @param category case-insensitive category equality filter
     * @param type case-insensitive record type equality filter
     * @param q case-insensitive substring of description or category
     * @param sortBy "amount" or "date" (default)
     * @param order "asc" or "desc" (default)
     * @return exact-size array sorted by the requested key and order
     */
    public Transaction[] findTransactions(String accountId, String category, String type, String q,
            String sortBy, String order) {
        Transaction[] all = core.getTransactionRepository().getAll();
        int matched = 0;
        for (int i = 0; i < all.length; i++) {
            if (matches(all[i], accountId, category, type, q)) {
                matched++;
            }
        }
        Transaction[] result = new Transaction[matched];
        int index = 0;
        for (int i = 0; i < all.length; i++) {
            if (matches(all[i], accountId, category, type, q)) {
                result[index] = all[i];
                index++;
            }
        }
        insertionSort(result, sortBy, order);
        return result;
    }

    /**
     * Lists transactions matching the filters as JSON.
     *
     * @param accountId optional account filter
     * @param category optional category filter
     * @param type optional type filter
     * @param q optional substring filter
     * @param sortBy optional sort key ("amount" or "date")
     * @param order optional sort order ("asc" or "desc")
     * @return {"transactions":[...],"count":n}
     */
    public String listTransactions(String accountId, String category, String type, String q,
            String sortBy, String order) {
        Transaction[] found = findTransactions(accountId, category, type, q, sortBy, order);
        StringBuilder sb = new StringBuilder();
        sb.append("{\"transactions\":[");
        for (int i = 0; i < found.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(found[i].toJson());
        }
        sb.append("],\"count\":").append(found.length).append('}');
        return sb.toString();
    }

    /**
     * Fetches a single transaction by id.
     *
     * @param id the transaction id
     * @return the transaction JSON
     * @throws EntityNotFoundException if no such transaction exists
     */
    public String getTransaction(String id) throws EntityNotFoundException {
        if (id == null || id.trim().length() == 0) {
            throw new EntityNotFoundException("Transaction id is missing");
        }
        Transaction tx = core.getTransactionRepository().findById(id.trim());
        if (tx == null) {
            throw new EntityNotFoundException("Transaction not found: " + id);
        }
        return tx.toJson();
    }

    /**
     * Creates and applies an EXPENSE, INCOME or TRANSFER transaction.
     *
     * @param type EXPENSE, INCOME or TRANSFER (case-insensitive)
     * @param id optional id, generated when blank
     * @param accountId the source account id
     * @param category category label (required for EXPENSE and INCOME)
     * @param amount transaction amount
     * @param date optional ISO date, defaults to today
     * @param description free-text description
     * @param extraField free-text extra field or transfer target
     * @param targetAccountId transfer target account id
     * @return {"transaction":...,"account":...[, "targetAccount":...]}
     * @throws InvalidRequestException on bad type, unsafe text or missing category/target
     * @throws InvalidTransactionAmountException on a bad amount or transfer target
     * @throws InsufficientBalanceException if a debit is not possible
     * @throws DuplicateAccountException on a duplicate transaction id
     * @throws EntityNotFoundException if an account does not exist
     * @throws IOException if persistence fails
     */
    public String createTransaction(String type, String id, String accountId,
            String category, String amount, String date, String description, String extraField,
            String targetAccountId)
            throws InvalidRequestException, InvalidTransactionAmountException,
            InsufficientBalanceException, DuplicateAccountException,
            EntityNotFoundException, IOException {
        synchronized (core) {
            BankService.requireSafeText(id, "Transaction id");
            BankService.requireSafeText(category, "Category");
            String kind = normalize(type);
            if (kind == null) {
                throw new InvalidRequestException("Unknown transaction type: " + type);
            }
            String txId = BankService.blankToNull(id);
            if (txId == null) {
                txId = BankService.newId("TX");
            }
            String account = BankService.blankToNull(accountId);
            if (account == null) {
                throw new InvalidRequestException("Account id is missing");
            }
            BigDecimal amt = BankService.parseAmount(amount);
            LocalDate when = BankService.parseDate(date);
            String desc = BankService.blankToNull(description);
            String extra = BankService.blankToNull(extraField);

            Account primary;
            Account secondary = null;
            Transaction tx;
            if ("TRANSFER".equals(kind)) {
                String target = BankService.blankToNull(targetAccountId);
                if (target == null) {
                    target = extra;
                }
                if (target == null) {
                    throw new InvalidRequestException("Transfer requires a target account id");
                }
                primary = core.requireAccount(account);
                secondary = core.requireAccount(target);
                tx = new TransferTransaction(txId, account, amt, when, desc, target);
            } else {
                String cat = BankService.blankToNull(category);
                if (cat == null) {
                    throw new InvalidRequestException("Category is required for " + kind + " transactions");
                }
                primary = core.requireAccount(account);
                if ("EXPENSE".equals(kind)) {
                    tx = new ExpenseTransaction(txId, account, cat, amt, when, desc, extra);
                } else {
                    tx = new IncomeTransaction(txId, account, cat, amt, when, desc, extra);
                }
            }

            core.record(tx, primary, secondary);

            StringBuilder sb = new StringBuilder();
            sb.append("{\"transaction\":").append(tx.toJson());
            sb.append(",\"account\":").append(primary.toJson());
            if (secondary != null) {
                sb.append(",\"targetAccount\":").append(secondary.toJson());
            }
            sb.append('}');
            return sb.toString();
        }
    }

    /**
     * Imports the fixed 4-entry mock DuitNow feed for an account, skipping
     * entries whose ids already exist.
     *
     * @param accountId the account to import for
     * @return {"imported":n,"skipped":m,"transactions":[newly imported]}
     * @throws InvalidRequestException never directly
     * @throws InvalidTransactionAmountException on a bad amount or target
     * @throws InsufficientBalanceException if a debit is not possible
     * @throws DuplicateAccountException on a duplicate feed id
     * @throws EntityNotFoundException if the account does not exist
     * @throws IOException if persistence fails
     */
    public String syncDuitNowFeed(String accountId)
            throws InvalidRequestException, InvalidTransactionAmountException,
            InsufficientBalanceException, DuplicateAccountException,
            EntityNotFoundException, IOException {
        synchronized (core) {
            String account = BankService.blankToNull(accountId);
            if (account == null) {
                throw new InvalidRequestException("Account id is missing");
            }
            Account primary = core.requireAccount(account);
            LocalDate today = LocalDate.now();

            Transaction[] imported = new Transaction[4];
            int importedCount = 0;
            int skipped = 0;

            for (int i = 1; i <= 4; i++) {
                String id = "DN-" + account + "-" + i;
                if (core.getTransactionRepository().findById(id) != null) {
                    skipped++;
                    continue;
                }
                Transaction tx;
                if (i == 1) {
                    tx = new IncomeTransaction(id, account, "PTPTN disbursement",
                            new BigDecimal("150.00"), today, "PTPTN disbursement", null);
                } else if (i == 2) {
                    tx = new ExpenseTransaction(id, account, "Food",
                            new BigDecimal("12.50"), today, "Mamak via DuitNow QR", null);
                } else if (i == 3) {
                    tx = new ExpenseTransaction(id, account, "Transport",
                            new BigDecimal("35.00"), today, "Touch n Go reload", null);
                } else {
                    tx = new ExpenseTransaction(id, account, "Food",
                            new BigDecimal("8.90"), today, "Grab Food", null);
                }
                core.record(tx, primary, null);
                imported[importedCount] = tx;
                importedCount++;
            }

            StringBuilder sb = new StringBuilder();
            sb.append("{\"imported\":").append(importedCount);
            sb.append(",\"skipped\":").append(skipped);
            sb.append(",\"transactions\":[");
            for (int i = 0; i < importedCount; i++) {
                if (i > 0) {
                    sb.append(',');
                }
                sb.append(imported[i].toJson());
            }
            sb.append("]}");
            return sb.toString();
        }
    }

    /**
     * Checks whether a transaction passes every non-blank filter.
     *
     * @param tx the transaction to test
     * @param accountId optional account filter
     * @param category optional category filter
     * @param type optional type filter
     * @param q optional substring filter
     * @return true when the transaction matches
     */
    private boolean matches(Transaction tx, String accountId, String category, String type, String q) {
        String acc = BankService.blankToNull(accountId);
        if (acc != null) {
            boolean source = acc.equals(tx.getAccountId());
            boolean target = "TRANSFER".equalsIgnoreCase(tx.getRecordType())
                    && acc.equals(tx.getExtraField());
            if (!source && !target) {
                return false;
            }
        }
        String cat = BankService.blankToNull(category);
        if (cat != null) {
            if (tx.getCategory() == null || !tx.getCategory().equalsIgnoreCase(cat)) {
                return false;
            }
        }
        String typ = BankService.blankToNull(type);
        if (typ != null) {
            if (!tx.getRecordType().equalsIgnoreCase(typ)) {
                return false;
            }
        }
        String needle = BankService.blankToNull(q);
        if (needle != null) {
            String lower = needle.toLowerCase();
            String desc = tx.getDescription() == null ? "" : tx.getDescription().toLowerCase();
            String catl = tx.getCategory() == null ? "" : tx.getCategory().toLowerCase();
            if (desc.indexOf(lower) < 0 && catl.indexOf(lower) < 0) {
                return false;
            }
        }
        return true;
    }

    /**
     * Sorts the array in place with a manual insertion sort.
     *
     * @param items the array to sort
     * @param sortBy "amount" or "date" (default)
     * @param order "asc" or "desc" (default)
     */
    private void insertionSort(Transaction[] items, String sortBy, String order) {
        boolean byAmount = "amount".equalsIgnoreCase(sortBy == null ? "" : sortBy.trim());
        boolean asc = "asc".equalsIgnoreCase(order == null ? "" : order.trim());
        for (int i = 1; i < items.length; i++) {
            Transaction key = items[i];
            int j = i - 1;
            while (j >= 0 && compare(items[j], key, byAmount, asc) > 0) {
                items[j + 1] = items[j];
                j--;
            }
            items[j + 1] = key;
        }
    }

    /**
     * Compares two transactions by the chosen key and direction.
     *
     * @param a first transaction
     * @param b second transaction
     * @param byAmount true to sort by amount, false by date
     * @param asc true for ascending order
     * @return negative, zero or positive comparison result
     */
    private int compare(Transaction a, Transaction b, boolean byAmount, boolean asc) {
        int result;
        if (byAmount) {
            result = a.getAmount().compareTo(b.getAmount());
        } else {
            result = a.getDate().compareTo(b.getDate());
            if (result == 0) {
                result = a.getId().compareTo(b.getId());
            }
        }
        return asc ? result : -result;
    }

    /**
     * Normalises a type string to upper-case, null when blank.
     *
     * @param type raw type string
     * @return upper-case type or null
     */
    private static String normalize(String type) {
        String value = BankService.blankToNull(type);
        return value == null ? null : value.toUpperCase();
    }
}
