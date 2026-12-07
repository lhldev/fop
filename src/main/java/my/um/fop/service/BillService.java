package my.um.fop.service;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.UUID;
import my.um.fop.exception.FinanceException;
import my.um.fop.model.Account;
import my.um.fop.model.Bill;
import my.um.fop.model.BillPaymentLink;
import my.um.fop.model.Transaction;
import my.um.fop.repository.LedgerState;
import static my.um.fop.util.Json.quote;

/**
 * Java-owned scheduling, validation and allocation engine for bills. The browser and MCP
 * adapters only forward requests here; every recurrence rule, unpaid-balance calculation and
 * allocation check lives in this class so the ledger state stays single-sourced.
 *
 * <p>All money is BigDecimal. Overdue unpaid balances are carried forward by counting each
 * unpaid occurrence once: an occurrence before today that is not fully paid contributes its
 * remaining amount to both the overdue total and the unpaid total.</p>
 */
public final class BillService {
    /** All dates use Malaysian local time. */
    private static final ZoneId ZONE = ZoneId.of("Asia/Kuala_Lumpur");

    private final LedgerState state;
    private final LocalDate today;

    /** Production constructor: today is the current Malaysian date. */
    public BillService(LedgerState state) {
        this(state, LocalDate.now(ZONE));
    }

    /** Test seam: deterministic date for recurrence and shortfall checks. */
    public BillService(LedgerState state, LocalDate today) {
        this.state = state;
        this.today = today;
    }

    // ---------- occurrence enumeration ----------

    /**
     * The occurrence of a bill in one month, or null when the bill does not occur then.
     * Occurrences are derived from (bill id, month), never stored, so reloads and restarts
     * can never duplicate them.
     */
    public Bill occurrence(String billId, YearMonth month) {
        Bill bill = requireBill(billId);
        LocalDate date = bill.occurrenceIn(month);
        return date == null ? null : withDate(bill, date, month);
    }

    /** Every payable occurrence from the bill's first month through {@code through}. */
    private Bill[] occurrencesThrough(Bill bill, YearMonth through) {
        Bill[] found = new Bill[64];
        int count = 0;
        YearMonth month = YearMonth.from(bill.dueDate);
        while (!month.isAfter(through)) {
            LocalDate date = bill.occurrenceIn(month);
            if (date != null) {
                if (count == found.length) {
                    Bill[] grown = new Bill[count * 2];
                    for (int i = 0; i < count; i++) grown[i] = found[i];
                    found = grown;
                }
                found[count++] = withDate(bill, date, month);
            }
            if (!bill.monthly) break;
            month = month.plusMonths(1);
        }
        Bill[] exact = new Bill[count];
        for (int i = 0; i < count; i++) exact[i] = found[i];
        return exact;
    }

    /** A bill positioned at one occurrence date (amount and identity unchanged). */
    private static Bill withDate(Bill bill, LocalDate date, YearMonth month) {
        return new Bill(bill.id, bill.name, bill.monthly, bill.amount.toPlainString(),
            date.toString(), bill.scheduledDay);
    }

    // ---------- allocation math ----------

    /** Total allocated to one occurrence (bill id + YYYY-MM) across all links. */
    public BigDecimal paidFor(String billId, YearMonth month) {
        String key = month.toString();
        BigDecimal total = BigDecimal.ZERO;
        for (int i = 0; i < state.billLinks.size(); i++) {
            BillPaymentLink link = state.billLinks.at(i);
            if (link.billId.equals(billId) && link.occurrenceMonth.equals(key)) {
                total = total.add(link.amount);
            }
        }
        return total;
    }

    /** Unpaid remainder of one occurrence, floored at zero. */
    public BigDecimal unpaidFor(String billId, YearMonth month) {
        Bill occurrence = occurrence(billId, month);
        if (occurrence == null) return BigDecimal.ZERO;
        BigDecimal remaining = occurrence.amount.subtract(paidFor(billId, month));
        return remaining.signum() > 0 ? remaining : BigDecimal.ZERO;
    }

    /**
     * Unpaid bill totals for safe-to-spend: every occurrence due before today that is not
     * fully paid (overdue, counted once), plus every unpaid occurrence due from today
     * through the last day of the current month. Future months are excluded until they begin.
     */
    public UnpaidSummary unpaidThroughEndOfMonth() {
        YearMonth current = YearMonth.from(today);
        BigDecimal unpaid = BigDecimal.ZERO;
        BigDecimal overdue = BigDecimal.ZERO;
        int occurrences = 0;
        for (int i = 0; i < state.bills.size(); i++) {
            Bill bill = state.bills.at(i);
            Bill[] list = occurrencesThrough(bill, current);
            for (int j = 0; j < list.length; j++) {
                Bill occurrence = list[j];
                BigDecimal remaining = occurrence.amount.subtract(paidFor(bill.id, YearMonth.from(occurrence.dueDate)));
                if (remaining.signum() <= 0) continue;
                unpaid = unpaid.add(remaining);
                occurrences++;
                if (occurrence.dueDate.isBefore(today)) overdue = overdue.add(remaining);
            }
        }
        return new UnpaidSummary(unpaid, overdue, occurrences);
    }

    /** Immutable unpaid-bill totals used by the safe-to-spend calculation. */
    public static final class UnpaidSummary {
        public final BigDecimal unpaidTotal;
        public final BigDecimal overdueTotal;
        public final int occurrenceCount;

        private UnpaidSummary(BigDecimal unpaidTotal, BigDecimal overdueTotal, int occurrenceCount) {
            this.unpaidTotal = unpaidTotal;
            this.overdueTotal = overdueTotal;
            this.occurrenceCount = occurrenceCount;
        }
    }

    // ---------- validation ----------

    /**
     * Validates a whole split before anything is written: the total allocated to each bill
     * occurrence must fit that occurrence's remaining unpaid balance, and the total allocated
     * from each expense must fit that expense's unallocated amount. Every link must reference
     * an existing expense and a payable occurrence. One invalid part rejects the entire
     * request, so no partial writes ever reach the ledger.
     */
    public void validateSplit(BillPaymentLink[] links, int count) {
        if (links == null || count <= 0) throw new FinanceException(422, "An allocation split is required.");
        for (int i = 0; i < count; i++) {
            BillPaymentLink link = links[i];
            Transaction tx = state.transactions.require(link.transactionId);
            if (!tx.isExpense()) {
                throw new FinanceException(422, "Only expenses can pay bills: " + tx.id);
            }
        }
        // Per-expense cap: committed allocations plus this batch cannot exceed the expense amount.
        for (int i = 0; i < count; i++) {
            BillPaymentLink link = links[i];
            BigDecimal batchFromExpense = allocatedToExpenseInBatch(links, count, link.transactionId);
            BigDecimal committed = allocatedOfCommitted(link.transactionId);
            BigDecimal unallocated = state.transactions.require(link.transactionId).amount
                .subtract(committed).subtract(batchFromExpense);
            if (unallocated.signum() < 0) {
                throw new FinanceException(422, "The split allocates " + (committed.add(batchFromExpense))
                    .setScale(2, java.math.RoundingMode.HALF_UP).toPlainString() + " from expense " + link.transactionId
                    + ", which only has RM " + state.transactions.require(link.transactionId).amount.toPlainString()
                    + " uncommitted.");
            }
        }
        // Per-occurrence cap: committed allocations plus this batch cannot exceed the occurrence amount.
        for (int i = 0; i < count; i++) {
            BillPaymentLink link = links[i];
            Bill occurrence = occurrence(link.billId, YearMonth.parse(link.occurrenceMonth));
            if (occurrence == null) {
                throw new FinanceException(404, "Bill " + link.billId + " has no occurrence in " + link.occurrenceMonth + ".");
            }
            BigDecimal batchToOccurrence = allocatedToOccurrenceInBatch(links, count, link.billId, link.occurrenceMonth);
            BigDecimal committed = paidFor(link.billId, YearMonth.parse(link.occurrenceMonth));
            BigDecimal available = occurrence.amount.subtract(committed).subtract(batchToOccurrence);
            if (available.signum() < 0) {
                throw new FinanceException(422, "The split allocates " + (committed.add(batchToOccurrence))
                    .setScale(2, java.math.RoundingMode.HALF_UP).toPlainString() + " toward " + occurrence.name + " ("
                    + link.occurrenceMonth + "), which only has RM "
                    + occurrence.amount.subtract(committed).max(java.math.BigDecimal.ZERO)
                        .setScale(2, java.math.RoundingMode.HALF_UP).toPlainString()
                    + " unpaid.");
            }
        }
    }

    /** Amounts already committed to this expense in the ledger (excluding nothing). */
    private BigDecimal allocatedOfCommitted(String transactionId) {
        BigDecimal total = BigDecimal.ZERO;
        for (int i = 0; i < state.billLinks.size(); i++) {
            BillPaymentLink link = state.billLinks.at(i);
            if (link.transactionId.equals(transactionId)) total = total.add(link.amount);
        }
        return total;
    }

    /** The whole incoming batch's allocations charged against one expense. */
    private static BigDecimal allocatedToExpenseInBatch(BillPaymentLink[] batch, int count, String transactionId) {
        BigDecimal total = BigDecimal.ZERO;
        for (int i = 0; i < count; i++) {
            BillPaymentLink link = batch[i];
            if (link.transactionId.equals(transactionId)) total = total.add(link.amount);
        }
        return total;
    }

    /** All allocations in the incoming batch for one occurrence. */
    private static BigDecimal allocatedToOccurrenceInBatch(BillPaymentLink[] batch, int count, String billId, String month) {
        BigDecimal total = BigDecimal.ZERO;
        for (int i = 0; i < count; i++) {
            BillPaymentLink link = batch[i];
            if (link.billId.equals(billId) && link.occurrenceMonth.equals(month)) total = total.add(link.amount);
        }
        return total;
    }

    /**
     * Effect of deleting a linked expense: which occurrences reopen and by how much.
     * Used for the confirmation dialog and by the delete operation itself.
     */
    public ReopenedBill[] reopenedByDeleting(String transactionId) {
        BillPaymentLink[] mine = new BillPaymentLink[state.billLinks.size()];
        int count = 0;
        for (int i = 0; i < state.billLinks.size(); i++) {
            if (state.billLinks.at(i).transactionId.equals(transactionId)) mine[count++] = state.billLinks.at(i);
        }
        ReopenedBill[] reopened = new ReopenedBill[count];
        for (int i = 0; i < count; i++) {
            reopened[i] = new ReopenedBill(mine[i].billId, mine[i].occurrenceMonth, mine[i].amount);
        }
        return reopened;
    }

    /** One bill occurrence that reopens when its paying expense is deleted. */
    public static final class ReopenedBill {
        public final String billId, month;
        public final BigDecimal amount;

        private ReopenedBill(String billId, String month, BigDecimal amount) {
            this.billId = billId;
            this.month = month;
            this.amount = amount;
        }
    }

    /** Removes every allocation of one expense (used when the expense is deleted). */
    public void removeLinksOf(String transactionId) {
        for (int i = state.billLinks.size() - 1; i >= 0; i--) {
            if (state.billLinks.at(i).transactionId.equals(transactionId)) {
                String id = state.billLinks.at(i).id;
                state.billLinks.remove(id);
            }
        }
    }

    private Bill requireBill(String id) {
        for (int i = 0; i < state.bills.size(); i++) {
            if (state.bills.at(i).id.equals(id)) return state.bills.at(i);
        }
        throw new my.um.fop.exception.EntityNotFoundException("Unknown bill: " + id);
    }

    // ---------- JSON views ----------

    /** Detailed bill list with occurrence dates, unpaid balances and payment links. */
    public String billsJson(String monthFilter) {
        YearMonth through = YearMonth.from(today);
        StringBuilder out = new StringBuilder("[");
        int written = 0;
        for (int i = 0; i < state.bills.size(); i++) {
            Bill bill = state.bills.at(i);
            Bill[] occurrences = occurrencesThrough(bill, through);
            for (int j = 0; j < occurrences.length; j++) {
                Bill occurrence = occurrences[j];
                YearMonth month = YearMonth.from(occurrence.dueDate);
                if (monthFilter != null && !monthFilter.isEmpty() && !month.toString().equals(monthFilter)) continue;
                if (written > 0) out.append(',');
                BigDecimal paid = paidFor(bill.id, month);
                BigDecimal unpaid = occurrence.amount.subtract(paid);
                if (unpaid.signum() < 0) unpaid = BigDecimal.ZERO;
                boolean overdue = occurrence.dueDate.isBefore(today) && unpaid.signum() > 0;
                out.append("{\"billId\":").append(quote(bill.id))
                    .append(",\"name\":").append(quote(bill.name))
                    .append(",\"monthly\":").append(bill.monthly)
                    .append(",\"month\":").append(quote(month.toString()))
                    .append(",\"dueDate\":").append(quote(occurrence.dueDate.toString()))
                    .append(",\"amount\":").append(quote(occurrence.amount.toPlainString()))
                    .append(",\"paid\":").append(quote(paid.setScale(2, RoundingMode.HALF_UP).toPlainString()))
                    .append(",\"unpaid\":").append(quote(unpaid.setScale(2, RoundingMode.HALF_UP).toPlainString()))
                    .append(",\"overdue\":").append(overdue)
                    .append(",\"links\":").append(linksJson(bill.id, month)).append('}');
                written++;
            }
        }
        return out.append(']').toString();
    }

    private String linksJson(String billId, YearMonth month) {
        StringBuilder out = new StringBuilder("[");
        int written = 0;
        for (int i = 0; i < state.billLinks.size(); i++) {
            BillPaymentLink link = state.billLinks.at(i);
            if (!link.billId.equals(billId) || !link.occurrenceMonth.equals(month.toString())) continue;
            if (written > 0) out.append(',');
            out.append("{\"transactionId\":").append(quote(link.transactionId))
                .append(",\"amount\":").append(quote(link.amount.toPlainString())).append('}');
            written++;
        }
        return out.append(']').toString();
    }

    /**
     * Safe-to-spend-after-bills extension: daily spendable amount for the rest of this month
     * once unpaid bills (overdue plus due through month end) are reserved. Java computes the
     * whole figure; the browser only renders it.
     */
    public String safeToSpendAfterBillsJson(BigDecimal spendableFunds) {
        UnpaidSummary summary = unpaidThroughEndOfMonth();
        BigDecimal net = spendableFunds.subtract(summary.unpaidTotal);
        BigDecimal shortfall = summary.unpaidTotal.subtract(spendableFunds);
        if (shortfall.signum() < 0) shortfall = BigDecimal.ZERO;
        YearMonth month = YearMonth.from(today);
        int daysRemaining = month.lengthOfMonth() - today.getDayOfMonth() + 1;
        BigDecimal days = BigDecimal.valueOf(daysRemaining);
        BigDecimal cashRemaining = net.max(BigDecimal.ZERO);
        BigDecimal daily = cashRemaining.divide(days, 2, RoundingMode.FLOOR);
        BigDecimal budgetRemaining = BigDecimal.ZERO.setScale(2);
        int budgetCount = 0;
        AnalyticsService analytics = new AnalyticsService(state);
        for (int i = 0; i < state.budgets.size(); i++) {
            if (!state.budgets.at(i).month.equals(month)) continue;
            budgetRemaining = budgetRemaining.add(analytics.remainingBudget(i, summary.unpaidTotal));
            budgetCount++;
        }
        BigDecimal plannedDaily = budgetCount == 0 ? daily
            : cashRemaining.min(budgetRemaining).divide(days, 2, RoundingMode.FLOOR);
        return "{\"asOf\":" + quote(today.toString())
            + ",\"month\":" + quote(month.toString())
            + ",\"spendableFunds\":" + quote(spendableFunds.setScale(2, RoundingMode.HALF_UP).toPlainString())
            + ",\"unpaidTotal\":" + quote(summary.unpaidTotal.setScale(2, RoundingMode.HALF_UP).toPlainString())
            + ",\"overdueTotal\":" + quote(summary.overdueTotal.setScale(2, RoundingMode.HALF_UP).toPlainString())
            + ",\"unpaidOccurrences\":" + summary.occurrenceCount
            + ",\"daysRemaining\":" + daysRemaining
            + ",\"dailySpend\":" + quote(daily.toPlainString())
            + ",\"plannedDailySpend\":" + quote(plannedDaily.toPlainString())
            + ",\"budgetCount\":" + budgetCount
            + ",\"budgetRemaining\":" + quote(budgetRemaining.toPlainString())
            + ",\"shortfall\":" + quote(shortfall.setScale(2, RoundingMode.HALF_UP).toPlainString()) + "}";
    }

    /**
     * Projected shortfall after a proposed ordinary expense: the bill shortfall with the
     * expense's debit netted against spendable funds. Pure Java preview; nothing is saved.
     */
    public String expensePreviewJson(BigDecimal spendableFunds, BigDecimal expenseAmount) {
        UnpaidSummary summary = unpaidThroughEndOfMonth();
        BigDecimal projectedFunds = spendableFunds.subtract(expenseAmount);
        BigDecimal shortfall = summary.unpaidTotal.subtract(projectedFunds);
        BigDecimal currentShortfall = summary.unpaidTotal.subtract(spendableFunds);
        if (shortfall.signum() < 0) shortfall = BigDecimal.ZERO;
        if (currentShortfall.signum() < 0) currentShortfall = BigDecimal.ZERO;
        return "{\"unpaidTotal\":" + quote(summary.unpaidTotal.setScale(2, RoundingMode.HALF_UP).toPlainString())
            + ",\"projectedShortfall\":" + quote(shortfall.setScale(2, RoundingMode.HALF_UP).toPlainString())
            + ",\"currentShortfall\":" + quote(currentShortfall.setScale(2, RoundingMode.HALF_UP).toPlainString())
            + ",\"worsens\":" + (shortfall.compareTo(currentShortfall) > 0) + "}";
    }

    /**
     * Projected shortfall after a proposed bill payment: the debit reduces available funds
     * while its allocations reduce unpaid bills, computed together. A fee-free RM30 payment
     * toward a reserved bill moves both sides by RM30, leaving any shortfall unchanged.
     */
    public String paymentPreviewJson(BigDecimal spendableFunds, BigDecimal debit, BillPaymentLink[] links, int count) {
        UnpaidSummary summary = unpaidThroughEndOfMonth();
        BigDecimal allocationTotal = BigDecimal.ZERO;
        for (int i = 0; i < count; i++) allocationTotal = allocationTotal.add(links[i].amount);
        BigDecimal projectedFunds = spendableFunds.subtract(debit);
        BigDecimal projectedUnpaid = summary.unpaidTotal.subtract(allocationTotal);
        BigDecimal shortfall = projectedUnpaid.subtract(projectedFunds);
        BigDecimal currentShortfall = summary.unpaidTotal.subtract(spendableFunds);
        if (shortfall.signum() < 0) shortfall = BigDecimal.ZERO;
        if (currentShortfall.signum() < 0) currentShortfall = BigDecimal.ZERO;
        return "{\"unpaidTotal\":" + quote(summary.unpaidTotal.setScale(2, RoundingMode.HALF_UP).toPlainString())
            + ",\"projectedUnpaid\":" + quote(projectedUnpaid.setScale(2, RoundingMode.HALF_UP).toPlainString())
            + ",\"projectedShortfall\":" + quote(shortfall.setScale(2, RoundingMode.HALF_UP).toPlainString())
            + ",\"currentShortfall\":" + quote(currentShortfall.setScale(2, RoundingMode.HALF_UP).toPlainString()) + "}";
    }

    /**
     * Stable id for one (expense, bill, month, sequence) allocation. The sequence
     * distinguishes multiple instalments of one expense toward the same occurrence,
     * while retries of the same request reproduce the same ids, keeping them idempotent.
     */
    public static String linkId(String transactionId, String billId, String month) {
        return linkId(transactionId, billId, month, 0);
    }

    public static String linkId(String transactionId, String billId, String month, int sequence) {
        return "LNK-" + UUID.nameUUIDFromBytes(("billpay-v1|" + transactionId + "|" + billId + "|" + month
            + "|" + sequence).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
}
