package my.um.fop.model;

import my.um.fop.exception.CorruptedDataFileException;
import my.um.fop.exception.InvalidRequestException;
import my.um.fop.util.Json;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;

/**
 * A loan attached to a bank account. Holds the principal, the flat
 * annual rate for its type, the term in months, the outstanding amount,
 * the start date (set when the loan is approved) and the status
 * (PENDING, ACTIVE, REJECTED or PAID). New loans start as PENDING with
 * the outstanding amount equal to the principal plus the total flat
 * interest.
 */
public class Loan {
    /** Unique loan identifier, for example LN-1A2B3C4D. */
    protected final String id;
    /** Id of the account used for disbursement and repayment. */
    protected final String accountId;
    /** Loan type: PERSONAL, STUDY or CAR. */
    protected final String loanType;
    /** Loan principal, always scale 2. */
    protected final BigDecimal principal;
    /** Flat annual interest rate in percent for the loan type. */
    protected final BigDecimal annualRatePct;
    /** Term of the loan in months. */
    protected final int termMonths;
    /** Amount still owed, always scale 2. */
    protected BigDecimal outstanding;
    /** Date the loan became ACTIVE, null while PENDING or REJECTED. */
    protected LocalDate startDate;
    /** Status: PENDING, ACTIVE, REJECTED or PAID. */
    protected String status;

    /**
     * Creates a new PENDING loan with no start date and the outstanding
     * amount set to the principal plus the total flat interest.
     *
     * @param id unique loan id
     * @param accountId disbursement/repayment account id
     * @param loanType PERSONAL, STUDY or CAR
     * @param principal loan principal
     * @param termMonths term in months
     * @throws InvalidRequestException if the loan type is unknown
     */
    public Loan(String id, String accountId, String loanType, BigDecimal principal, int termMonths)
            throws InvalidRequestException {
        this(id, accountId, loanType, principal, termMonths,
                money(principal).add(flatInterest(rateFor(loanType), money(principal), termMonths)),
                null, "PENDING");
    }

    /**
     * Creates a loan with every field supplied, used when rebuilding a
     * loan from the data file or by the bank service.
     *
     * @param id unique loan id
     * @param accountId disbursement/repayment account id
     * @param loanType PERSONAL, STUDY or CAR
     * @param principal loan principal
     * @param termMonths term in months
     * @param outstanding amount still owed
     * @param startDate approval date, may be null while PENDING
     * @param status PENDING, ACTIVE, REJECTED or PAID
     * @throws InvalidRequestException if the loan type is unknown
     */
    public Loan(String id, String accountId, String loanType, BigDecimal principal, int termMonths,
            BigDecimal outstanding, LocalDate startDate, String status)
            throws InvalidRequestException {
        this.id = safe(id);
        this.accountId = safe(accountId);
        this.loanType = normalizeType(loanType);
        this.annualRatePct = rateFor(loanType);
        this.principal = money(principal);
        this.termMonths = termMonths;
        this.outstanding = money(outstanding);
        this.startDate = startDate;
        this.status = safe(status);
    }

    /**
     * Rebuilds a loan from a split line of loans.txt with columns
     * LOAN|ID|ACCOUNT_ID|TYPE|PRINCIPAL|RATE|TERM|OUTSTANDING|START_DATE|STATUS.
     *
     * @param cols the split columns of one line
     * @param fileName name of the file being read
     * @param lineNo 1-based line number of the record
     * @return the rebuilt loan
     * @throws CorruptedDataFileException if the line is malformed
     */
    public static Loan fromFileRecord(String[] cols, String fileName, int lineNo)
            throws CorruptedDataFileException {
        int found = cols == null ? 0 : cols.length;
        if (found != 10) {
            throw new CorruptedDataFileException(
                    fileName + " line " + lineNo + ": expected 10 columns, found " + found);
        }
        if (!"LOAN".equals(safe(cols[0]))) {
            throw new CorruptedDataFileException(
                    fileName + " line " + lineNo + ": expected LOAN record, found '"
                            + safe(cols[0]) + "'");
        }
        String id = safe(cols[1]);
        String accountId = safe(cols[2]);
        String loanType = safe(cols[3]);
        BigDecimal principal;
        BigDecimal rate;
        BigDecimal outstanding;
        int termMonths;
        try {
            principal = new BigDecimal(safe(cols[4])).setScale(2, RoundingMode.HALF_UP);
            rate = new BigDecimal(safe(cols[5]));
            termMonths = Integer.parseInt(safe(cols[6]));
            outstanding = new BigDecimal(safe(cols[7])).setScale(2, RoundingMode.HALF_UP);
        } catch (NumberFormatException ex) {
            throw new CorruptedDataFileException(
                    fileName + " line " + lineNo + ": invalid number in loan record");
        }
        String startRaw = safe(cols[8]);
        LocalDate startDate = null;
        if (!startRaw.isEmpty()) {
            try {
                startDate = LocalDate.parse(startRaw);
            } catch (java.time.format.DateTimeParseException ex) {
                throw new CorruptedDataFileException(
                        fileName + " line " + lineNo + ": invalid start date '" + startRaw + "'");
            }
        }
        String status = safe(cols[9]);
        if (!status.equals("PENDING") && !status.equals("ACTIVE")
                && !status.equals("REJECTED") && !status.equals("PAID")) {
            throw new CorruptedDataFileException(
                    fileName + " line " + lineNo + ": unknown loan status '" + status + "'");
        }
        if (id.isEmpty()) {
            throw new CorruptedDataFileException(
                    fileName + " line " + lineNo + ": missing loan id");
        }
        if (principal.compareTo(BigDecimal.ZERO) <= 0 || termMonths <= 0
                || outstanding.compareTo(BigDecimal.ZERO) < 0) {
            throw new CorruptedDataFileException(
                    fileName + " line " + lineNo + ": loan amounts must be positive");
        }
        if ((status.equals("ACTIVE") || status.equals("PAID")) && startDate == null) {
            throw new CorruptedDataFileException(
                    fileName + " line " + lineNo + ": " + status + " loan has no start date");
        }
        try {
            if (rate.compareTo(rateFor(loanType)) != 0) {
                throw new CorruptedDataFileException(
                        fileName + " line " + lineNo + ": rate " + rate.toPlainString()
                                + " does not match loan type '" + loanType + "'");
            }
            return new Loan(id, accountId, loanType, principal, termMonths, outstanding,
                    startDate, status);
        } catch (InvalidRequestException ex) {
            throw new CorruptedDataFileException(
                    fileName + " line " + lineNo + ": " + ex.getMessage());
        }
    }

    /**
     * Returns the flat annual interest rate in percent for a loan type.
     *
     * @param loanType PERSONAL, STUDY or CAR
     * @return the rate, scale 2
     * @throws InvalidRequestException if the loan type is unknown
     */
    public static BigDecimal rateFor(String loanType) throws InvalidRequestException {
        String type = normalizeType(loanType);
        switch (type) {
            case "PERSONAL":
                return new BigDecimal("6.50");
            case "STUDY":
                return new BigDecimal("1.00");
            case "CAR":
                return new BigDecimal("3.20");
            default:
                throw new InvalidRequestException(
                        "Unknown loan type '" + safe(loanType) + "', expected PERSONAL, STUDY or CAR");
        }
    }

    /**
     * Checks the loan limits: a known loan type, principal between
     * 500.00 and 100000.00, and a term between 6 and 120 months.
     *
     * @param loanType PERSONAL, STUDY or CAR
     * @param principal loan principal
     * @param termMonths term in months
     * @throws InvalidRequestException if any limit is violated
     */
    public static void validate(String loanType, BigDecimal principal, int termMonths)
            throws InvalidRequestException {
        rateFor(loanType);
        if (principal == null) {
            throw new InvalidRequestException("Loan principal is required");
        }
        BigDecimal amount = principal.setScale(2, RoundingMode.HALF_UP);
        if (amount.compareTo(new BigDecimal("500.00")) < 0
                || amount.compareTo(new BigDecimal("100000.00")) > 0) {
            throw new InvalidRequestException(
                    "Loan principal must be between 500.00 and 100000.00");
        }
        if (termMonths < 6 || termMonths > 120) {
            throw new InvalidRequestException("Loan term must be between 6 and 120 months");
        }
    }

    /**
     * Returns the loan id.
     *
     * @return the id
     */
    public String getId() {
        return id;
    }

    /**
     * Returns the account id used for disbursement and repayment.
     *
     * @return the account id
     */
    public String getAccountId() {
        return accountId;
    }

    /**
     * Returns the loan type.
     *
     * @return PERSONAL, STUDY or CAR
     */
    public String getLoanType() {
        return loanType;
    }

    /**
     * Returns the principal.
     *
     * @return the principal, scale 2
     */
    public BigDecimal getPrincipal() {
        return principal;
    }

    /**
     * Returns the flat annual rate in percent.
     *
     * @return the rate, scale 2
     */
    public BigDecimal getAnnualRatePct() {
        return annualRatePct;
    }

    /**
     * Returns the term in months.
     *
     * @return the term
     */
    public int getTermMonths() {
        return termMonths;
    }

    /**
     * Returns the amount still owed.
     *
     * @return the outstanding amount, scale 2
     */
    public BigDecimal getOutstanding() {
        return outstanding;
    }

    /**
     * Returns the start date.
     *
     * @return the start date, null while PENDING or REJECTED
     */
    public LocalDate getStartDate() {
        return startDate;
    }

    /**
     * Returns the loan status.
     *
     * @return PENDING, ACTIVE, REJECTED or PAID
     */
    public String getStatus() {
        return status;
    }

    /**
     * Sets the loan status.
     *
     * @param status PENDING, ACTIVE, REJECTED or PAID
     */
    public void setStatus(String status) {
        this.status = safe(status);
    }

    /**
     * Sets the outstanding amount, normalized to scale 2.
     *
     * @param outstanding the new outstanding amount
     */
    public void setOutstanding(BigDecimal outstanding) {
        this.outstanding = money(outstanding);
    }

    /**
     * Sets the start date.
     *
     * @param startDate the new start date, may be null
     */
    public void setStartDate(LocalDate startDate) {
        this.startDate = startDate;
    }

    /**
     * Returns the total flat interest for the whole term:
     * principal * rate/100 * termMonths/12, scale 2, HALF_UP.
     *
     * @return the total interest, scale 2
     */
    public BigDecimal getTotalInterest() {
        return flatInterest(annualRatePct, principal, termMonths);
    }

    /**
     * Returns the flat-rate monthly instalment:
     * (principal + total interest) / termMonths, scale 2, HALF_UP.
     *
     * @return the monthly instalment, scale 2
     */
    public BigDecimal getMonthlyInstalment() {
        BigDecimal total = principal.add(getTotalInterest());
        return total.divide(new BigDecimal(String.valueOf(termMonths)), 2, RoundingMode.HALF_UP);
    }

    /**
     * Builds the pipe-separated file record
     * LOAN|ID|ACCOUNT_ID|TYPE|PRINCIPAL|RATE|TERM|OUTSTANDING|START_DATE|STATUS,
     * with an empty start-date column while the loan is not approved.
     *
     * @return the file record line
     */
    public String toFileRecord() {
        String start = startDate == null ? "" : startDate.toString();
        return "LOAN|" + id + "|" + accountId + "|" + loanType + "|"
                + moneyString(principal) + "|" + moneyString(annualRatePct) + "|"
                + termMonths + "|" + moneyString(outstanding) + "|" + start + "|" + status;
    }

    /**
     * Builds the JSON representation of the loan, with money values as
     * 2-decimal strings, monthlyInstalment and totalInterest included,
     * and startDate null while the loan is not approved.
     *
     * @return the JSON object as a string
     */
    public String toJson() {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"id\":").append(Json.quote(id));
        sb.append(",\"accountId\":").append(Json.quote(accountId));
        sb.append(",\"loanType\":").append(Json.quote(loanType));
        sb.append(",\"principal\":\"").append(moneyString(principal)).append("\"");
        sb.append(",\"annualRatePct\":\"").append(moneyString(annualRatePct)).append("\"");
        sb.append(",\"termMonths\":").append(termMonths);
        sb.append(",\"outstanding\":\"").append(moneyString(outstanding)).append("\"");
        if (startDate == null) {
            sb.append(",\"startDate\":null");
        } else {
            sb.append(",\"startDate\":").append(Json.quote(startDate.toString()));
        }
        sb.append(",\"status\":").append(Json.quote(status));
        sb.append(",\"monthlyInstalment\":\"").append(moneyString(getMonthlyInstalment())).append("\"");
        sb.append(",\"totalInterest\":\"").append(moneyString(getTotalInterest())).append("\"");
        sb.append("}");
        return sb.toString();
    }

    /**
     * Builds a short human-readable line for the text menu.
     *
     * @return the display line
     */
    public String toDisplayString() {
        String start = startDate == null ? "not started" : startDate.toString();
        return "Loan " + id + " (" + loanType + ") account " + accountId
                + " principal " + moneyString(principal)
                + " outstanding " + moneyString(outstanding)
                + " status " + status + " start " + start;
    }

    /**
     * Computes the flat interest: principal * rate/100 * termMonths/12,
     * scale 2, HALF_UP.
     *
     * @param rate annual rate in percent
     * @param principal loan principal
     * @param termMonths term in months
     * @return the flat interest, scale 2
     */
    private static BigDecimal flatInterest(BigDecimal rate, BigDecimal principal, int termMonths) {
        return principal.multiply(rate)
                .multiply(new BigDecimal(String.valueOf(termMonths)))
                .divide(new BigDecimal("1200"), 2, RoundingMode.HALF_UP);
    }

    /**
     * Normalizes a loan type string to trimmed upper case.
     *
     * @param loanType the raw loan type
     * @return the normalized loan type, "" when null
     */
    private static String normalizeType(String loanType) {
        return loanType == null ? "" : loanType.trim().toUpperCase();
    }

    /**
     * Normalizes a BigDecimal to scale 2 HALF_UP, treating null as zero.
     *
     * @param value the value to normalize
     * @return the normalized value
     */
    private static BigDecimal money(BigDecimal value) {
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
    private static String moneyString(BigDecimal value) {
        return money(value).toPlainString();
    }

    /**
     * Trims a nullable string to a non-null empty-safe value.
     *
     * @param value the raw string
     * @return the trimmed string, "" when null
     */
    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }
}
