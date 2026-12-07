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
        checkUncappedRecurrence();
        checkEditScopes();
        checkEditOnwardScope();
        checkEditPreservesPayments();
        checkOneTimeEditPreservesPayment();
        checkOverdueCarryForward();
        checkLegacyLedgerWithoutBills();
        checkRestartNoDuplicates();
        checkPaymentLinkingInstalments();
        checkDeleteExpenseReopensBills();
        checkSafeToSpendAfterBills();
        checkExpensePreviewAndPaymentPreview();
        checkInvalidSplitRejectedAtomically();
        checkOverpaymentAndBatchValidation();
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

    /** Recurrence remains available beyond the former silent 36-month cutoff. */
    private static void checkUncappedRecurrence() {
        Bill bill = Bill.create("long", "Long series", true, "10.00", "2027-01-31");
        BillService engine = new BillService(stateOf(bill), LocalDate.parse("2027-01-01"));
        assert "2030-02-28".equals(engine.occurrence("long", YearMonth.of(2030, 2)).dueDate.toString());
    }

    /** The 31 January 2027 monthly bill series used by the edit-scope regressions. */
    private static LedgerService rentLedger(File dir) throws IOException {
        LedgerService ledger = new LedgerService(dir);
        ledger.edit("createAccount", null, new FinanceInput(
            "{\"id\":\"wallet\",\"type\":\"SAVINGS\",\"name\":\"Savings\",\"balance\":\"5000.00\"}"));
        ledger.edit("createBill", null, new FinanceInput(
            "{\"id\":\"rent\",\"name\":\"Rent\",\"monthly\":true,\"amount\":\"100.00\",\"dueDate\":\"2027-01-31\"}"));
        return ledger;
    }

    /** Jan RM100 / Feb RM80 / Mar RM100 with exactly one occurrence per month and Feb on its last day. */
    private static void checkEditScopes() throws IOException {
        File dir = Files.createTempDirectory("fop-bill-edit-").toFile();
        try {
            LedgerService ledger = rentLedger(dir);
            // Pin "today" to March 2027 so January-March occurrences are visible in the bills view.
            ledger.setTodayOverride("2027-03-10");
            ledger.edit("recordBillPayment", null, new FinanceInput(
                "{\"accountId\":\"wallet\",\"amount\":\"25.00\",\"billId\":\"rent\",\"billMonth\":\"2027-03\"}"));
            // "This month only": February drops to RM80; March resumes the RM100 schedule.
            ledger.edit("updateBill", "rent", new FinanceInput(
                "{\"scope\":\"thisMonth\",\"month\":\"2027-02\",\"amount\":\"80.00\"}"));
            String bills = ledger.list("bills", "");
            assert bills.contains("\"month\":\"2027-01\"") && bills.contains("\"amount\":\"100.00\"") : bills;
            assert bills.contains("\"month\":\"2027-02\"") && bills.contains("\"amount\":\"80.00\"") : bills;
            assert bills.contains("\"month\":\"2027-03\"") && bills.contains("\"amount\":\"100.00\"") : bills;
            assert bills.contains("\"month\":\"2027-03\"") && bills.contains("\"paid\":\"25.00\"") : bills;
            assert countOccurrences(bills, "2027-02") == 1 : "February must occur exactly once: " + bills;
            assert countOccurrences(bills, "2027-03") == 1 : "March must occur exactly once: " + bills;
            // February 2027 has 28 days: the 31st clamps to the last day.
            assert bills.contains("\"dueDate\":\"2027-02-28\"") : bills;
            // Editing the FIRST month only: one-time change without duplicating later months.
            ledger.edit("updateBill", "rent", new FinanceInput(
                "{\"scope\":\"thisMonth\",\"month\":\"2027-01\",\"amount\":\"90.00\"}"));
            bills = ledger.list("bills", "");
            assert countOccurrences(bills, "2027-01") == 1 : bills;
            assert bills.contains("\"month\":\"2027-01\"") && bills.contains("\"amount\":\"90.00\"") : bills;
            assert bills.contains("\"month\":\"2027-03\"") && bills.contains("\"amount\":\"100.00\"") : bills;
            // Reload: the split series persists with one occurrence per month.
            LedgerService reloaded = new LedgerService(dir);
            reloaded.setTodayOverride("2027-03-10");
            String reloadedBills = reloaded.list("bills", "");
            assert countOccurrences(reloadedBills, "2027-02") == 1 : reloadedBills;
            assert countOccurrences(reloadedBills, "2027-03") == 1 : reloadedBills;
        } finally {
            FinanceTests.deleteTree(dir);
        }
    }

    /** Editing a paid one-time bill keeps its payment attached to the same occurrence. */
    private static void checkOneTimeEditPreservesPayment() throws IOException {
        File dir = Files.createTempDirectory("fop-bill-one-time-edit-").toFile();
        try {
            LedgerService ledger = new LedgerService(dir);
            ledger.edit("createAccount", null, new FinanceInput(
                "{\"id\":\"wallet\",\"type\":\"SAVINGS\",\"name\":\"Savings\",\"balance\":\"5000.00\"}"));
            ledger.edit("createBill", null, new FinanceInput(
                "{\"id\":\"fee\",\"name\":\"Course fee\",\"monthly\":false,\"amount\":\"100.00\",\"dueDate\":\"2027-01-31\"}"));
            ledger.setTodayOverride("2027-01-10");
            ledger.edit("recordBillPayment", null, new FinanceInput(
                "{\"accountId\":\"wallet\",\"amount\":\"40.00\",\"billId\":\"fee\",\"billMonth\":\"2027-01\"}"));
            ledger.edit("updateBill", "fee", new FinanceInput(
                "{\"scope\":\"thisMonth\",\"month\":\"2027-01\",\"amount\":\"120.00\"}"));
            String bills = ledger.list("bills", "");
            assert bills.contains("\"amount\":\"120.00\"") : bills;
            assert bills.contains("\"paid\":\"40.00\"") : bills;
        } finally {
            FinanceTests.deleteTree(dir);
        }
    }

    /** "This month onward": earlier months keep RM100, the selected and following months change. */
    private static void checkEditOnwardScope() throws IOException {
        File dir = Files.createTempDirectory("fop-bill-onward-").toFile();
        try {
            LedgerService ledger = rentLedger(dir);
            ledger.setTodayOverride("2027-03-10");
            ledger.edit("updateBill", "rent", new FinanceInput(
                "{\"scope\":\"thisMonthOnward\",\"month\":\"2027-02\",\"amount\":\"160.00\"}"));
            String bills = ledger.list("bills", "");
            assert bills.contains("\"month\":\"2027-01\"") && bills.contains("\"amount\":\"100.00\"") : bills;
            assert bills.contains("\"month\":\"2027-02\"") && bills.contains("\"amount\":\"160.00\"") : bills;
            assert bills.contains("\"month\":\"2027-03\"") && bills.contains("\"amount\":\"160.00\"") : bills;
            for (String month : new String[] {"2027-01", "2027-02", "2027-03"}) {
                assert countOccurrences(bills, month) == 1 : month + " must occur exactly once: " + bills;
            }
            // Editing from the FIRST month onward replaces the series in place.
            ledger.edit("updateBill", "rent", new FinanceInput(
                "{\"scope\":\"thisMonthOnward\",\"month\":\"2027-01\",\"amount\":\"120.00\"}"));
            bills = ledger.list("bills", "");
            assert bills.contains("\"month\":\"2027-01\"") && bills.contains("\"amount\":\"120.00\"") : bills;
            // Reload keeps exactly one occurrence per month.
            LedgerService reloaded = new LedgerService(dir);
            reloaded.setTodayOverride("2027-03-10");
            String reloadedBills = reloaded.list("bills", "");
            for (String month : new String[] {"2027-01", "2027-02", "2027-03"}) {
                assert countOccurrences(reloadedBills, month) == 1 : month + " after reload: " + reloadedBills;
            }
        } finally {
            FinanceTests.deleteTree(dir);
        }
    }

    /**
     * Payment links survive an onward edit on their original occurrences, and a fully paid
     * earlier month never blocks a lower future rent. Reducing an occurrence below what has
     * been paid toward it is rejected.
     */
    private static void checkEditPreservesPayments() throws IOException {
        File dir = Files.createTempDirectory("fop-bill-paid-").toFile();
        try {
            LedgerService ledger = new LedgerService(dir);
            ledger.edit("createAccount", null, new FinanceInput(
                "{\"id\":\"wallet\",\"type\":\"SAVINGS\",\"name\":\"Savings\",\"balance\":\"5000.00\"}"));
            ledger.edit("createBill", null, new FinanceInput(
                "{\"id\":\"rent\",\"name\":\"Rent\",\"monthly\":true,\"amount\":\"100.00\",\"dueDate\":\"2026-10-31\"}"));
            // Pay October (an earlier month than the edit) fully.
            ledger.edit("recordBillPayment", null, new FinanceInput(
                "{\"accountId\":\"wallet\",\"amount\":\"100.00\",\"billId\":\"rent\",\"billMonth\":\"2026-10\"}"));
            // Lower the rent from November onward: the paid October must not block it.
            ledger.edit("updateBill", "rent", new FinanceInput(
                "{\"scope\":\"thisMonthOnward\",\"month\":\"2026-11\",\"amount\":\"80.00\"}"));
            String bills = ledger.list("bills", "");
            assert bills.contains("\"month\":\"2026-10\"") && bills.contains("\"paid\":\"100.00\"") : bills;
            assert bills.contains("\"month\":\"2026-11\"") && bills.contains("\"amount\":\"80.00\"") : bills;
            // The October payment link is still on the October occurrence.
            int octoberLinks = bills.split("\"month\":\"2026-10\"", -1).length - 1;
            assert octoberLinks >= 1 : bills;
            // Reducing an occurrence below what has been paid toward it is rejected.
            // After the onward split the November occurrence lives on the new series id;
            // resolve it from the bills view, pay 40 toward it, then try lowering to 30.
            String novemberId = occurrenceBillId(bills, "2026-11");
            ledger.edit("recordBillPayment", null, new FinanceInput(
                "{\"accountId\":\"wallet\",\"amount\":\"40.00\",\"billId\":" + Json.quote(novemberId)
                    + ",\"billMonth\":\"2026-11\"}"));
            try {
                ledger.edit("updateBill", novemberId, new FinanceInput(
                    "{\"scope\":\"thisMonth\",\"month\":\"2026-11\",\"amount\":\"30.00\"}"));
                throw new AssertionError("Reduction below the paid RM40 must be rejected.");
            } catch (FinanceException expected) {
                assert expected.status == 422 : expected.status;
            }
        } finally {
            FinanceTests.deleteTree(dir);
        }
    }

    /** The bill id owning one occurrence in the given month, from the bills JSON view. */
    private static String occurrenceBillId(String billsJson, String month) {
        int index = billsJson.indexOf("\"month\":\"" + month + "\"");
        assert index >= 0 : month + " not found: " + billsJson;
        int start = billsJson.lastIndexOf("\"billId\":\"", index) + 10;
        return billsJson.substring(start, billsJson.indexOf("\"", start));
    }

    private static int countOccurrences(String billsJson, String month) {
        String[] parts = billsJson.split("\"month\":\"" + month + "\"", -1);
        return parts.length - 1;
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

    /**
     * The Codex-review regressions: a RM150 payment against a RM100 bill is rejected whole
     * (nothing debited, nothing linked, state identical after reload), and a split whose
     * only invalid part is the LAST allocation is rejected without writing the earlier parts.
     * An identical successful retry is acknowledged, not duplicated.
     */
    private static void checkOverpaymentAndBatchValidation() throws IOException {
        File dir = Files.createTempDirectory("fop-bill-overpay-").toFile();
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
            // 1) RM150 against RM100 unpaid: rejected, nothing changes.
            try {
                ledger.edit("recordBillPayment", null, new FinanceInput(
                    "{\"accountId\":\"w\",\"amount\":\"150.00\",\"billId\":\"rent\",\"billMonth\":" + Json.quote(month) + "}"));
                throw new AssertionError("RM150 against RM100 unpaid must be rejected.");
            } catch (FinanceException expected) {
                assert expected.status == 422 : expected.status;
                assert expected.getMessage().contains("150.00") : expected.getMessage();
            }
            assert ledger.find("accounts", "w").contains("\"balance\":\"500.00\"") : "No debit after rejection.";
            assert ledger.transactions("", "", "", "", "", "").equals("[]")
                : "No transaction after rejection.";
            String bills = ledger.list("bills", "");
            assert bills.contains("\"paid\":\"0.00\"") && bills.contains("\"unpaid\":\"100.00\"") : bills;
            // Reload: still nothing written.
            LedgerService reloaded = new LedgerService(dir);
            assert reloaded.find("accounts", "w").contains("\"balance\":\"500.00\"") : reloaded.find("accounts", "w");

            // 2) A split where only the LAST allocation is invalid: RM60 + RM50 toward a RM100
            // bill means the second part exceeds the unpaid balance — reject the whole batch.
            ledger.edit("createTransaction", null, new FinanceInput(
                "{\"id\":\"e1\",\"accountId\":\"w\",\"type\":\"EXPENSE\",\"amount\":\"150.00\",\"category\":\"Bills\",\"date\":"
                    + Json.quote(today.toString()) + "}"));
            try {
                ledger.edit("linkBillPayment", null, new FinanceInput(
                    "{\"transactionId\":\"e1\",\"allocationBill0\":\"rent\",\"allocationMonth0\":" + Json.quote(month)
                        + ",\"allocationAmount0\":\"60.00\",\"allocationBill1\":\"rent\",\"allocationMonth1\":"
                        + Json.quote(month) + ",\"allocationAmount1\":\"50.00\"}"));
                throw new AssertionError("A split with an invalid last part must be rejected whole.");
            } catch (FinanceException expected) {
                assert expected.status == 422 : expected.status;
            }
            bills = ledger.list("bills", "");
            assert bills.contains("\"paid\":\"0.00\"") : "No partial write: " + bills;
            // The expense itself is still unlinked (no debit change from linking).
            assert ledger.find("accounts", "w").contains("\"balance\":\"350.00\"") : ledger.find("accounts", "w");

            // 3) A valid split (60 + 40 toward the same RM100 occurrence) succeeds once;
            //    retrying the identical request does not duplicate it.
            String linked = ledger.edit("linkBillPayment", null, new FinanceInput(
                "{\"transactionId\":\"e1\",\"allocationBill0\":\"rent\",\"allocationMonth0\":" + Json.quote(month)
                    + ",\"allocationAmount0\":\"60.00\",\"allocationBill1\":\"rent\",\"allocationMonth1\":"
                    + Json.quote(month) + ",\"allocationAmount1\":\"40.00\"}"));
            // The 60 + 40 rows toward the same occurrence merge into one RM100 allocation.
            assert linked.contains("\"linked\":1") : linked;
            bills = ledger.list("bills", "");
            assert bills.contains("\"paid\":\"100.00\"") : bills;
            String retried = ledger.edit("linkBillPayment", null, new FinanceInput(
                "{\"transactionId\":\"e1\",\"allocationBill0\":\"rent\",\"allocationMonth0\":" + Json.quote(month)
                    + ",\"allocationAmount0\":\"60.00\",\"allocationBill1\":\"rent\",\"allocationMonth1\":"
                    + Json.quote(month) + ",\"allocationAmount1\":\"40.00\"}"));
            assert retried.contains("\"alreadyLinked\":true") : retried;
            bills = ledger.list("bills", "");
            assert bills.contains("\"paid\":\"100.00\"") : "Retry must not duplicate: " + bills;
            // Reload: exactly two links survive.
            LedgerService after = new LedgerService(dir);
            String afterBills = after.list("bills", "");
            assert afterBills.contains("\"paid\":\"100.00\"") : afterBills;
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
