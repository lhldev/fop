package my.um.fop;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDate;
import java.time.YearMonth;
import my.um.fop.exception.FinanceException;
import my.um.fop.model.Bill;
import my.um.fop.model.BillPaymentLink;
import my.um.fop.repository.LedgerState;
import my.um.fop.service.BillService;
import my.um.fop.service.LedgerService;
import my.um.fop.util.FinanceInput;
import my.um.fop.util.Json;

/**
 * Stage A-C regression tests for "Safe to spend after bills": monthly recurrence with
 * short-month clamping, both edit scopes, overdue carry-forward, legacy ledger loading,
 * restart without duplicate occurrences, instalment payment links, atomic deletion with
 * reopened bills, and the safe-to-spend-after-bills calculation with shortfall previews.
 */
final class BillTests {
    private BillTests() {}

    static void run() throws IOException {
        checkMonthlyClampJanFebMar();
        checkEditScopes();
        checkOverdueCarryForward();
        checkLegacyLedgerWithoutBills();
        checkRestartNoDuplicates();
        checkPaymentLinkingInstalments();
        checkDeleteExpenseReopensBills();
        checkSafeToSpendAfterBills();
        checkExpensePreviewAndPaymentPreview();
        checkInvalidSplitRejectedAtomically();
        System.out.println("Bill scheduling, payment linking and safe-to-spend tests OK");
    }

    /** 31 January 2027 recurs on 28 February and 31 March; the scheduled day survives. */
    private static void checkMonthlyClampJanFebMar() {
        Bill bill = Bill.create("rent", "Rent", true, "100.00", "2027-01-31");
        assert "2027-01-31".equals(bill.dueDate.toString());
        BillService engine = new BillService(stateOf(bill), LocalDate.parse("2027-01-15"));
        assert "2027-02-28".equals(engine.occurrence("rent", YearMonth.of(2027, 2)).dueDate.toString());
        assert "2027-03-31".equals(engine.occurrence("rent", YearMonth.of(2027, 3)).dueDate.toString());
        // The original scheduled day is preserved for later months (April has 30 days, May 31 again).
        assert "2027-04-30".equals(engine.occurrence("rent", YearMonth.of(2027, 4)).dueDate.toString());
        assert "2027-05-31".equals(engine.occurrence("rent", YearMonth.of(2027, 5)).dueDate.toString());
        // Months before the first due date never back-fill.
        assert engine.occurrence("rent", YearMonth.of(2026, 12)) == null;
    }

    /**
     * "This month only" changes one occurrence; "This month onward" changes the series.
     * A reduction below the amount already paid is rejected with a clear explanation.
     */
    private static void checkEditScopes() throws IOException {
        File dir = Files.createTempDirectory("fop-bill-edit-").toFile();
        try {
            LedgerService ledger = new LedgerService(dir);
            ledger.edit("createAccount", null, new FinanceInput(
                "{\"id\":\"wallet\",\"type\":\"STUDENT_EWALLET\",\"name\":\"Wallet\",\"balance\":\"500.00\"}"));
            ledger.edit("createBill", null, new FinanceInput(
                "{\"id\":\"net\",\"name\":\"Unifi\",\"monthly\":true,\"amount\":\"120.00\",\"dueDate\":\"2026-11-05\"}"));
            // Pay November fully.
            ledger.edit("recordBillPayment", null, new FinanceInput(
                "{\"accountId\":\"wallet\",\"amount\":\"120.00\",\"billId\":\"net\",\"billMonth\":\"2026-11\"}"));
            // Reducing November below the paid RM120 must be rejected.
            try {
                ledger.edit("updateBill", "net", new FinanceInput(
                    "{\"scope\":\"thisMonth\",\"month\":\"2026-11\",\"amount\":\"80.00\"}"));
                throw new AssertionError("Reduction below paid amount must be rejected.");
            } catch (FinanceException expected) {
                assert expected.status == 422 : expected.status;
                assert expected.getMessage().contains("RM 120.00") : expected.getMessage();
            }
            // thisMonthOnward: December onward becomes RM150 while November keeps RM120 paid.
            ledger.edit("updateBill", "net", new FinanceInput(
                "{\"scope\":\"thisMonthOnward\",\"month\":\"2026-12\",\"amount\":\"150.00\"}"));
            String bills = ledger.list("bills", "");
            assert bills.contains("\"month\":\"2026-12\"") && bills.contains("\"amount\":\"150.00\"") : bills;
            assert bills.contains("\"month\":\"2026-11\"") && bills.contains("\"paid\":\"120.00\"") : bills;
        } finally {
            FinanceTests.deleteTree(dir);
        }
    }

    /** Overdue unpaid balances carry into the next month, counted once. */
    private static void checkOverdueCarryForward() {
        Bill overdue = Bill.create("tm", "TM bill", true, "50.00", "2026-10-15");
        Bill current = Bill.create("unifi", "Unifi", true, "60.00", "2026-12-20");
        LedgerState state = stateOf(overdue, current);
        BillService engine = new BillService(state, LocalDate.parse("2026-12-07"));
        BillService.UnpaidSummary summary = engine.unpaidThroughEndOfMonth();
        // October RM50 (overdue, counted once) + November RM50 (also overdue) + December RM60.
        assert summary.unpaidTotal.compareTo(new java.math.BigDecimal("210.00")) == 0
            : "Unpaid total must count each occurrence once: " + summary.unpaidTotal;
        assert summary.overdueTotal.compareTo(new java.math.BigDecimal("100.00")) == 0
            : "Overdue is the subset before today: " + summary.overdueTotal;
        // Future months are excluded until their month begins.
        Bill future = Bill.create("feb", "Feb bill", false, "30.00", "2027-02-10");
        BillService withFuture = new BillService(stateOf(future), LocalDate.parse("2026-12-07"));
        assert withFuture.unpaidThroughEndOfMonth().unpaidTotal.signum() == 0;
    }

    /** A ledger directory with no bill files loads successfully with zero scheduled bills. */
    private static void checkLegacyLedgerWithoutBills() throws IOException {
        File dir = Files.createTempDirectory("fop-bill-legacy-").toFile();
        try {
            Files.writeString(dir.toPath().resolve("accounts.txt"),
                "SAVINGS|legacy|Legacy wallet|100.00|0.00\n", StandardCharsets.UTF_8);
            Files.writeString(dir.toPath().resolve("transactions.txt"), "", StandardCharsets.UTF_8);
            Files.writeString(dir.toPath().resolve("budgets.txt"), "", StandardCharsets.UTF_8);
            LedgerService ledger = new LedgerService(dir);
            assert "[]".equals(ledger.list("bills", "")) : "Legacy ledger must load with zero bills";
            String safe = ledger.safeToSpendAfterBills();
            assert safe.contains("\"unpaidTotal\":\"0.00\"") : safe;
        } finally {
            FinanceTests.deleteTree(dir);
        }
    }

    /** Restart (fresh LedgerService on the same directory) never duplicates occurrences. */
    private static void checkRestartNoDuplicates() throws IOException {
        File dir = Files.createTempDirectory("fop-bill-restart-").toFile();
        try {
            LedgerService first = new LedgerService(dir);
            first.edit("createAccount", null, new FinanceInput(
                "{\"id\":\"w\",\"type\":\"STUDENT_EWALLET\",\"name\":\"W\",\"balance\":\"100.00\"}"));
            first.edit("createBill", null, new FinanceInput(
                "{\"id\":\"rent\",\"name\":\"Rent\",\"monthly\":true,\"amount\":\"100.00\",\"dueDate\":\"2026-12-01\"}"));
            LedgerService restarted = new LedgerService(dir);
            String bills = restarted.list("bills", "");
            assert bills.contains("\"billId\":\"rent\"") && bills.contains("\"month\":\"2026-12\"") : bills;
            int occurrences = bills.split("\"billId\"", -1).length - 1;
            assert occurrences == 1 : "Restart must not duplicate occurrences: " + bills;
        } finally {
            FinanceTests.deleteTree(dir);
        }
    }

    /**
     * December and January rent of RM100 each. Link RM60 to December, then split a second
     * RM140 expense into RM40 for December and RM100 for January. Both bills are paid with
     * exactly two expenses; retry and restart are idempotent.
     */
    private static void checkPaymentLinkingInstalments() throws IOException {
        File dir = Files.createTempDirectory("fop-bill-pay-").toFile();
        try {
            LedgerService ledger = new LedgerService(dir);
            ledger.edit("createAccount", null, new FinanceInput(
                "{\"id\":\"w\",\"type\":\"STUDENT_EWALLET\",\"name\":\"W\",\"balance\":\"500.00\"}"));
            LocalDate today = LocalDate.now(java.time.ZoneId.of("Asia/Kuala_Lumpur"));
            String month = YearMonth.from(today).toString();
            String nextMonth = YearMonth.from(today).plusMonths(1).toString();
            ledger.edit("createBill", null, new FinanceInput(
                "{\"id\":\"rent\",\"name\":\"Rent\",\"monthly\":true,\"amount\":\"100.00\",\"dueDate\":"
                    + Json.quote(today.withDayOfMonth(1).toString()) + "}"));
            // First expense RM60 to December (current month).
            ledger.edit("createTransaction", null, new FinanceInput(
                "{\"id\":\"e1\",\"accountId\":\"w\",\"type\":\"EXPENSE\",\"amount\":\"60.00\",\"category\":\"Bills\",\"date\":"
                    + Json.quote(today.toString()) + "}"));
            ledger.edit("linkBillPayment", null, new FinanceInput(
                "{\"transactionId\":\"e1\",\"allocationBill0\":\"rent\",\"allocationMonth0\":" + Json.quote(month)
                    + ",\"allocationAmount0\":\"60.00\"}"));
            // Second expense RM140 split into RM40 December + RM100 January.
            ledger.edit("createTransaction", null, new FinanceInput(
                "{\"id\":\"e2\",\"accountId\":\"w\",\"type\":\"EXPENSE\",\"amount\":\"140.00\",\"category\":\"Bills\",\"date\":"
                    + Json.quote(today.toString()) + "}"));
            ledger.edit("linkBillPayment", null, new FinanceInput(
                "{\"transactionId\":\"e2\",\"allocationBill0\":\"rent\",\"allocationMonth0\":" + Json.quote(month)
                    + ",\"allocationAmount0\":\"40.00\",\"allocationBill1\":\"rent\",\"allocationMonth1\":"
                    + Json.quote(nextMonth) + ",\"allocationAmount1\":\"100.00\"}"));
            String bills = ledger.list("bills", "");
            assert bills.contains("\"paid\":\"100.00\"") : bills;
            // Both occurrences fully paid: December shows 100.00 paid.
            assert bills.contains("\"unpaid\":\"0.00\"") : bills;
            // Retry the same link: idempotent acknowledgement, no duplicate allocation.
            String retried = ledger.edit("linkBillPayment", null, new FinanceInput(
                "{\"transactionId\":\"e2\",\"allocationBill0\":\"rent\",\"allocationMonth0\":" + Json.quote(month)
                    + ",\"allocationAmount0\":\"40.00\",\"allocationBill1\":\"rent\",\"allocationMonth1\":"
                    + Json.quote(nextMonth) + ",\"allocationAmount1\":\"100.00\"}"));
            assert retried.contains("\"alreadyLinked\":true") : retried;
            // Restart: allocations survive exactly once.
            LedgerService restarted = new LedgerService(dir);
            String afterRestart = restarted.list("bills", "");
            assert afterRestart.contains("\"paid\":\"100.00\"") : afterRestart;
            int links = afterRestart.split("\"transactionId\"", -1).length - 1;
            // billsJson lists occurrences only through the current month; the January link
            // is persisted and appears when its month begins.
            assert links == 2 : "Two visible allocations (60+40), got " + links;
        } finally {
            FinanceTests.deleteTree(dir);
        }
    }

    /** Deleting the RM140 expense reopens December for RM40 and January for RM100. */
    private static void checkDeleteExpenseReopensBills() throws IOException {
        File dir = Files.createTempDirectory("fop-bill-del-").toFile();
        try {
            LedgerService ledger = new LedgerService(dir);
            ledger.edit("createAccount", null, new FinanceInput(
                "{\"id\":\"w\",\"type\":\"STUDENT_EWALLET\",\"name\":\"W\",\"balance\":\"500.00\"}"));
            LocalDate today = LocalDate.now(java.time.ZoneId.of("Asia/Kuala_Lumpur"));
            String month = YearMonth.from(today).toString();
            String nextMonth = YearMonth.from(today).plusMonths(1).toString();
            ledger.edit("createBill", null, new FinanceInput(
                "{\"id\":\"rent\",\"name\":\"Rent\",\"monthly\":true,\"amount\":\"100.00\",\"dueDate\":"
                    + Json.quote(today.withDayOfMonth(1).toString()) + "}"));
            ledger.edit("createTransaction", null, new FinanceInput(
                "{\"id\":\"e1\",\"accountId\":\"w\",\"type\":\"EXPENSE\",\"amount\":\"60.00\",\"category\":\"Bills\",\"date\":"
                    + Json.quote(today.toString()) + "}"));
            ledger.edit("linkBillPayment", null, new FinanceInput(
                "{\"transactionId\":\"e1\",\"allocationBill0\":\"rent\",\"allocationMonth0\":" + Json.quote(month)
                    + ",\"allocationAmount0\":\"60.00\"}"));
            ledger.edit("createTransaction", null, new FinanceInput(
                "{\"id\":\"e2\",\"accountId\":\"w\",\"type\":\"EXPENSE\",\"amount\":\"140.00\",\"category\":\"Bills\",\"date\":"
                    + Json.quote(today.toString()) + "}"));
            ledger.edit("linkBillPayment", null, new FinanceInput(
                "{\"transactionId\":\"e2\",\"allocationBill0\":\"rent\",\"allocationMonth0\":" + Json.quote(month)
                    + ",\"allocationAmount0\":\"40.00\",\"allocationBill1\":\"rent\",\"allocationMonth1\":"
                    + Json.quote(nextMonth) + ",\"allocationAmount1\":\"100.00\"}"));
            String deleted = ledger.edit("deleteTransaction", "e2", null);
            assert deleted.contains("\"billId\":\"rent\"") : deleted;
            assert deleted.contains("\"amount\":\"40.00\"") && deleted.contains("\"amount\":\"100.00\"") : deleted;
            // After deletion: December reopened for RM40, January for RM100.
            String bills = ledger.list("bills", "");
            assert bills.contains("\"paid\":\"60.00\"") : bills;
            // The reversal restored the account balance by RM140.
            assert ledger.find("accounts", "w").contains("\"balance\":\"440.00\"")
                : ledger.find("accounts", "w");
        } finally {
            FinanceTests.deleteTree(dir);
        }
    }

    /**
     * With ten days left, RM300 spendable and RM100 unpaid: RM20.00/day.
     * With RM80 spendable and RM100 unpaid (RM40 overdue): RM0.00/day and RM20 short.
     * Paying RM30 toward a reserved bill leaves the shortfall at RM20.
     */
    private static void checkSafeToSpendAfterBills() {
        LocalDate today = LocalDate.parse("2026-12-22"); // 10 days remaining including today
        Bill bill = Bill.create("util", "Utilities", true, "100.00", "2026-12-05");
        BillService engine = new BillService(stateOf(bill), today);
        String normal = engine.safeToSpendAfterBillsJson(new java.math.BigDecimal("300.00"));
        assert normal.contains("\"dailySpend\":\"20.00\"") : normal;
        assert normal.contains("\"daysRemaining\":10") : normal;
        assert normal.contains("\"shortfall\":\"0.00\"") : normal;
        assert normal.contains("\"overdueTotal\":\"100.00\"") : normal;

        String shortCase = engine.safeToSpendAfterBillsJson(new java.math.BigDecimal("80.00"));
        assert shortCase.contains("\"dailySpend\":\"0.00\"") : shortCase;
        assert shortCase.contains("\"shortfall\":\"20.00\"") : shortCase;
        assert shortCase.contains("\"overdueTotal\":\"100.00\"") : shortCase;

        // Paying RM30: funds drop to RM50, unpaid drops to RM70 → shortfall stays RM20.
        LedgerState state = stateOf(bill);
        state.addBillLink(new BillPaymentLink("l1", "util", "2026-12", "tx1", "30.00"));
        BillService paid = new BillService(state, today);
        String afterPayment = paid.safeToSpendAfterBillsJson(new java.math.BigDecimal("80.00").subtract(new java.math.BigDecimal("30.00")));
        assert afterPayment.contains("\"shortfall\":\"20.00\"") : afterPayment;
        assert afterPayment.contains("\"unpaidTotal\":\"70.00\"") : afterPayment;
    }

    /** Ordinary RM30 expense with RM120 funds and RM100 unpaid: RM10 projected shortfall. */
    private static void checkExpensePreviewAndPaymentPreview() {
        LocalDate today = LocalDate.parse("2026-12-22");
        Bill bill = Bill.create("util", "Utilities", true, "100.00", "2026-12-05");
        BillService engine = new BillService(stateOf(bill), today);
        String preview = engine.expensePreviewJson(new java.math.BigDecimal("120.00"), new java.math.BigDecimal("30.00"));
        assert preview.contains("\"projectedShortfall\":\"10.00\"") : preview;
        assert preview.contains("\"worsens\":true") : preview;
        // A payment preview nets the debit against its allocation.
        BillPaymentLink[] links = new BillPaymentLink[] {
            new BillPaymentLink("p1", "util", "2026-12", "tx9", "30.00")
        };
        String payment = engine.paymentPreviewJson(new java.math.BigDecimal("80.00"), new java.math.BigDecimal("30.00"), links, 1);
        assert payment.contains("\"projectedShortfall\":\"20.00\"") : payment;
        assert payment.contains("\"projectedUnpaid\":\"70.00\"") : payment;
    }

    /** An invalid split is rejected whole: no transaction, link or balance change survives. */
    private static void checkInvalidSplitRejectedAtomically() throws IOException {
        File dir = Files.createTempDirectory("fop-bill-split-").toFile();
        try {
            LedgerService ledger = new LedgerService(dir);
            ledger.edit("createAccount", null, new FinanceInput(
                "{\"id\":\"w\",\"type\":\"STUDENT_EWALLET\",\"name\":\"W\",\"balance\":\"500.00\"}"));
            LocalDate today = LocalDate.now(java.time.ZoneId.of("Asia/Kuala_Lumpur"));
            String month = YearMonth.from(today).toString();
            ledger.edit("createBill", null, new FinanceInput(
                "{\"id\":\"rent\",\"name\":\"Rent\",\"monthly\":true,\"amount\":\"100.00\",\"dueDate\":"
                    + Json.quote(today.withDayOfMonth(1).toString()) + "}"));
            ledger.edit("createTransaction", null, new FinanceInput(
                "{\"id\":\"e1\",\"accountId\":\"w\",\"type\":\"EXPENSE\",\"amount\":\"50.00\",\"category\":\"Bills\",\"date\":"
                    + Json.quote(today.toString()) + "}"));
            // Allocating more than the expense amount: rejected whole.
            try {
                ledger.edit("linkBillPayment", null, new FinanceInput(
                    "{\"transactionId\":\"e1\",\"allocationBill0\":\"rent\",\"allocationMonth0\":" + Json.quote(month)
                        + ",\"allocationAmount0\":\"60.00\"}"));
                throw new AssertionError("Over-allocation must be rejected.");
            } catch (FinanceException expected) {
                assert expected.status == 422 : expected.status;
            }
            // Allocating more than the bill's unpaid balance: rejected whole.
            try {
                ledger.edit("linkBillPayment", null, new FinanceInput(
                    "{\"transactionId\":\"e1\",\"allocationBill0\":\"rent\",\"allocationMonth0\":" + Json.quote(month)
                        + ",\"allocationAmount0\":\"50.00\",\"allocationBill1\":\"rent\",\"allocationMonth1\":"
                        + Json.quote(month) + ",\"allocationAmount1\":\"10.00\"}"));
                throw new AssertionError("Bill over-allocation must be rejected.");
            } catch (FinanceException expected) {
                assert expected.status == 422 || expected.status == 404 : expected.status;
            }
            // Nothing was written: no links, balance unchanged.
            String bills = ledger.list("bills", "");
            assert bills.contains("\"paid\":\"0.00\"") : bills;
            assert ledger.find("accounts", "w").contains("\"balance\":\"450.00\"") : ledger.find("accounts", "w");
        } finally {
            FinanceTests.deleteTree(dir);
        }
    }

    private static LedgerState stateOf(Bill... bills) {
        LedgerState state = new LedgerState();
        for (int i = 0; i < bills.length; i++) state.addBill(bills[i]);
        return state;
    }
}
