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
import my.um.fop.model.Loan;
import my.um.fop.util.Json;

/**
 * Loan operations: applying, approving, rejecting, repaying and monthly
 * savings interest, layered on top of the shared {@link BankService}.
 */
public class LoanService {

    /** Shared core service with repositories and helpers. */
    private final BankService core;

    /**
     * Creates the loan service.
     *
     * @param core the shared bank service
     */
    public LoanService(BankService core) {
        this.core = core;
    }

    /**
     * Returns all loans.
     *
     * @return every loan in the repository
     */
    public Loan[] getLoans() {
        return core.getLoanRepository().getAll();
    }

    /**
     * Returns loans filtered by status.
     *
     * @param status the status to match, e.g. PENDING
     * @return loans with that status
     */
    public Loan[] getLoansByStatus(String status) {
        Loan[] all = core.getLoanRepository().getAll();
        int matches = 0;
        for (int i = 0; i < all.length; i++) {
            if (status == null || status.equals(all[i].getStatus())) {
                matches++;
            }
        }
        Loan[] result = new Loan[matches];
        int index = 0;
        for (int i = 0; i < all.length; i++) {
            if (status == null || status.equals(all[i].getStatus())) {
                result[index] = all[i];
                index++;
            }
        }
        return result;
    }

    /**
     * Lists all loans as JSON.
     *
     * @return {"loans":[...],"count":n}
     */
    public String listLoans() {
        Loan[] loans = core.getLoanRepository().getAll();
        StringBuilder sb = new StringBuilder();
        sb.append("{\"loans\":[");
        for (int i = 0; i < loans.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(loans[i].toJson());
        }
        sb.append("],\"count\":").append(loans.length).append('}');
        return sb.toString();
    }

    /**
     * Finds a loan by id.
     *
     * @param id the loan id
     * @return the loan JSON
     * @throws EntityNotFoundException if no such loan exists
     */
    public String getLoan(String id) throws EntityNotFoundException {
        Loan loan = core.getLoanRepository().findById(id);
        if (loan == null) {
            throw new EntityNotFoundException("Loan not found: " + id);
        }
        return loan.toJson();
    }

    /**
     * Applies for a new PENDING loan. No money moves yet.
     *
     * @param accountId the disbursement account id
     * @param loanType PERSONAL, STUDY or CAR
     * @param principal the principal as a string
     * @param termMonths the term in months as a string
     * @return the created loan JSON
     * @throws InvalidRequestException if the account is missing, the principal or term is blank, or values are invalid
     * @throws IOException if persistence fails
     */
    public String applyLoan(String accountId, String loanType, String principal, String termMonths)
            throws InvalidRequestException, EntityNotFoundException, IOException {
        synchronized (core) {
            if (BankService.blankToNull(principal) == null) {
                throw new InvalidRequestException("Principal is required");
            }
            if (BankService.blankToNull(termMonths) == null) {
                throw new InvalidRequestException("Term in months is required");
            }
            core.requireAccount(accountId);

            String type = loanType == null ? "" : loanType.trim().toUpperCase();
            BigDecimal principalValue;
            try {
                principalValue = new BigDecimal(principal.trim());
            } catch (NumberFormatException e) {
                throw new InvalidRequestException("Principal is not numeric: " + principal);
            }
            int term;
            try {
                term = Integer.parseInt(termMonths.trim());
            } catch (NumberFormatException e) {
                throw new InvalidRequestException("Term is not numeric: " + termMonths);
            }
            Loan.validate(type, principalValue, term);

            Loan loan = new Loan(BankService.newId("LN"), accountId, type, principalValue, term);
            core.getLoanRepository().add(loan);
            core.getLoanRepository().save();
            return loan.toJson();
        }
    }

    /**
     * Approves a PENDING loan and credits the principal to the account.
     * If recording the disbursement or saving the loan fails, the loan is
     * restored to PENDING and any credited money is rolled back.
     *
     * @param id the loan id
     * @return the updated loan JSON
     * @throws EntityNotFoundException if no such loan exists
     * @throws InvalidRequestException if the loan is not PENDING
     * @throws DuplicateAccountException if the transaction id already exists
     * @throws InsufficientBalanceException never expected for a credit
     * @throws InvalidTransactionAmountException if the credit would exceed a cap
     * @throws IOException if persistence fails
     */
    public String approveLoan(String id) throws EntityNotFoundException,
            InvalidRequestException, DuplicateAccountException, InsufficientBalanceException,
            InvalidTransactionAmountException, IOException {
        synchronized (core) {
            Loan loan = core.getLoanRepository().findById(id);
            if (loan == null) {
                throw new EntityNotFoundException("Loan not found: " + id);
            }
            if (!"PENDING".equals(loan.getStatus())) {
                throw new InvalidRequestException("Loan is not PENDING: " + id);
            }
            Account account = core.requireAccount(loan.getAccountId());

            loan.setStatus("ACTIVE");
            loan.setStartDate(LocalDate.now());
            BigDecimal balanceBefore = account.getBalance();
            IncomeTransaction tx;
            try {
                tx = new IncomeTransaction(
                        BankService.newId("TX"), loan.getAccountId(), "Loan Disbursement",
                        loan.getPrincipal(), LocalDate.now(), "Loan disbursement", loan.getId());
                core.record(tx, account, null);
            } catch (Exception e) {
                loan.setStatus("PENDING");
                loan.setStartDate(null);
                if (e instanceof EntityNotFoundException) {
                    throw (EntityNotFoundException) e;
                }
                if (e instanceof InvalidRequestException) {
                    throw (InvalidRequestException) e;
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
                throw new IOException("Failed to approve loan: " + e.getMessage(), e);
            }
            try {
                core.getLoanRepository().save();
            } catch (IOException e) {
                loan.setStatus("PENDING");
                loan.setStartDate(null);
                core.undoRecord(tx, account, balanceBefore, null, null, e);
                throw e;
            }
            return loan.toJson();
        }
    }

    /**
     * Rejects a PENDING loan.
     *
     * @param id the loan id
     * @return the updated loan JSON
     * @throws EntityNotFoundException if no such loan exists
     * @throws InvalidRequestException if the loan is not PENDING
     * @throws IOException if persistence fails
     */
    public String rejectLoan(String id) throws EntityNotFoundException,
            InvalidRequestException, IOException {
        synchronized (core) {
            Loan loan = core.getLoanRepository().findById(id);
            if (loan == null) {
                throw new EntityNotFoundException("Loan not found: " + id);
            }
            if (!"PENDING".equals(loan.getStatus())) {
                throw new InvalidRequestException("Loan is not PENDING: " + id);
            }
            loan.setStatus("REJECTED");
            core.getLoanRepository().save();
            return loan.toJson();
        }
    }

    /**
     * Repays part or all of an ACTIVE loan. The amount actually paid is
     * capped to the outstanding balance. If saving the loan fails, the
     * repayment is rolled back and the money is returned to the payer.
     *
     * @param loanId the loan id
     * @param accountId the paying account, blank for the loan account
     * @param amount the requested amount as a string
     * @param date optional date, blank for today
     * @return {"loan":...,"transaction":...,"paid":"x.xx"}
     * @throws EntityNotFoundException if the loan or account is missing
     * @throws InvalidRequestException if the loan is not ACTIVE
     * @throws InvalidTransactionAmountException if the amount is invalid
     * @throws InsufficientBalanceException if the account balance is insufficient
     * @throws DuplicateAccountException if the transaction id already exists
     * @throws IOException if persistence fails
     */
    public String payLoan(String loanId, String accountId, String amount, String date)
            throws EntityNotFoundException, InvalidRequestException, InvalidTransactionAmountException,
            InsufficientBalanceException, DuplicateAccountException, IOException {
        synchronized (core) {
            Loan loan = core.getLoanRepository().findById(loanId);
            if (loan == null) {
                throw new EntityNotFoundException("Loan not found: " + loanId);
            }
            if (!"ACTIVE".equals(loan.getStatus())) {
                throw new InvalidRequestException("Loan is not ACTIVE: " + loanId);
            }
            String payerId = BankService.blankToNull(accountId);
            if (payerId == null) {
                payerId = loan.getAccountId();
            }
            Account account = core.requireAccount(payerId);

            BigDecimal requested = BankService.parseAmount(amount);
            BigDecimal outstanding = loan.getOutstanding();
            BigDecimal pay = requested.compareTo(outstanding) <= 0 ? requested : outstanding;

            ExpenseTransaction tx = new ExpenseTransaction(
                    BankService.newId("TX"), payerId, "Loan Repayment", pay,
                    BankService.parseDate(date), "Loan repayment", loan.getId());
            BigDecimal balanceBefore = account.getBalance();
            core.record(tx, account, null);

            BigDecimal outstandingBefore = loan.getOutstanding();
            String statusBefore = loan.getStatus();
            loan.setOutstanding(outstandingBefore.subtract(pay));
            if (loan.getOutstanding().compareTo(BigDecimal.ZERO) <= 0) {
                loan.setStatus("PAID");
                loan.setOutstanding(BigDecimal.ZERO);
            }
            try {
                core.getLoanRepository().save();
            } catch (IOException e) {
                loan.setOutstanding(outstandingBefore);
                loan.setStatus(statusBefore);
                core.undoRecord(tx, account, balanceBefore, null, null, e);
                throw e;
            }

            StringBuilder sb = new StringBuilder();
            sb.append("{\"loan\":").append(loan.toJson());
            sb.append(",\"transaction\":").append(tx.toJson());
            sb.append(",\"paid\":").append(Json.quote(pay.setScale(2, RoundingMode.HALF_UP).toPlainString()));
            sb.append('}');
            return sb.toString();
        }
    }

    /**
     * Credits monthly interest to every savings account with a positive
     * balance, skipping accounts already credited for the month.
     *
     * @param month the month as YYYY-MM
     * @return the number of accounts credited
     * @throws InvalidRequestException if the month format is wrong
     * @throws DuplicateAccountException if a transaction id already exists
     * @throws InsufficientBalanceException never expected for a credit
     * @throws InvalidTransactionAmountException if an interest credit is rejected
     * @throws IOException if persistence fails
     */
    public int applyMonthlyInterest(String month) throws InvalidRequestException,
            DuplicateAccountException, InsufficientBalanceException,
            InvalidTransactionAmountException, IOException {
        synchronized (core) {
            if (month == null || !month.trim().matches("[0-9]{4}-[0-9]{2}")) {
                throw new InvalidRequestException("Month must be YYYY-MM: " + month);
            }
            String normalized = month.trim();

            Account[] accounts = core.getAccountRepository().getAll();
            BigDecimal rate = new BigDecimal("2.50");
            int credited = 0;
            for (int i = 0; i < accounts.length; i++) {
                Account account = accounts[i];
                if (!"SAVINGS".equals(account.getRecordType())) {
                    continue;
                }
                if (account.getBalance().compareTo(BigDecimal.ZERO) <= 0) {
                    continue;
                }
                BigDecimal interest = account.getBalance().multiply(rate)
                        .divide(new BigDecimal("100"), 12, RoundingMode.HALF_UP)
                        .divide(new BigDecimal("12"), 2, RoundingMode.HALF_UP);
                if (interest.compareTo(BigDecimal.ZERO) <= 0) {
                    continue;
                }
                String txId = "INT-" + account.getId() + "-" + normalized;
                if (core.getTransactionRepository().findById(txId) != null) {
                    continue;
                }
                IncomeTransaction tx = new IncomeTransaction(
                        txId, account.getId(), "Interest", interest, LocalDate.now(),
                        "Monthly savings interest", null);
                core.record(tx, account, null);
                credited++;
            }
            return credited;
        }
    }
}
