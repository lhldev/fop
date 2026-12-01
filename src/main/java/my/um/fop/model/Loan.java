package my.um.fop.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Locale;
import static my.um.fop.util.Json.quote;

/** Flat-interest loan on an account. Applications start PENDING; approval credits the principal as income. */
public final class Loan implements FinanceRecord {
    public final String id, accountId, loanType;
    public final BigDecimal principal, annualRatePct;
    public final int termMonths;
    public BigDecimal outstanding;
    public LocalDate startDate;
    public String status;

    /** API path: validates the application and starts it PENDING with the total interest already owed. */
    public Loan(String id, String accountId, String loanType, String principal, String termMonths) {
        this.id = FinanceFields.id(id);
        this.accountId = FinanceFields.required(accountId, "accountId");
        this.loanType = type(loanType);
        this.annualRatePct = rateFor(loanType);
        this.principal = FinanceFields.money(principal);
        this.termMonths = parseTerm(termMonths);
        if (this.principal.compareTo(new BigDecimal("500.00")) < 0 || this.principal.compareTo(new BigDecimal("100000.00")) > 0) {
            throw new IllegalArgumentException("Loan principal must be between 500.00 and 100000.00.");
        }
        if (this.termMonths < 6 || this.termMonths > 120) {
            throw new IllegalArgumentException("Loan term must be between 6 and 120 months.");
        }
        this.outstanding = this.principal.add(totalInterest());
        this.startDate = null;
        this.status = "PENDING";
    }

    /** File path: every stored column supplied; the stored rate column is checked by the caller. */
    public Loan(String id, String accountId, String loanType, String principal, String termMonths,
                String outstanding, String startDate, String status) {
        this.id = FinanceFields.id(id);
        this.accountId = FinanceFields.required(accountId, "accountId");
        this.loanType = type(loanType);
        this.annualRatePct = rateFor(loanType);
        this.principal = FinanceFields.money(principal);
        this.termMonths = parseTerm(termMonths);
        if (this.principal.signum() <= 0 || this.termMonths <= 0) {
            throw new IllegalArgumentException("Loan principal and term must be positive.");
        }
        this.outstanding = FinanceFields.money(outstanding).setScale(2, RoundingMode.HALF_UP);
        if (this.outstanding.signum() < 0) throw new IllegalArgumentException("Loan outstanding cannot be negative.");
        this.startDate = startDate == null || startDate.trim().isEmpty() ? null : LocalDate.parse(startDate.trim());
        this.status = status == null ? "" : status.trim();
        if (!"PENDING".equals(this.status) && !"ACTIVE".equals(this.status)
                && !"REJECTED".equals(this.status) && !"PAID".equals(this.status)) {
            throw new IllegalArgumentException("Unknown loan status: " + this.status);
        }
        if (("ACTIVE".equals(this.status) || "PAID".equals(this.status)) && this.startDate == null) {
            throw new IllegalArgumentException(this.status + " loan is missing its start date.");
        }
    }

    public String id() { return id; }
    public boolean isPending() { return "PENDING".equals(status); }
    public boolean isActive() { return "ACTIVE".equals(status); }

    /** Independent copy for the draft ledger, so a failed edit never leaks loan state. */
    public Loan snapshot() {
        return new Loan(id, accountId, loanType, principal.toPlainString(), Integer.toString(termMonths),
            outstanding.toPlainString(), startDate == null ? "" : startDate.toString(), status);
    }

    public void approve(LocalDate day) {
        if (!isPending()) throw new IllegalArgumentException("Loan is not PENDING: " + id);
        status = "ACTIVE";
        startDate = day;
    }

    public void reject() {
        if (!isPending()) throw new IllegalArgumentException("Loan is not PENDING: " + id);
        status = "REJECTED";
    }

    /** Reduces the outstanding balance, marking the loan PAID at zero. The caller records the repayment expense. */
    public void pay(BigDecimal amount) {
        if (!isActive()) throw new IllegalArgumentException("Loan is not ACTIVE: " + id);
        outstanding = outstanding.subtract(amount.setScale(2, RoundingMode.HALF_UP));
        if (outstanding.signum() <= 0) {
            outstanding = BigDecimal.ZERO.setScale(2);
            status = "PAID";
        }
    }

    public BigDecimal totalInterest() {
        return principal.multiply(annualRatePct).multiply(new BigDecimal(termMonths))
            .divide(new BigDecimal("1200"), 2, RoundingMode.HALF_UP);
    }

    public BigDecimal monthlyInstalment() {
        return principal.add(totalInterest()).divide(new BigDecimal(termMonths), 2, RoundingMode.HALF_UP);
    }

    /** Flat annual rate in percent for a loan type; also the authority for the stored RATE column. */
    public static BigDecimal rateFor(String loanType) {
        return switch (type(loanType)) {
            case "PERSONAL" -> new BigDecimal("6.50");
            case "STUDY" -> new BigDecimal("1.00");
            case "CAR" -> new BigDecimal("3.20");
            default -> throw new IllegalArgumentException("Unknown loan type: " + loanType);
        };
    }

    private static String type(String loanType) {
        String t = loanType == null ? "" : loanType.trim().toUpperCase(Locale.ROOT);
        if (!"PERSONAL".equals(t) && !"STUDY".equals(t) && !"CAR".equals(t)) {
            throw new IllegalArgumentException("Unknown loan type: " + loanType);
        }
        return t;
    }

    private static int parseTerm(String termMonths) {
        try {
            return Integer.parseInt(termMonths == null ? "" : termMonths.trim());
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Loan term must be a whole number of months.");
        }
    }

    public String toFileRecord() {
        return String.join("|", "LOAN", id, accountId, loanType, principal.toPlainString(),
            annualRatePct.toPlainString(), Integer.toString(termMonths), outstanding.toPlainString(),
            startDate == null ? "" : startDate.toString(), status);
    }

    public String toJson() {
        return "{\"id\":" + quote(id) + ",\"accountId\":" + quote(accountId) + ",\"loanType\":" + quote(loanType)
            + ",\"principal\":" + quote(principal.toPlainString()) + ",\"annualRatePct\":" + quote(annualRatePct.toPlainString())
            + ",\"termMonths\":" + termMonths + ",\"outstanding\":" + quote(outstanding.toPlainString())
            + ",\"startDate\":" + (startDate == null ? "null" : quote(startDate.toString()))
            + ",\"status\":" + quote(status)
            + ",\"monthlyInstalment\":" + quote(monthlyInstalment().toPlainString())
            + ",\"totalInterest\":" + quote(totalInterest().toPlainString()) + "}";
    }
}
