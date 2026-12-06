package my.um.fop.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Locale;
import my.um.fop.model.FinanceFields;
import my.um.fop.model.Loan;
import my.um.fop.model.Transaction;
import my.um.fop.repository.LedgerState;
import static my.um.fop.util.Json.quote;

/** Read-only student budgeting, relief tracking and loan projections. */
public final class StudentFinance {
    private static final BigDecimal ZERO = new BigDecimal("0.00");
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final BigDecimal LIFESTYLE_CAP = new BigDecimal("2500.00");
    private static final BigDecimal SPORTS_CAP = new BigDecimal("1000.00");

    private StudentFinance() {}

    static String activeStudyLoan(LedgerState state) {
        for (int i = 0; i < state.loans.size(); i++) {
            Loan loan = state.loans.at(i);
            if (loan.isActive() && "STUDY".equals(loan.loanType)) return loan.toJson();
        }
        return "null";
    }

    static String benchmark(LedgerState state, YearMonth month) {
        BigDecimal income = ZERO, needs = ZERO, wants = ZERO, savingsTransfers = ZERO, loanPrincipal = ZERO;
        for (int i = 0; i < state.transactions.size(); i++) {
            Transaction tx = state.transactions.at(i);
            if (!month.equals(YearMonth.from(tx.date))) continue;
            if (tx.isIncome()) {
                if (!"Loan Disbursement".equalsIgnoreCase(tx.category)) income = income.add(tx.amount);
            } else if (tx.isExpense()) {
                int loanIndex = "Loan Repayment".equalsIgnoreCase(tx.category) ? state.loans.indexOf(tx.extraField) : -1;
                if (loanIndex >= 0) {
                    Loan loan = state.loans.at(loanIndex);
                    BigDecimal principal = tx.amount.multiply(loan.principal)
                        .divide(loan.principal.add(loan.totalInterest()), 2, RoundingMode.HALF_UP);
                    loanPrincipal = loanPrincipal.add(principal);
                    needs = needs.add(tx.amount.subtract(principal)).add(tx.calculateFee());
                } else if (isNeed(tx.category)) {
                    needs = needs.add(tx.amount).add(tx.calculateFee());
                } else {
                    wants = wants.add(tx.amount).add(tx.calculateFee());
                }
            } else if (tx.targetAccountId() != null) {
                if (isSavings(state, tx.targetAccountId())) savingsTransfers = savingsTransfers.add(tx.amount);
                if (isSavings(state, tx.accountId)) savingsTransfers = savingsTransfers.subtract(tx.amount.add(tx.calculateFee()));
            }
        }
        BigDecimal savings = savingsTransfers.max(ZERO).add(loanPrincipal);
        boolean hasIncome = income.signum() > 0;
        boolean onTrack = hasIncome && needs.compareTo(income.multiply(new BigDecimal("0.50"))) <= 0
            && wants.compareTo(income.multiply(new BigDecimal("0.30"))) <= 0
            && savings.compareTo(income.multiply(new BigDecimal("0.20"))) >= 0;
        return "{\"month\":" + quote(month.toString()) + ",\"income\":" + money(income)
            + ",\"needs\":" + split(needs, income, 50) + ",\"wants\":" + split(wants, income, 30)
            + ",\"savings\":" + split(savings, income, 20) + ",\"hasIncome\":" + hasIncome
            + ",\"onTrack\":" + onTrack + "}";
    }

    private static boolean isNeed(String category) {
        return switch (category.toLowerCase(Locale.ROOT)) {
            case "food", "transport", "bills", "study", "groceries", "rent", "loan repayment" -> true;
            default -> false;
        };
    }

    private static boolean isSavings(LedgerState state, String id) {
        return "SAVINGS".equals(state.accounts.require(id).getRecordType());
    }

    private static String split(BigDecimal actual, BigDecimal income, int target) {
        BigDecimal pct = income.signum() == 0 ? ZERO : actual.multiply(HUNDRED).divide(income, 2, RoundingMode.HALF_UP);
        BigDecimal targetAmount = income.multiply(BigDecimal.valueOf(target)).divide(HUNDRED, 2, RoundingMode.HALF_UP);
        return "{\"actual\":" + money(actual) + ",\"actualPct\":" + pct.toPlainString() + ",\"targetPct\":" + target
            + ",\"targetAmount\":" + money(targetAmount) + "}";
    }

    static String relief(LedgerState state, LocalDate today) {
        BigDecimal lifestyle = ZERO, sports = ZERO, sspn = ZERO;
        for (int i = 0; i < state.transactions.size(); i++) {
            Transaction tx = state.transactions.at(i);
            if (tx.date.getYear() != today.getYear() || tx.date.isAfter(today)) continue;
            switch (tx.reliefTag()) {
                case "LIFESTYLE_TECH", "BOOKS", "INTERNET" -> lifestyle = lifestyle.add(tx.amount);
                case "SPORTS" -> sports = sports.add(tx.amount);
                case "SSPN" -> sspn = sspn.add(tx.amount);
                default -> { }
            }
        }
        return "{\"year\":" + today.getYear() + ",\"lifestyle\":" + reliefBucket(lifestyle, LIFESTYLE_CAP)
            + ",\"sports\":" + reliefBucket(sports, SPORTS_CAP) + ",\"sspnTagged\":" + money(sspn) + "}";
    }

    private static String reliefBucket(BigDecimal tagged, BigDecimal cap) {
        BigDecimal progress = tagged.min(cap).multiply(HUNDRED).divide(cap, 2, RoundingMode.HALF_UP);
        return "{\"tagged\":" + money(tagged) + ",\"cap\":" + money(cap) + ",\"progressPct\":" + progress.toPlainString() + "}";
    }

    public static String ptptnPreview(String rawPrincipal, String rawTerm, String rawDate, String rawOutstanding) {
        BigDecimal principal = FinanceFields.money(rawPrincipal);
        BigDecimal outstanding = rawOutstanding.isBlank() ? principal : FinanceFields.money(rawOutstanding);
        int term = Integer.parseInt(FinanceFields.required(rawTerm, "termMonths"));
        LocalDate completion = LocalDate.parse(FinanceFields.required(rawDate, "completionDate"));
        if (principal.signum() <= 0 || principal.compareTo(new BigDecimal("1000000.00")) > 0 || outstanding.signum() < 0
            || outstanding.compareTo(new BigDecimal("1000000.00")) > 0 || term < 1 || term > 360) {
            throw new IllegalArgumentException("Use a positive principal, a term of 1–360 months and a valid settlement balance.");
        }
        BigDecimal rate = Loan.rateFor("STUDY");
        BigDecimal fee = principal.multiply(rate).multiply(BigDecimal.valueOf(term))
            .divide(BigDecimal.valueOf(1200), 2, RoundingMode.HALF_UP);
        BigDecimal total = principal.add(fee);
        return "{\"repaymentStarts\":" + quote(completion.plusMonths(12).toString())
            + ",\"ratePct\":" + rate.toPlainString() + ",\"fee\":" + money(fee) + ",\"total\":" + money(total)
            + ",\"monthly\":" + money(total.divide(BigDecimal.valueOf(term), 2, RoundingMode.HALF_UP))
            + ",\"settlementBalance\":" + money(outstanding) + ",\"settlement10\":" + money(outstanding.multiply(new BigDecimal("0.90")))
            + ",\"settlement15\":" + money(outstanding.multiply(new BigDecimal("0.85"))) + "}";
    }

    private static String money(BigDecimal amount) {
        return quote(amount.setScale(2, RoundingMode.HALF_UP).toPlainString());
    }
}
