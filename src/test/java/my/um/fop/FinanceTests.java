package my.um.fop;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Locale;
import my.um.fop.exception.BudgetLimitExceededException;
import my.um.fop.exception.CorruptedDataFileException;
import my.um.fop.exception.FinanceException;
import my.um.fop.exception.InsufficientBalanceException;
import my.um.fop.exception.InvalidTransactionAmountException;
import my.um.fop.model.Account;
import my.um.fop.model.Budget;
import my.um.fop.model.Bill;
import my.um.fop.model.Transaction;
import my.um.fop.repository.LedgerState;
import my.um.fop.repository.LedgerStore;
import my.um.fop.service.AnalyticsService;
import my.um.fop.service.BillService;
import my.um.fop.service.LedgerService;
import my.um.fop.service.StudentFinance;
import my.um.fop.util.FinanceInput;
import my.um.fop.util.Json;

/** Plain-JDK checks for polymorphic reversal, array operations, and recoverable multi-file commits. */
final class FinanceTests {
    private FinanceTests() {}

    static void run() throws IOException {
        LedgerState state = new LedgerState();
        Account coin = Account.create("STABLECOIN", "coin", "Demo", "100.00", "");
        Account wallet = Account.create("STUDENT_EWALLET", "wallet", "Demo", "0.00", "");
        state.addAccount(coin);
        state.addAccount(wallet);
        for (int i = 0; i < 5; i++) state.addAccount(Account.create("SAVINGS", "extra-" + i, "Extra", "0.00", ""));
        state.accounts.remove("extra-2");
        assert state.accounts.size() == 6 && "extra-3".equals(state.accounts.at(4).id);
        Transaction transfer = Transaction.create("TRANSFER", "t", coin, "Transfer", "10.00", "2026-11-30", "", false, wallet.id);
        transfer.applyToAccount(coin, wallet);
        assert "89.00".equals(coin.balance().toPlainString()) && "10.00".equals(wallet.balance().toPlainString());
        Transaction spent = Transaction.create("EXPENSE", "e", wallet, "Food", "3.00", "2026-11-30", "", false, "");
        spent.applyToAccount(wallet, null);
        try {
            transfer.reverseFromAccount(coin, wallet);
            throw new AssertionError("Reversal below minimum should fail.");
        } catch (InsufficientBalanceException expected) {
            assert "89.00".equals(coin.balance().toPlainString()) && "7.00".equals(wallet.balance().toPlainString());
        }
        spent.reverseFromAccount(wallet, null);
        transfer.reverseFromAccount(coin, wallet);
        assert "100.00".equals(coin.balance().toPlainString()) && "0.00".equals(wallet.balance().toPlainString());
        for (int i = 1; i <= 4; i++) {
            Transaction tx = Transaction.create("EXPENSE", "food-" + i, coin, "Food", i == 4 ? "10.00" : "1.00",
                "2026-11-30", "", false, "");
            tx.applyToAccount(coin, null);
            state.addTransaction(tx);
        }
        AnalyticsService analytics = new AnalyticsService(state);
        assert analytics.flagged(state.transactions.at(3)) && !analytics.flagged(state.transactions.at(0));
        try {
            new Budget("b", "Food", "15", "101", "2026-11");
            throw new AssertionError("Invalid threshold accepted.");
        } catch (BudgetLimitExceededException expected) {
            assert expected.status == 422;
        }
        checkRecovery(state);
        checkLoanCap();
        checkBudgetOverrides();
        checkDeferredCommit();
        checkMonthlyInterest();
        checkStatementBalances();
        checkReservedCategories();
        checkDepositAccount();
        checkFixedLocale();
        checkMonthView();
        checkSameDateEntryOrder();
        checkSafeToSpend();
        checkBudgetDailyAllowance();
        checkBudgetReview();
        checkReviewedFeedImport();
        checkNeoCampusFeatures();
    }

    private static void checkBudgetDailyAllowance() {
        LedgerState state = new LedgerState();
        state.addBill(Bill.create("rent", "Rent", false, "100", "2026-12-25"));
        LocalDate today = LocalDate.parse("2026-12-22");
        BillService bills = new BillService(state, today);
        java.math.BigDecimal cash = new java.math.BigDecimal("300");
        state.putBudget(new Budget("old", "Food", "200", "80", "2026-11"), false);
        assert "20.00".equals(Json.extractString(bills.safeToSpendAfterBillsJson(cash), "plannedDailySpend"));
        state.putBudget(new Budget("food", "Food", "50", "80", "2026-12"), false);
        state.putBudget(new Budget("bills", "Bills", "160", "80", "2026-12"), false);
        Account wallet = Account.create("STUDENT_EWALLET", "wallet", "Demo", "300", "");
        state.addAccount(wallet);
        state.addTransaction(Transaction.create("EXPENSE", "lunch", wallet, "Food", "20", "2026-12-15", "", false, ""));
        String plan = bills.safeToSpendAfterBillsJson(cash);
        assert "90.00".equals(Json.extractString(plan, "budgetRemaining")) : plan;
        assert "9.00".equals(Json.extractString(plan, "plannedDailySpend")) : plan;
        String limited = bills.safeToSpendAfterBillsJson(new java.math.BigDecimal("119.99"));
        assert "1.99".equals(Json.extractString(limited, "plannedDailySpend")) : limited;
        String shortfall = bills.safeToSpendAfterBillsJson(new java.math.BigDecimal("80"));
        assert "0.00".equals(Json.extractString(shortfall, "plannedDailySpend")) : shortfall;
    }

    private static void checkNeoCampusFeatures() throws IOException {
        File dir = Files.createTempDirectory("fop-neo-campus-").toFile();
        try {
            LedgerService ledger = new LedgerService(dir);
            LocalDate day = LocalDate.now(java.time.ZoneId.of("Asia/Kuala_Lumpur"));
            String month = YearMonth.from(day).toString();
            ledger.edit("createAccount", null, new FinanceInput(
                "{\"id\":\"savings\",\"type\":\"SAVINGS\",\"name\":\"Savings\",\"balance\":\"300.00\",\"extraField\":\"50.00\"}"));
            ledger.edit("createGoal", null, new FinanceInput(
                "{\"id\":\"laptop\",\"name\":\"Laptop\",\"accountId\":\"savings\",\"target\":\"500.00\",\"deadline\":\"2028-08-01\"}"));
            ledger.edit("contributeGoal", "laptop", new FinanceInput("{\"amount\":\"150.00\"}"));
            try {
                ledger.edit("withdraw", "savings", new FinanceInput("{\"amount\":\"100.01\"}"));
                throw new AssertionError("Tabung contributions must stay reserved.");
            } catch (InsufficientBalanceException expected) {
                assert ledger.find("accounts", "savings").contains("\"balance\":\"300.00\"");
            }
            ledger.edit("createTransaction", null, new FinanceInput(
                "{\"id\":\"salary\",\"accountId\":\"savings\",\"type\":\"INCOME\",\"amount\":\"200.00\",\"category\":\"Allowance\",\"date\":"
                    + Json.quote(day.toString()) + "}"));
            ledger.edit("createTransaction", null, new FinanceInput(
                "{\"id\":\"books\",\"accountId\":\"savings\",\"type\":\"EXPENSE\",\"amount\":\"57.50\",\"category\":\"Study\","
                    + "\"description\":\"=1+1\",\"reliefTag\":\"BOOKS\",\"date\":" + Json.quote(day.toString()) + "}"));
            LedgerService restored = new LedgerService(dir);
            assert restored.list("goals").contains("\"saved\":\"150.00\"");
            assert restored.find("transactions", "books").contains("\"reliefTag\":\"BOOKS\"");
            String analytics = restored.summary(month);
            assert analytics.contains("\"liquidSpendable\":\"242.50\"") : analytics;
            assert analytics.contains("\"needs\":{\"actual\":\"57.50\",\"actualPct\":28.75,\"targetPct\":50") : analytics;
            assert analytics.contains("\"lifestyle\":{\"tagged\":\"57.50\",\"cap\":\"2500.00\"") : analytics;
            String proposal = restored.suggestBudget("Suggest a Study budget");
            assert proposal.contains("\"kind\":\"createBudget\"") && proposal.contains("\"monthlyLimit\":\"57.50\"");
            assert "[]".equals(restored.list("budgets"));
            String csv = restored.exportTransactions("", "Study", "", "", "date", "desc", month);
            assert csv.contains("'=1+1") && !csv.contains("INCOME") : csv;
            String schedule = StudentFinance.ptptnPreview("5000.00", "60", "2026-06-30", "3000.00");
            assert schedule.contains("\"repaymentStarts\":\"2027-06-30\"") && schedule.contains("\"fee\":\"250.00\"")
                && schedule.contains("\"monthly\":\"87.50\"") && schedule.contains("\"settlement15\":\"2550.00\"") : schedule;
        } finally {
            deleteTree(dir);
        }
    }

    private static void checkSafeToSpend() {
        LedgerState state = new LedgerState();
        state.addAccount(Account.create("SAVINGS", "reserve", "Reserve", "100.00", "20.00"));
        state.addAccount(Account.create("STUDENT_EWALLET", "wallet", "Wallet", "10.99", ""));
        state.addAccount(Account.create("STABLECOIN", "coin", "Coin", "900.00", ""));
        String safe = new AnalyticsService(state).safeToSpendJson(LocalDate.parse("2026-12-25"));
        assert safe.contains("\"month\":\"2026-12\"") && safe.contains("\"asOf\":\"2026-12-25\"");
        assert safe.contains("\"liquidSpendable\":\"90.99\"") : safe;
        assert safe.contains("\"daysRemaining\":7") && safe.contains("\"dailyLimit\":\"12.99\"") : safe;
    }

    private static void checkBudgetReview() throws IOException {
        File dir = Files.createTempDirectory("fop-budget-review-").toFile();
        try {
            LedgerService ledger = new LedgerService(dir);
            account(ledger, "SAVINGS", "review-wallet", "100.00");
            ledger.edit("createBudget", null, new FinanceInput(
                "{\"id\":\"review-food\",\"category\":\"Food\",\"monthlyLimit\":\"100.00\",\"alertThresholdPct\":80,\"month\":\"2026-12\"}"));
            ledger.edit("createTransaction", null, new FinanceInput(
                "{\"type\":\"EXPENSE\",\"accountId\":\"review-wallet\",\"category\":\"Food\",\"amount\":\"25.00\",\"date\":\"2026-12-05\"}"));
            String review = ledger.budgetReview("review-food", "2026-12");
            assert review.contains("\"id\":\"review-food\"") && review.contains("\"spent\":\"25.00\"")
                && review.contains("\"remaining\":\"75.00\"") && review.contains("\"burnRatePct\":25.00");
        } finally {
            deleteTree(dir);
        }
    }

    private static void checkReviewedFeedImport() throws IOException {
        File dir = Files.createTempDirectory("fop-reviewed-feed-").toFile();
        try {
            LedgerService ledger = new LedgerService(dir);
            ledger.setTodayOverride("2026-12-05");
            account(ledger, "SAVINGS", "feed-wallet", "100.00");
            ledger.edit("createBudget", null, new FinanceInput(
                "{\"id\":\"food-cap\",\"category\":\"Food\",\"monthlyLimit\":\"12.79\",\"alertThresholdPct\":80,\"month\":\"2026-12\"}"));
            String preview = ledger.previewReviewedFeed("feed-wallet");
            String previewId = Json.extractString(preview, "previewId");
            assert Json.extractString(preview, "date").equals("2026-12-05") && preview.contains("\"batchStatus\":\"ready\"");
            assert preview.contains("\"amount\":\"120.00\"") && preview.contains("\"suggestedCategory\":\"Food\"");
            String firstRequest = reviewedFeedPayload("feed-wallet", "2026-12-05", "2026-12", previewId,
                "Allowance", "Food", "Transport");
            try {
                ledger.edit("reviewedFeedImport", null, new FinanceInput(firstRequest));
                throw new AssertionError("A reviewed expense above budget must reject the entire feed batch.");
            } catch (BudgetLimitExceededException expected) {
                assert expected.status == 422;
            }
            assert ledger.transactions("", "", "", "", "date", "desc").equals("[]");
            assert ledger.find("accounts", "feed-wallet").contains("\"balance\":\"100.00\"");

            ledger.edit("updateBudget", "food-cap", new FinanceInput(
                "{\"category\":\"Food\",\"monthlyLimit\":\"15.00\",\"alertThresholdPct\":80,\"month\":\"2026-12\"}"));
            my.um.fop.service.AssistantService assistant = new my.um.fop.service.AssistantService(dir, ledger);
            assistant.setTodayOverride("2026-12-05");
            ledger.attachAssistant(assistant);
            String imported = ledger.edit("reviewedFeedImport", null, new FinanceInput(firstRequest));
            assert imported.contains("\"imported\":3") && imported.contains("\"alreadyImported\":false");
            assert ledger.transactions("", "", "", "", "date", "desc").contains("Rapid KL LRT fare");
            assert ledger.find("accounts", "feed-wallet").contains("\"balance\":\"204.20\"");
            assert assistant.feed().contains("BUDGET_ALERT") : "Reviewed batch expenses should use normal assistant alerts.";
            String repeatedSameDay = ledger.edit("reviewedFeedImport", null, new FinanceInput(firstRequest));
            assert repeatedSameDay.contains("\"imported\":0") && repeatedSameDay.contains("\"alreadyImported\":true");

            // Simulate a process restart and midnight retry with the exact request whose success response was lost.
            LedgerService restarted = new LedgerService(dir);
            restarted.setTodayOverride("2026-12-06");
            String retryAfterRestart = restarted.edit("reviewedFeedImport", null, new FinanceInput(firstRequest));
            assert retryAfterRestart.contains("\"alreadyImported\":true") && retryAfterRestart.contains("\"imported\":0");
            assert restarted.find("accounts", "feed-wallet").contains("\"balance\":\"204.20\"");
            String nextDayPreview = restarted.previewReviewedFeed("feed-wallet");
            assert nextDayPreview.contains("\"batchStatus\":\"alreadyImported\"")
                && nextDayPreview.contains("\"importedDate\":\"2026-12-05\"");

            Transaction[] committed = restarted.transactionList("", "", "", "", "date", "asc");
            String deleteId = committed[0].id;
            restarted.edit("deleteTransaction", deleteId, null);
            try {
                restarted.edit("reviewedFeedImport", null, new FinanceInput(firstRequest));
                throw new AssertionError("A partial feed replay must not append another copy.");
            } catch (FinanceException expected) {
                assert expected.status == 409;
            }
            assert restarted.transactionList("", "", "", "", "date", "asc").length == 2;

            File staleDir = Files.createTempDirectory("fop-stale-feed-").toFile();
            try {
                LedgerService stale = new LedgerService(staleDir);
                stale.setTodayOverride("2026-12-05");
                account(stale, "STUDENT_EWALLET", "stale-wallet", "20.00");
                String stalePreview = stale.previewReviewedFeed("stale-wallet");
                stale.setTodayOverride("2026-12-06");
                try {
                    stale.edit("reviewedFeedImport", null, new FinanceInput(reviewedFeedPayload("stale-wallet",
                        "2026-12-05", "2026-12", Json.extractString(stalePreview, "previewId"),
                        "Allowance", "Food", "Transport")));
                    throw new AssertionError("A fresh batch cannot import a prior-day preview.");
                } catch (FinanceException expected) {
                    assert expected.status == 409 && expected.getMessage().contains("Refresh it");
                }
                assert stale.transactions("", "", "", "", "date", "desc").equals("[]");
                assert stale.find("accounts", "stale-wallet").contains("\"balance\":\"20.00\"");
            } finally {
                deleteTree(staleDir);
            }
        } finally {
            deleteTree(dir);
        }
    }

    private static String reviewedFeedPayload(String accountId, String date, String month, String previewId,
        String category0, String category1, String category2) {
        return "{\"accountId\":\"" + accountId + "\",\"reviewDate\":\"" + date + "\",\"reviewMonth\":\"" + month
            + "\",\"previewId\":\"" + previewId + "\",\"category0\":\"" + category0
            + "\",\"category1\":\"" + category1 + "\",\"category2\":\"" + category2 + "\"}";
    }

    private static void checkSameDateEntryOrder() throws IOException {
        File dir = Files.createTempDirectory("fop-entry-order-").toFile();
        try {
            LedgerService ledger = new LedgerService(dir);
            account(ledger, "STUDENT_EWALLET", "wallet", "100.00");
            String[] ids = {"ordA", "ordB", "ordC"};
            for (String id : ids) {
                ledger.edit("createTransaction", null, new FinanceInput(
                    "{\"id\":\"" + id + "\",\"type\":\"EXPENSE\",\"accountId\":\"wallet\",\"category\":\"Food\",\"amount\":\"1.00\",\"date\":\"2026-12-03\"}"));
            }
            String desc = ledger.transactions("", "", "", "", "date", "desc");
            int a = desc.indexOf("ordA");
            int b = desc.indexOf("ordB");
            int c = desc.indexOf("ordC");
            assert a >= 0 && b >= 0 && c >= 0 && c < b && b < a : "Same-date entries must list newest-entered first when descending.";
            String asc = ledger.transactions("", "", "", "", "date", "asc");
            a = asc.indexOf("ordA");
            b = asc.indexOf("ordB");
            c = asc.indexOf("ordC");
            assert a >= 0 && b >= 0 && c >= 0 && a < b && b < c : "Same-date entries must list oldest-entered first when ascending.";
        } finally {
            deleteTree(dir);
        }
    }

    private static void checkMonthView() throws IOException {
        File dir = Files.createTempDirectory("fop-month-view-").toFile();
        try {
            LedgerService ledger = new LedgerService(dir);
            account(ledger, "STUDENT_EWALLET", "wallet", "100.00");
            ledger.edit("createBudget", null, new FinanceInput(
                "{\"id\":\"b\",\"category\":\"Food\",\"monthlyLimit\":\"50.00\",\"alertThresholdPct\":80,\"month\":\"2026-12\"}"));
            ledger.edit("createTransaction", null, new FinanceInput(
                "{\"id\":\"lunch\",\"type\":\"EXPENSE\",\"accountId\":\"wallet\",\"category\":\"Food\",\"amount\":\"12.50\",\"date\":\"2026-12-03\",\"description\":\"Nasi lemak\"}"));
            ledger.edit("createTransaction", null, new FinanceInput(
                "{\"id\":\"older\",\"type\":\"EXPENSE\",\"accountId\":\"wallet\",\"category\":\"Food\",\"amount\":\"5.00\",\"date\":\"2026-11-03\"}"));
            String december = ledger.transactions("", "", "", "", "date", "desc", "2026-12");
            assert december.contains("lunch") && !december.contains("older");
            assert ledger.transactions("", "", "", "", "date", "desc").contains("older");
            String summary = ledger.summary("2026-12");
            assert summary.contains("\"spent\":\"12.50\"") && summary.contains("\"burnRatePct\":25.00");
            assert summary.contains("\"netWorth\":\"82.50\"");
            assert ledger.summary("2026-10").contains("\"spent\":\"0.00\"");
            assert ledger.transactions("", "", "", "", "date", "desc", "2026-10").equals("[]");
            ledger.reload();
            assert ledger.summary("2026-12").equals(summary);
            try {
                ledger.summary("2026-13");
                throw new AssertionError("Invalid month accepted.");
            } catch (java.time.DateTimeException expected) {
                assert expected.getMessage() != null;
            }
        } finally {
            deleteTree(dir);
        }
    }

    static void deleteTree(File dir) throws IOException {
        File[] files = dir.listFiles();
        if (files != null) for (File f : files) {
            if (f.isDirectory()) deleteTree(f);
            else Files.delete(f.toPath());
        }
        Files.delete(dir.toPath());
    }

    private static void account(LedgerService ledger, String type, String id, String balance) throws IOException {
        ledger.edit("createAccount", null, new FinanceInput(
            "{\"type\":\"" + type + "\",\"id\":\"" + id + "\",\"name\":\"Demo\",\"balance\":\"" + balance + "\",\"extraField\":\"\"}"));
    }

    private static void checkMonthlyInterest() throws IOException {
        File dir = Files.createTempDirectory("fop-finance-interest-").toFile();
        try {
            LedgerService ledger = new LedgerService(dir);
            account(ledger, "SAVINGS", "s", "1200.00");
            account(ledger, "STUDENT_EWALLET", "w", "100.00");
            account(ledger, "SAVINGS", "z", "0.00");
            String first = ledger.edit("monthlyInterest", null, new FinanceInput("{\"month\":\"2026-10\"}"));
            assert first.contains("\"credited\":1") && first.contains("\"amount\":\"2.50\"") && first.contains("2026-10-31");
            assert ledger.find("accounts", "s").contains("1202.50");
            assert ledger.edit("monthlyInterest", null, new FinanceInput("{\"month\":\"2026-10\"}")).contains("\"credited\":0");
            try {
                ledger.edit("monthlyInterest", null, new FinanceInput("{\"month\":\"2026-13\"}"));
                throw new AssertionError("A bad month must be rejected.");
            } catch (IllegalArgumentException expected) {
                assert expected.getMessage().contains("YYYY-MM");
            }
            try {
                ledger.edit("monthlyInterest", null, new FinanceInput(
                    "{\"month\":\"" + YearMonth.now().plusMonths(1) + "\"}"));
                throw new AssertionError("A future month must be rejected.");
            } catch (IllegalArgumentException expected) {
                assert expected.getMessage().contains("future");
            }
            account(ledger, "SAVINGS", "p", "1200.00");
            ledger.edit("createTransaction", null, new FinanceInput(
                "{\"id\":\"INT-p-2026-09\",\"type\":\"EXPENSE\",\"accountId\":\"p\",\"category\":\"Food\",\"amount\":\"1.00\",\"date\":\"2026-09-05\",\"allowOverBudget\":true}"));
            try {
                ledger.edit("monthlyInterest", null, new FinanceInput("{\"month\":\"2026-09\"}"));
                throw new AssertionError("A clashing interest ID must be rejected.");
            } catch (FinanceException expected) {
                assert expected.status == 409;
            }
        } finally {
            deleteTree(dir);
        }
    }

    private static void checkStatementBalances() throws IOException {
        File dir = Files.createTempDirectory("fop-finance-statement-").toFile();
        try {
            LedgerService ledger = new LedgerService(dir);
            account(ledger, "SAVINGS", "a", "100.00");
            ledger.edit("createTransaction", null, new FinanceInput(
                "{\"type\":\"INCOME\",\"accountId\":\"a\",\"category\":\"Allowance\",\"amount\":\"50.00\",\"date\":\"2026-10-10\"}"));
            ledger.edit("createTransaction", null, new FinanceInput(
                "{\"type\":\"EXPENSE\",\"accountId\":\"a\",\"category\":\"Food\",\"amount\":\"20.00\",\"date\":\"2026-11-05\",\"allowOverBudget\":true}"));
            String statement = ledger.statement("a", "2026-10");
            assert statement.contains("\"openingBalance\":\"100.00\"") && statement.contains("\"closingBalance\":\"150.00\"")
                && statement.contains("\"currentBalance\":\"130.00\"");
            File report = new File(Json.extractTopLevelString(statement, "reportFile"));
            assert Files.readString(report.toPath(), StandardCharsets.UTF_8)
                .equals(Json.extractTopLevelString(statement, "reportText")) : "Download text differs from saved statement";
        } finally {
            deleteTree(dir);
        }
    }

    private static void checkReservedCategories() throws IOException {
        File dir = Files.createTempDirectory("fop-finance-reserved-").toFile();
        try {
            LedgerService ledger = new LedgerService(dir);
            account(ledger, "SAVINGS", "a", "100.00");
            try {
                ledger.edit("createTransaction", null, new FinanceInput(
                    "{\"type\":\"INCOME\",\"accountId\":\"a\",\"category\":\"loan disbursement\",\"amount\":\"50.00\",\"date\":\"2026-10-10\"}"));
                throw new AssertionError("A reserved category must be rejected.");
            } catch (IllegalArgumentException expected) {
                assert expected.getMessage().contains("reserved");
            }
        } finally {
            deleteTree(dir);
        }
    }

    private static void checkDepositAccount() throws IOException {
        File dir = Files.createTempDirectory("fop-finance-deposit-").toFile();
        try {
            LedgerService ledger = new LedgerService(dir);
            account(ledger, "SAVINGS", "a", "100.00");
            account(ledger, "SAVINGS", "b", "100.00");
            try {
                ledger.edit("deposit", "a", new FinanceInput("{\"accountId\":\"b\",\"amount\":\"5.00\"}"));
                throw new AssertionError("A body account that differs from the URL must be rejected.");
            } catch (IllegalArgumentException expected) {
                assert ledger.find("accounts", "b").contains("100.00");
            }
            ledger.edit("deposit", "a", new FinanceInput("{\"accountId\":\"a\",\"amount\":\"5.00\"}"));
            ledger.edit("deposit", "a", new FinanceInput("{\"amount\":\"5.00\"}"));
            assert ledger.find("accounts", "a").contains("110.00") && ledger.find("accounts", "b").contains("100.00");
        } finally {
            deleteTree(dir);
        }
    }

    private static void checkFixedLocale() throws IOException {
        File dir = Files.createTempDirectory("fop-finance-locale-").toFile();
        Locale previous = Locale.getDefault();
        try {
            LedgerService ledger = new LedgerService(dir);
            account(ledger, "SAVINGS", "a", "100.00");
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            String paid = ledger.edit("payBill", null, new FinanceInput(
                "{\"accountId\":\"a\",\"biller\":\"air_selangor\",\"billAccountNo\":\"123456\",\"amount\":\"10.00\",\"date\":\"2026-11-15\",\"allowOverBudget\":true}"));
            assert paid.contains("AIR_SELANGOR");
        } finally {
            Locale.setDefault(previous);
            deleteTree(dir);
        }
    }

    private static void checkLoanCap() throws IOException {
        File dir = Files.createTempDirectory("fop-finance-loan-cap-").toFile();
        try {
            LedgerService ledger = new LedgerService(dir);
            ledger.edit("createAccount", null, new FinanceInput(
                "{\"type\":\"STUDENT_EWALLET\",\"id\":\"w1\",\"name\":\"Demo\",\"balance\":\"1100.00\",\"extraField\":\"\"}"));
            ledger.edit("createAccount", null, new FinanceInput(
                "{\"type\":\"STUDENT_EWALLET\",\"id\":\"w2\",\"name\":\"Demo\",\"balance\":\"1000.00\",\"extraField\":\"\"}"));
            try {
                ledger.edit("applyLoan", null, new FinanceInput(
                    "{\"id\":\"loan-over\",\"accountId\":\"w1\",\"loanType\":\"STUDY\",\"principal\":\"500.00\",\"termMonths\":\"12\"}"));
                throw new AssertionError("A loan beyond the wallet maximum must be rejected.");
            } catch (InvalidTransactionAmountException expected) {
                assert "[]".equals(ledger.list("loans"));
            }
            String applied = ledger.edit("applyLoan", null, new FinanceInput(
                "{\"id\":\"loan-ok\",\"accountId\":\"w2\",\"loanType\":\"STUDY\",\"principal\":\"500.00\",\"termMonths\":\"12\"}"));
            assert applied.contains("loan-ok") && ledger.list("loans").contains("loan-ok");

            // Pending loans on one account count together toward its maximum.
            ledger.edit("createAccount", null, new FinanceInput(
                "{\"type\":\"STUDENT_EWALLET\",\"id\":\"w3\",\"name\":\"Demo\",\"balance\":\"900.00\",\"extraField\":\"\"}"));
            ledger.edit("applyLoan", null, new FinanceInput(
                "{\"id\":\"loan-w3a\",\"accountId\":\"w3\",\"loanType\":\"STUDY\",\"principal\":\"500.00\",\"termMonths\":\"12\"}"));
            try {
                ledger.edit("applyLoan", null, new FinanceInput(
                    "{\"id\":\"loan-w3b\",\"accountId\":\"w3\",\"loanType\":\"STUDY\",\"principal\":\"500.00\",\"termMonths\":\"12\"}"));
                throw new AssertionError("Pending loans together beyond the wallet maximum must be rejected.");
            } catch (InvalidTransactionAmountException expected) {
                assert !ledger.list("loans").contains("loan-w3b");
            }
        } finally {
            deleteTree(dir);
        }
    }

    private static void checkDeferredCommit() throws IOException {
        File dir = Files.createTempDirectory("fop-finance-deferred-").toFile();
        File format = new File(dir, ".finance-v2");
        try {
            LedgerService ledger = new LedgerService(dir);
            ledger.edit("createAccount", null, new FinanceInput(
                "{\"type\":\"SAVINGS\",\"id\":\"s1\",\"name\":\"Demo\",\"balance\":\"10.00\",\"extraField\":\"\"}"));
            // A directory in place of the format marker lets staging succeed but makes finishing the commit fail.
            Files.delete(format.toPath());
            Files.createDirectory(format.toPath());
            String created = ledger.edit("createAccount", null, new FinanceInput(
                "{\"type\":\"SAVINGS\",\"id\":\"s2\",\"name\":\"Demo\",\"balance\":\"20.00\",\"extraField\":\"\"}"));
            assert created.contains("s2");
            assert ledger.status().contains("Commit recorded");
            Files.delete(format.toPath());
            assert ledger.list("accounts").contains("s2");
            assert !ledger.status().contains("Commit recorded");
        } finally {
            deleteTree(dir);
        }
    }

    private static void checkBudgetOverrides() throws IOException {
        File dir = Files.createTempDirectory("fop-finance-override-").toFile();
        try {
            LedgerService ledger = new LedgerService(dir);
            ledger.edit("createAccount", null, new FinanceInput(
                "{\"type\":\"SAVINGS\",\"id\":\"s1\",\"name\":\"Demo\",\"balance\":\"500.00\",\"extraField\":\"\"}"));
            ledger.edit("createBudget", null, new FinanceInput(
                "{\"id\":\"b-bills\",\"category\":\"Bills\",\"monthlyLimit\":\"50.00\",\"alertThresholdPct\":\"80\",\"month\":\"2026-11\"}"));
            String bill = "{\"accountId\":\"s1\",\"biller\":\"TNB\",\"billAccountNo\":\"123456\",\"amount\":\"80.00\",\"date\":\"2026-11-15\"";
            try {
                ledger.edit("payBill", null, new FinanceInput(bill + "}"));
                throw new AssertionError("A bill over the budget must be rejected without an override.");
            } catch (BudgetLimitExceededException expected) {
                assert expected.status == 422;
            }
            assert ledger.edit("payBill", null, new FinanceInput(bill + ",\"allowOverBudget\":true}")).contains("TNB");

            // Repayments are never budget-checked, even when the current month's repayment budget is tiny.
            ledger.edit("createBudget", null, new FinanceInput(
                "{\"id\":\"b-loan\",\"category\":\"Loan Repayment\",\"monthlyLimit\":\"1.00\",\"alertThresholdPct\":\"80\",\"month\":\""
                    + YearMonth.now() + "\"}"));
            ledger.edit("applyLoan", null, new FinanceInput(
                "{\"id\":\"loan-p\",\"accountId\":\"s1\",\"loanType\":\"PERSONAL\",\"principal\":\"500.00\",\"termMonths\":\"12\"}"));
            ledger.edit("approveLoan", "loan-p", new FinanceInput("{}"));
            assert ledger.edit("payLoan", "loan-p", new FinanceInput("{\"amount\":\"10.00\"}")).contains("loan-p");
        } finally {
            deleteTree(dir);
        }
    }

    private static void checkRecovery(LedgerState state) throws IOException {
        File dir = Files.createTempDirectory("fop-finance-store-").toFile();
        LedgerStore store = new LedgerStore(dir);
        File accounts = new File(dir, "accounts.txt");
        File budgets = new File(dir, "budgets.txt");
        try {
            assert store.load().accounts.size() == 0;
            for (String name : new String[] {"accounts.txt", "transactions.txt", "budgets.txt"}) {
                Files.createFile(new File(dir, name + ".tmp").toPath());
            }
            Files.createFile(new File(dir, ".finance-pending").toPath());
            assert store.load().accounts.size() == 0;
            assert !store.needsRecovery() && !new File(dir, ".finance-v2").exists();
            store.save(state);
            // Simulate process termination after the other two staged files were already published.
            Files.move(accounts.toPath(), new File(dir, "accounts.txt.tmp").toPath());
            Files.writeString(accounts.toPath(), "STUDENT_EWALLET|stale|Old|0.00|\n", StandardCharsets.UTF_8);
            Files.createFile(new File(dir, ".finance-pending").toPath());
            LedgerState recovered = new LedgerStore(dir).load();
            assert recovered.accounts.size() == 6 && recovered.transactions.size() == 4;
            assert "83.00".equals(recovered.accounts.require("coin").balance().toPlainString());
            assert !store.needsRecovery();

            // A staging failure before the commit marker must preserve the previous account snapshot.
            Files.delete(budgets.toPath());
            Files.createDirectory(budgets.toPath());
            recovered.accounts.remove("extra-0");
            try {
                store.save(recovered);
                throw new AssertionError("Expected a failed save.");
            } catch (IOException expected) {
                assert store.status(state, null).contains("Expected a data file");
                assert !store.needsRecovery();
            }
            Files.delete(budgets.toPath());
            try {
                new LedgerStore(dir).load();
                throw new AssertionError("A new JVM must reject an incomplete ledger.");
            } catch (CorruptedDataFileException expected) {
                assert expected.getMessage().contains("budgets.txt");
            }
            Files.createFile(budgets.toPath());
            assert store.load().accounts.size() == 6;

            LedgerService ledger = new LedgerService(dir);
            Files.delete(budgets.toPath());
            Files.createDirectory(budgets.toPath());
            try {
                ledger.reload();
                throw new AssertionError("A directory cannot be read as a budget table.");
            } catch (IOException expected) {
                assert ledger.status().contains("\"accounts\":6");
            }
            Files.delete(budgets.toPath());
            Files.createFile(budgets.toPath());
            try {
                ledger.edit("deleteAccount", "extra-0", null);
                throw new AssertionError("A failed reload must block edits until a successful reload.");
            } catch (IOException expected) {
                assert ledger.status().contains("\"accounts\":6");
            }
            ledger.reload();
            assert ledger.edit("deleteAccount", "extra-0", null).contains("extra-0");
            Files.delete(accounts.toPath());
            Files.delete(budgets.toPath());
            Files.delete(new File(dir, "transactions.txt").toPath());
            try {
                ledger.reload();
                throw new AssertionError("An established ledger must reject disappearance of all tables.");
            } catch (CorruptedDataFileException expected) {
                assert ledger.status().contains("\"accounts\":5");
            }
        } finally {
            File[] files = dir.listFiles();
            if (files != null) for (File f : files) Files.delete(f.toPath());
            Files.delete(dir.toPath());
        }
    }
}
