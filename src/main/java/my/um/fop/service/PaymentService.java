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
import my.um.fop.model.Payee;
import my.um.fop.util.Json;

/**
 * Handles payee management and outgoing payments (bills, DuitNow).
 */
public class PaymentService {

    /** Supported billers for the payBill operation. */
    private static final String[] BILLERS = {
        "TNB", "AIR_SELANGOR", "UNIFI", "MAXIS", "CELCOM", "DIGI", "ASTRO"
    };

    /** Shared core service holding the repositories. */
    private final BankService core;

    /**
     * Creates the payment service on top of the shared core.
     *
     * @param core the shared bank service
     */
    public PaymentService(BankService core) {
        this.core = core;
    }

    /**
     * Returns all payees as an exact-sized array.
     *
     * @return all payees, never null
     */
    public Payee[] getPayees() {
        return core.getPayeeRepository().getAll();
    }

    /**
     * Lists all payees as JSON.
     *
     * @return JSON with a "payees" array and "count"
     */
    public String listPayees() {
        Payee[] payees = getPayees();
        StringBuilder sb = new StringBuilder();
        sb.append("{\"payees\":[");
        for (int i = 0; i < payees.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(payees[i].toJson());
        }
        sb.append("],\"count\":").append(payees.length).append('}');
        return sb.toString();
    }

    /**
     * Adds a payee after validating name, proxy and uniqueness.
     *
     * @param id requested id, blank to auto-generate
     * @param name payee display name
     * @param proxyType MOBILE, NRIC or ACCOUNT
     * @param proxyValue the proxy value
     * @param bankName destination bank, blank becomes "DuitNow"
     * @return the new payee as JSON
     * @throws InvalidRequestException if name is blank, the proxy is invalid or the id is unsafe
     * @throws DuplicateAccountException if the id or proxy already exists
     * @throws IOException if persistence fails
     */
    public String addPayee(String id, String name, String proxyType, String proxyValue,
            String bankName) throws InvalidRequestException, DuplicateAccountException, IOException {
        synchronized (core) {
            String trimmedName = BankService.blankToNull(name);
            if (trimmedName == null) {
                throw new InvalidRequestException("Payee name is required");
            }
            String type = proxyType == null ? "" : proxyType.trim().toUpperCase();
            Payee.validate(type, proxyValue);

            BankService.requireSafeText(id, "Payee id");
            String finalId = BankService.blankToNull(id);
            if (finalId == null) {
                finalId = BankService.newId("PY");
            }
            String trimmedValue = proxyValue == null ? "" : proxyValue.trim();
            String trimmedBank = BankService.blankToNull(bankName);
            if (trimmedBank == null) {
                trimmedBank = "DuitNow";
            }

            if (core.getPayeeRepository().findById(finalId) != null) {
                throw new DuplicateAccountException("Duplicate payee id: " + finalId);
            }
            Payee[] payees = getPayees();
            for (int i = 0; i < payees.length; i++) {
                if (payees[i].getProxyType().equals(type)
                        && payees[i].getProxyValue().equals(trimmedValue)) {
                    throw new DuplicateAccountException(
                            "Payee with proxy " + type + ":" + trimmedValue + " already exists");
                }
            }

            Payee payee = new Payee(finalId, trimmedName, type, trimmedValue, trimmedBank);
            core.getPayeeRepository().add(payee);
            core.getPayeeRepository().save();
            return payee.toJson();
        }
    }

    /**
     * Deletes a payee by id.
     *
     * @param id the payee id
     * @return JSON confirmation with the deleted id
     * @throws EntityNotFoundException if no such payee exists
     * @throws IOException if persistence fails
     */
    public String deletePayee(String id) throws EntityNotFoundException, IOException {
        synchronized (core) {
            String trimmedId = BankService.blankToNull(id);
            Payee payee = trimmedId == null ? null : core.getPayeeRepository().findById(trimmedId);
            if (payee == null) {
                throw new EntityNotFoundException("Payee not found: " + id);
            }
            core.getPayeeRepository().removeById(trimmedId);
            core.getPayeeRepository().save();
            return "{\"deleted\":" + Json.quote(trimmedId) + "}";
        }
    }

    /**
     * Pays a utility bill from an account.
     *
     * @param accountId paying account id
     * @param biller biller code, case-insensitive
     * @param billAccountNo bill account number, 6-20 digits
     * @param amount payment amount
     * @param date payment date, blank for today
     * @return JSON with the transaction and updated account
     * @throws InvalidRequestException if the biller or account number is invalid
     * @throws EntityNotFoundException if the account does not exist
     * @throws InvalidTransactionAmountException if the amount is invalid
     * @throws InsufficientBalanceException if the account cannot cover the payment
     * @throws DuplicateAccountException if the transaction id collides
     * @throws IOException if persistence fails
     */
    public String payBill(String accountId, String biller, String billAccountNo,
            String amount, String date) throws InvalidRequestException, EntityNotFoundException,
            InvalidTransactionAmountException, InsufficientBalanceException,
            DuplicateAccountException, IOException {
        synchronized (core) {
            String billerCode = biller == null ? "" : biller.trim().toUpperCase();
            boolean known = false;
            for (int i = 0; i < BILLERS.length; i++) {
                if (BILLERS[i].equals(billerCode)) {
                    known = true;
                    break;
                }
            }
            if (!known) {
                throw new InvalidRequestException("Unknown biller: " + biller);
            }

            String accountNo = billAccountNo == null ? "" : billAccountNo.trim();
            if (!isValidBillAccountNo(accountNo)) {
                throw new InvalidRequestException("Bill account number must be 6-20 digits");
            }

            Account account = core.requireAccount(accountId);
            BigDecimal value = BankService.parseAmount(amount);
            LocalDate when = BankService.parseDate(date);
            ExpenseTransaction tx = new ExpenseTransaction(BankService.newId("TX"), account.getId(),
                    "Bills", value, when, billerCode + " bill", accountNo);
            core.record(tx, account, null);
            return "{\"transaction\":" + tx.toJson() + ",\"account\":" + account.toJson() + "}";
        }
    }

    /**
     * Sends a DuitNow transfer from an account to a saved payee.
     *
     * @param accountId paying account id
     * @param payeeId target payee id
     * @param amount transfer amount
     * @param description optional description, defaults to the payee name
     * @param date transfer date, blank for today
     * @return JSON with the transaction, updated account and payee
     * @throws EntityNotFoundException if the account or payee does not exist
     * @throws InvalidTransactionAmountException if the amount is invalid
     * @throws InsufficientBalanceException if the account cannot cover the payment
     * @throws DuplicateAccountException if the transaction id collides
     * @throws InvalidRequestException if the date is unparseable
     * @throws IOException if persistence fails
     */
    public String duitNowTransfer(String accountId, String payeeId, String amount,
            String description, String date) throws EntityNotFoundException,
            InvalidTransactionAmountException, InsufficientBalanceException,
            DuplicateAccountException, InvalidRequestException, IOException {
        synchronized (core) {
            String trimmedPayeeId = BankService.blankToNull(payeeId);
            Payee payee = trimmedPayeeId == null ? null
                    : core.getPayeeRepository().findById(trimmedPayeeId);
            if (payee == null) {
                throw new EntityNotFoundException("Payee not found: " + payeeId);
            }

            Account account = core.requireAccount(accountId);
            BigDecimal value = BankService.parseAmount(amount);
            LocalDate when = BankService.parseDate(date);

            String desc = BankService.blankToNull(description);
            if (desc == null) {
                desc = "DuitNow to " + payee.getName();
            }
            String extra = payee.getProxyType() + ":" + payee.getProxyValue();
            ExpenseTransaction tx = new ExpenseTransaction(BankService.newId("TX"), account.getId(),
                    "DuitNow Transfer", value, when, desc, extra);
            core.record(tx, account, null);
            return "{\"transaction\":" + tx.toJson() + ",\"account\":" + account.toJson()
                    + ",\"payee\":" + payee.toJson() + "}";
        }
    }

    /**
     * Checks that a bill account number is 6-20 digits.
     *
     * @param value the raw account number
     * @return true when valid
     */
    private static boolean isValidBillAccountNo(String value) {
        int length = value.length();
        if (length < 6 || length > 20) {
            return false;
        }
        for (int i = 0; i < length; i++) {
            char c = value.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }
}
