package my.um.fop;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.YearMonth;
import java.time.LocalDate;
import java.time.ZoneId;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import my.um.fop.exception.BudgetLimitExceededException;
import my.um.fop.exception.CorruptedDataFileException;
import my.um.fop.exception.EntityNotFoundException;
import my.um.fop.exception.FinanceException;
import my.um.fop.exception.InsufficientBalanceException;
import my.um.fop.exception.InvalidTransactionAmountException;
import my.um.fop.model.Account;
import my.um.fop.model.Budget;
import my.um.fop.model.Transaction;
import my.um.fop.repository.LedgerState;
import my.um.fop.repository.LedgerStore;
import my.um.fop.service.AnalyticsService;
import my.um.fop.service.LedgerService;
import my.um.fop.util.FinanceInput;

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
        checkDuitNowRecipients();
        checkMonthView();
        checkSameDateEntryOrder();
        checkScheduledBills();
        checkPaidBillEdits();
        checkSavedBills();
        checkSavedBillStoreUpgrade();
        checkProviderLinks();
        checkRecurringBudgets();
        checkSeededTngLink();
    }

    private static void checkScheduledBills() throws IOException {
        File dir = Files.createTempDirectory("fop-bill-schedules-").toFile();
        try {
            LedgerService ledger = new LedgerService(dir);
            account(ledger, "STUDENT_EWALLET", "wallet", "100.00");
            LocalDate today = LocalDate.now(ZoneId.of("Asia/Kuala_Lumpur"));
            YearMonth month = YearMonth.from(today);
            String dueDate = month.atEndOfMonth().toString();
            FinanceInput schedule = new FinanceInput("{\"name\":\"Internet\",\"amount\":\"40.00\",\"recurrence\":\"MONTHLY\",\"dueDate\":\"" + dueDate + "\"}");
            String billId = new FinanceInput(ledger.edit("createBill", null, schedule)).get("id");
            assert ledger.list("bills").contains("\"unpaidTotal\":\"40.00\"");
            assert ledger.list("bills").contains(month.plusMonths(1).atDay(Math.min(month.lengthOfMonth(),
                month.plusMonths(1).lengthOfMonth())).toString());
            BigDecimal days = BigDecimal.valueOf(month.lengthOfMonth() - today.getDayOfMonth() + 1);
            String daily = new BigDecimal("60").divide(days, 2, RoundingMode.DOWN).toPlainString();
            assert ledger.summary("").contains("\"safeToSpendPerDay\":\"" + daily + "\"");

            String paymentFields = "\"accountId\":\"wallet\",\"biller\":\"UNIFI\",\"billAccountNo\":\"1000234567\","
                + "\"scheduledBillId\":\"" + billId + "\",\"scheduledDueDate\":\"" + dueDate + "\"";
            String partial = ledger.edit("payBill", null, new FinanceInput("{\"id\":\"partial\",\"amount\":\"15.00\"," + paymentFields + "}"));
            assert partial.contains("\"extraField\":\"Internet\"");
            ledger = new LedgerService(dir);
            assert ledger.list("bills").contains("\"unpaidTotal\":\"25.00\"");
            assert ledger.summary("").contains("\"safeToSpendPerDay\":\"" + daily + "\"");
            String[] blockedEdits = {
                "{\"name\":\"Internet\",\"amount\":\"50.00\",\"recurrence\":\"MONTHLY\",\"dueDate\":\"" + dueDate + "\"}",
                "{\"name\":\"Internet\",\"amount\":\"40.00\",\"recurrence\":\"ONCE\",\"dueDate\":\"" + dueDate + "\"}",
                "{\"name\":\"Internet\",\"amount\":\"40.00\",\"recurrence\":\"MONTHLY\",\"dueDate\":\""
                    + month.plusMonths(1).atEndOfMonth() + "\"}",
            };
            for (String edit : blockedEdits) {
                try {
                    ledger.edit("updateBill", billId, new FinanceInput(edit));
                    throw new AssertionError("A bill with payments must reject schedule changes: " + edit);
                } catch (FinanceException expected) {
                    assert expected.status == 409;
                }
                assert ledger.list("bills").contains("\"unpaidTotal\":\"25.00\"");
            }
            ledger.edit("updateBill", billId, new FinanceInput(
                "{\"name\":\"Fibre\",\"amount\":\"40.0\",\"recurrence\":\"MONTHLY\",\"dueDate\":\"" + dueDate + "\"}"));
            ledger = new LedgerService(dir);
            assert ledger.list("bills").contains("\"name\":\"Fibre\"");
            assert ledger.list("bills").contains("\"amount\":\"40.00\"");
            assert ledger.list("bills").contains("\"unpaidTotal\":\"25.00\"");
            try {
                ledger.edit("payBill", null, new FinanceInput("{\"amount\":\"26.00\"," + paymentFields + "}"));
                throw new AssertionError("A scheduled bill must reject payments above its outstanding amount.");
            } catch (FinanceException expected) {
                assert expected.status == 409;
            }
            assert ledger.find("accounts", "wallet").contains("\"balance\":\"85.00\"");
            ledger.edit("deleteTransaction", "partial", null);
            assert ledger.list("bills").contains("\"unpaidTotal\":\"40.00\"");
            ledger.edit("updateBill", billId, new FinanceInput(
                "{\"name\":\"Fibre\",\"amount\":\"50.00\",\"recurrence\":\"MONTHLY\",\"dueDate\":\"" + dueDate + "\"}"));
            assert ledger.list("bills").contains("\"unpaidTotal\":\"50.00\"");
            ledger.edit("deleteBill", billId, null);
            assert new LedgerService(dir).list("bills").contains("\"bills\":[]");
        } finally {
            deleteTree(dir);
        }
    }

    private static void checkPaidBillEdits() throws IOException {
        File dir = Files.createTempDirectory("fop-paid-bill-edits-").toFile();
        try {
            LedgerService ledger = new LedgerService(dir);
            account(ledger, "STUDENT_EWALLET", "wallet", "1000.00");
            LocalDate today = LocalDate.now(ZoneId.of("Asia/Kuala_Lumpur"));
            YearMonth first = YearMonth.from(today).minusMonths(2);
            LocalDate due = first.atDay(Math.min(31, first.lengthOfMonth()));
            YearMonth last = YearMonth.from(today).plusMonths(6);
            String id = new FinanceInput(ledger.edit("createBill", null, new FinanceInput(
                "{\"name\":\"Rent\",\"amount\":\"100.00\",\"recurrence\":\"MONTHLY\",\"dueDate\":\"" + today + "\"}"))).get("id");
            File billFile = new File(dir, "bills.txt");
            Files.write(billFile.toPath(), ("BILL|" + id + "|Rent|true|100.00|" + due + "|31|" + last + "\n")
                .getBytes(StandardCharsets.UTF_8));
            ledger = new LedgerService(dir);
            ledger.edit("payBill", null, new FinanceInput("{\"accountId\":\"wallet\",\"amount\":\"100.00\","
                + "\"allowOverBudget\":true,\"scheduledBillId\":\"" + id + "\",\"scheduledDueDate\":\"" + due + "\"}"));
            String before = ledger.list("bills");
            String total = before.substring(before.indexOf("\"unpaidTotal\""));
            assert total.equals("\"unpaidTotal\":\"200.00\"}") : total;
            String[] blocked = {
                "{\"name\":\"Rent\",\"amount\":\"120.00\",\"recurrence\":\"MONTHLY\",\"dueDate\":\"" + due + "\"}",
                "{\"name\":\"Rent\",\"amount\":\"100.00\",\"recurrence\":\"MONTHLY\",\"dueDate\":\""
                    + first.plusMonths(1).atDay(15) + "\"}",
                "{\"name\":\"Rent\",\"amount\":\"100.00\",\"recurrence\":\"ONCE\",\"dueDate\":\"" + due + "\"}",
            };
            for (String edit : blocked) {
                try {
                    ledger.edit("updateBill", id, new FinanceInput(edit));
                    throw new AssertionError("A paid bill must reject schedule changes: " + edit);
                } catch (FinanceException expected) {
                    assert expected.status == 409;
                }
                String after = ledger.list("bills");
                assert after.substring(after.indexOf("\"unpaidTotal\"")).equals(total);
            }
            ledger.edit("updateBill", id, new FinanceInput(
                "{\"name\":\"Room rent\",\"amount\":\"100\",\"recurrence\":\"MONTHLY\",\"dueDate\":\"" + due + "\"}"));
            ledger = new LedgerService(dir);
            String renamed = ledger.list("bills");
            assert renamed.contains("\"name\":\"Room rent\"");
            assert renamed.contains("\"scheduledDay\":31");
            assert renamed.contains("\"lastMonth\":\"" + last + "\"");
            assert renamed.contains("\"amount\":\"100.00\"");
            assert renamed.substring(renamed.indexOf("\"unpaidTotal\"")).equals(total);
        } finally {
            deleteTree(dir);
        }
    }

    private static void checkSavedBills() throws IOException {
        File dir = Files.createTempDirectory("fop-saved-bills-").toFile();
        try {
            try {
                my.um.fop.service.BillerDirectory.validateAccount("TNB", "22001234567");
                throw new AssertionError("An 11-digit TNB account must be rejected.");
            } catch (IllegalArgumentException expected) { }
            assert "220012345678".equals(my.um.fop.service.BillerDirectory.validateAccount("TNB", "220012345678"));
            assert "0123456789".equals(my.um.fop.service.BillerDirectory.validateAccount("MAXIS", "012-345 6789"));
            try {
                my.um.fop.service.BillerDirectory.validateAccount("MAXIS", "12345");
                throw new AssertionError("A short Maxis number must be rejected.");
            } catch (IllegalArgumentException expected) { }
            assert "CELCOMDIGI".equals(my.um.fop.service.BillerDirectory.code("celcom"));
            assert "CELCOMDIGI".equals(my.um.fop.service.BillerDirectory.code("DIGI"));
            try {
                my.um.fop.service.BillerDirectory.code("NOPE");
                throw new AssertionError("An unknown biller must be rejected.");
            } catch (IllegalArgumentException expected) { }
            LedgerService ledger = new LedgerService(dir);
            account(ledger, "STUDENT_EWALLET", "wallet", "100.00");
            String saved = ledger.edit("addSavedBill", null, new FinanceInput(
                "{\"id\":\"sb1\",\"biller\":\"TNB\",\"accountNo\":\"220012345678\",\"nickname\":\"Home\"}"));
            assert saved.contains("\"nickname\":\"Home\"");
            String paid = ledger.edit("payBill", null, new FinanceInput(
                "{\"accountId\":\"wallet\",\"savedBillId\":\"sb1\",\"amount\":\"5.00\",\"date\":\"2026-11-15\",\"allowOverBudget\":true}"));
            assert paid.contains("TNB · 220012345678");
            try {
                ledger.edit("addSavedBill", null, new FinanceInput(
                    "{\"biller\":\"TNB\",\"accountNo\":\"220012345678\",\"nickname\":\"Office\"}"));
                throw new AssertionError("A duplicate biller and account must be rejected.");
            } catch (FinanceException expected) {
                assert expected.status == 409;
            }
            try {
                ledger.edit("addSavedBill", null, new FinanceInput(
                    "{\"biller\":\"ASTRO\",\"accountNo\":\"0812345678\",\"nickname\":\"a|b\"}"));
                throw new AssertionError("A nickname containing a pipe must be rejected.");
            } catch (IllegalArgumentException expected) { }
            try {
                ledger.edit("addSavedBill", null, new FinanceInput(
                    "{\"biller\":\"ASTRO\",\"accountNo\":\"0812345678\",\"nickname\":\"a\\u0000b\"}"));
                throw new AssertionError("A nickname containing a NUL must be rejected.");
            } catch (IllegalArgumentException expected) { }
            try {
                ledger.edit("addSavedBill", null, new FinanceInput(
                    "{\"biller\":\"ASTRO\",\"accountNo\":\"0812345678\",\"nickname\":\"a\\ud800b\"}"));
                throw new AssertionError("A nickname containing a lone surrogate must be rejected.");
            } catch (IllegalArgumentException expected) { }
            String nick41 = "";
            for (int i = 0; i < 41; i++) nick41 += "x";
            try {
                ledger.edit("addSavedBill", null, new FinanceInput(
                    "{\"biller\":\"ASTRO\",\"accountNo\":\"0812345678\",\"nickname\":\"" + nick41 + "\"}"));
                throw new AssertionError("A 41-character nickname must be rejected.");
            } catch (IllegalArgumentException expected) { }
            String maxis = ledger.edit("addSavedBill", null, new FinanceInput(
                "{\"id\":\"sb2\",\"biller\":\"MAXIS\",\"accountNo\":\"+60 12-345 6789\"}"));
            assert maxis.contains("MAXIS");
            try {
                ledger.edit("addSavedBill", null, new FinanceInput(
                    "{\"id\":\"sb3\",\"biller\":\"MAXIS\",\"accountNo\":\"0123456789\"}"));
                throw new AssertionError("A duplicate Maxis account must be rejected.");
            } catch (FinanceException expected) {
                assert expected.status == 409;
            }
            String reloaded = new LedgerService(dir).list("savedBills");
            assert reloaded.contains("sb1") && reloaded.contains("Home");
            ledger = new LedgerService(dir);
            ledger.edit("deleteSavedBill", "sb1", null);
            assert !new LedgerService(dir).list("savedBills").contains("sb1");
        } finally {
            deleteTree(dir);
        }
    }

    private static void expectCorruptSavedBills(File dir, String content) throws IOException {
        Files.writeString(new File(dir, "savedbills.txt").toPath(), content, StandardCharsets.UTF_8);
        try {
            new LedgerService(dir).list("savedBills");
            throw new AssertionError("A corrupt saved bill line must be rejected.");
        } catch (CorruptedDataFileException expected) {
            assert expected.getMessage().contains("savedbills.txt");
        }
    }

    private static void checkSavedBillStoreUpgrade() throws IOException {
        File dir = Files.createTempDirectory("fop-saved-bill-upgrade-").toFile();
        try {
            Files.writeString(new File(dir, ".finance-v2").toPath(), "", StandardCharsets.UTF_8);
            Files.writeString(new File(dir, ".finance-bills").toPath(), "", StandardCharsets.UTF_8);
            Files.writeString(new File(dir, "accounts.txt").toPath(), "STUDENT_EWALLET|w|Wallet|100.00|\n", StandardCharsets.UTF_8);
            Files.writeString(new File(dir, "transactions.txt").toPath(), "", StandardCharsets.UTF_8);
            Files.writeString(new File(dir, "budgets.txt").toPath(), "", StandardCharsets.UTF_8);
            Files.writeString(new File(dir, "loans.txt").toPath(), "", StandardCharsets.UTF_8);
            Files.writeString(new File(dir, "payees.txt").toPath(), "", StandardCharsets.UTF_8);
            Files.writeString(new File(dir, "bills.txt").toPath(), "", StandardCharsets.UTF_8);
            Files.writeString(new File(dir, "payments.txt").toPath(), "", StandardCharsets.UTF_8);
            assert !new File(dir, "savedbills.txt").exists();
            LedgerService ledger = new LedgerService(dir);
            assert "[]".equals(ledger.list("savedBills"));
            ledger.edit("addSavedBill", null, new FinanceInput("{\"biller\":\"ASTRO\",\"accountNo\":\"0812345678\"}"));
            assert new File(dir, "savedbills.txt").isFile();
            assert new File(dir, ".finance-savedbills").isFile();
            assert new LedgerService(dir).list("savedBills").contains("0812345678");
            Files.writeString(new File(dir, "savedbills.txt").toPath(), "SAVEDBILL|x|TNB|123|\n", StandardCharsets.UTF_8);
            try {
                new LedgerService(dir).list("savedBills");
                throw new AssertionError("A corrupt saved bill line must be rejected.");
            } catch (CorruptedDataFileException expected) {
                assert expected.getMessage().contains("savedbills.txt");
            }
            expectCorruptSavedBills(dir, "PAYEE|x|TNB|220012345678|\n");
            expectCorruptSavedBills(dir, "SAVEDBILL|x|TNB|220012345678\n");
            expectCorruptSavedBills(dir, "SAVEDBILL|x|NOPE|220012345678|\n");
            expectCorruptSavedBills(dir, "SAVEDBILL|x|TNB|220012345678|\nSAVEDBILL|x|ASTRO|0812345678|\n");
        } finally {
            deleteTree(dir);
        }
    }

    private static void checkProviderLinks() throws IOException {
        File dir = Files.createTempDirectory("fop-provider-links-").toFile();
        try {
            LedgerService ledger = new LedgerService(dir);
            String fresh = ledger.providers();
            assert fresh.contains("\"code\":\"MAYBANK\"");
            assert countOf(fresh, "\"status\":\"NOT_CONNECTED\"") == 13;
            // E5: a manual account with the connector account ID blocks the link and nothing is saved.
            account(ledger, "SAVINGS", "MBB-SAV", "10.00");
            try {
                ledger.edit("linkProvider", "MAYBANK", new FinanceInput("{}"));
                throw new AssertionError("A manual account with MBB-SAV must block the link.");
            } catch (FinanceException expected) {
                assert expected.status == 409;
            }
            ledger.edit("deleteAccount", "MBB-SAV", null);
            assert !ledger.list("accounts").contains("MBB-SAV");
            String linked = ledger.edit("linkProvider", "TNG", new FinanceInput("{}"));
            assert linked.contains("\"imported\":4");
            assert ledger.find("accounts", "TNG-EW").contains("\"balance\":\"95.90\"");
            assert new File(dir, "links.txt").isFile() && new File(dir, ".finance-links").isFile();
            // E1: link twice.
            try {
                ledger.edit("linkProvider", "TNG", new FinanceInput("{}"));
                throw new AssertionError("Linking twice must fail.");
            } catch (FinanceException expected) {
                assert expected.status == 409;
            }
            // E2: sync twice imports nothing.
            String synced = ledger.edit("syncProvider", "TNG", new FinanceInput("{}"));
            assert synced.contains("\"imported\":0");
            assert ledger.find("accounts", "TNG-EW").contains("\"balance\":\"95.90\"");
            String beforeReload = ledger.transactions("", "", "", "", "date", "desc");
            int txCount = countOf(beforeReload, "\"id\":\"");
            ledger = new LedgerService(dir);
            String reloaded = ledger.providers();
            assert reloaded.contains("\"code\":\"TNG\",\"label\":\"TNG eWallet\",\"kind\":\"EWALLET\",\"logo\":\"banks/tng-ewallet.png\",\"status\":\"CONNECTED\",\"lastSynced\":\"");
            assert countOf(ledger.transactions("", "", "", "", "date", "desc"), "\"id\":\"") == txCount;
            // E8: a CONNECTED link blocks account deletion.
            try {
                ledger.edit("deleteAccount", "TNG-EW", null);
                throw new AssertionError("Deleting a linked account must fail.");
            } catch (FinanceException expected) {
                assert expected.status == 409 && expected.getMessage().contains("Disconnect it first");
            }
            // E3: disconnect keeps accounts and transactions.
            String unlinked = ledger.edit("unlinkProvider", "TNG", null);
            assert unlinked.contains("\"status\":\"DISCONNECTED\"") && unlinked.contains("TNG-EW");
            try {
                ledger.edit("syncProvider", "TNG", new FinanceInput("{}"));
                throw new AssertionError("Syncing a disconnected provider must fail.");
            } catch (FinanceException expected) {
                assert expected.status == 409;
            }
            assert ledger.find("accounts", "TNG-EW").contains("\"balance\":\"95.90\"");
            // E4: reconnect imports nothing and keeps the balance.
            String relinked = ledger.edit("linkProvider", "TNG", new FinanceInput("{}"));
            assert relinked.contains("\"imported\":0");
            assert ledger.find("accounts", "TNG-EW").contains("\"balance\":\"95.90\"");
            String maybank = ledger.edit("linkProvider", "MAYBANK", new FinanceInput("{}"));
            assert maybank.contains("\"imported\":4");
            assert ledger.find("accounts", "MBB-SAV").contains("\"balance\":\"1070.60\"");
            String syncAll = ledger.edit("syncProvider", null, new FinanceInput("{}"));
            assert syncAll.contains("\"imported\":0");
        } finally {
            deleteTree(dir);
        }
        // E9: corrupt link rows.
        expectCorruptLinks("LINK|A1|FOO|r|2026-12-08T00:00:00Z||CONNECTED");
        expectCorruptLinks("LINK|ZZZ|TNG|tng-main|2026-12-08T00:00:00Z||CONNECTED");
        expectCorruptLinks("LINK|ZZZ|TNG|tng-main|2026-12-08T00:00:00Z||MAYBE");
        // E10: upgrade from an 8-table dir.
        File upgrade = Files.createTempDirectory("fop-links-upgrade-").toFile();
        try {
            Files.writeString(new File(upgrade, ".finance-v2").toPath(), "", StandardCharsets.UTF_8);
            Files.writeString(new File(upgrade, ".finance-bills").toPath(), "", StandardCharsets.UTF_8);
            Files.writeString(new File(upgrade, ".finance-savedbills").toPath(), "", StandardCharsets.UTF_8);
            Files.writeString(new File(upgrade, "accounts.txt").toPath(), "STUDENT_EWALLET|w|Wallet|100.00|\n", StandardCharsets.UTF_8);
            Files.writeString(new File(upgrade, "transactions.txt").toPath(), "", StandardCharsets.UTF_8);
            Files.writeString(new File(upgrade, "budgets.txt").toPath(), "", StandardCharsets.UTF_8);
            Files.writeString(new File(upgrade, "loans.txt").toPath(), "", StandardCharsets.UTF_8);
            Files.writeString(new File(upgrade, "payees.txt").toPath(), "", StandardCharsets.UTF_8);
            Files.writeString(new File(upgrade, "bills.txt").toPath(), "", StandardCharsets.UTF_8);
            Files.writeString(new File(upgrade, "payments.txt").toPath(), "", StandardCharsets.UTF_8);
            Files.writeString(new File(upgrade, "savedbills.txt").toPath(), "", StandardCharsets.UTF_8);
            assert !new File(upgrade, "links.txt").exists();
            LedgerService ledger = new LedgerService(upgrade);
            assert countOf(ledger.providers(), "\"status\":\"NOT_CONNECTED\"") == 13;
            account(ledger, "SAVINGS", "s2", "1.00");
            assert new File(upgrade, "links.txt").isFile() && new File(upgrade, ".finance-links").isFile();
        } finally {
            deleteTree(upgrade);
        }
    }

    private static void expectCorruptLinks(String line) throws IOException {
        File dir = Files.createTempDirectory("fop-links-corrupt-").toFile();
        try {
            LedgerService ledger = new LedgerService(dir);
            account(ledger, "STUDENT_EWALLET", "w", "1.00");
            Files.writeString(new File(dir, "links.txt").toPath(), line + "\n", StandardCharsets.UTF_8);
            try {
                new LedgerService(dir).providers();
                throw new AssertionError("A corrupt link line must be rejected.");
            } catch (CorruptedDataFileException expected) {
                assert expected.getMessage().contains("links.txt");
            }
        } finally {
            deleteTree(dir);
        }
    }

    /** D1 recurring budgets: a row repeats monthly until a newer row for the same category starts. */
    private static void checkRecurringBudgets() throws IOException {
        File dir = Files.createTempDirectory("fop-recurring-budgets-").toFile();
        try {
            LedgerService ledger = new LedgerService(dir);
            account(ledger, "STUDENT_EWALLET", "wallet", "500.00");
            ledger.edit("createBudget", null, new FinanceInput(
                "{\"id\":\"food-nov\",\"category\":\"Food\",\"monthlyLimit\":\"100.00\",\"alertThresholdPct\":80,\"month\":\"2026-11\"}"));
            ledger.edit("createBudget", null, new FinanceInput(
                "{\"id\":\"bills-nov\",\"category\":\"Bills\",\"monthlyLimit\":\"50.00\",\"alertThresholdPct\":80,\"month\":\"2026-11\"}"));
            ledger.edit("createBudget", null, new FinanceInput(
                "{\"id\":\"food-dec\",\"category\":\"Food\",\"monthlyLimit\":\"200.00\",\"alertThresholdPct\":80,\"month\":\"2026-12\"}"));
            ledger.edit("createTransaction", null, new FinanceInput(
                "{\"id\":\"b-dec\",\"type\":\"EXPENSE\",\"accountId\":\"wallet\",\"category\":\"Bills\",\"amount\":\"30.00\",\"date\":\"2026-12-05\"}"));
            ledger.edit("createTransaction", null, new FinanceInput(
                "{\"id\":\"f-nov\",\"type\":\"EXPENSE\",\"accountId\":\"wallet\",\"category\":\"Food\",\"amount\":\"20.00\",\"date\":\"2026-11-10\"}"));
            String december = ledger.summary("2026-12");
            assert december.contains("\"id\":\"bills-nov\",\"category\":\"Bills\",\"month\":\"2026-12\"") : december;
            int decBurn = december.indexOf("\"budgetBurnRates\":[");
            String decBudgets = december.substring(decBurn, december.indexOf("]", decBurn));
            assert countOf(decBudgets, "\"category\":\"Bills\"") == 1 : decBudgets;
            int billsIdx = december.indexOf("{\"id\":\"bills-nov\"");
            assert billsIdx >= 0 : december;
            String billsEntry = december.substring(billsIdx, december.indexOf("}", billsIdx));
            assert billsEntry.contains("\"spent\":\"30.00\"") : billsEntry;
            int foodDec = december.indexOf("{\"id\":\"food-dec\"");
            assert foodDec >= 0 : december;
            String foodDecEntry = december.substring(foodDec, december.indexOf("}", foodDec));
            assert foodDecEntry.contains("\"monthlyLimit\":\"200.00\"") : foodDecEntry;
            assert countOf(decBudgets, "\"category\":\"Food\"") == 1 : decBudgets;
            String october = ledger.summary("2026-10");
            assert october.contains("\"budgetBurnRates\":[]") : october;
            String november = ledger.summary("2026-11");
            assert november.contains("\"id\":\"food-nov\"") && november.contains("\"monthlyLimit\":\"100.00\"");
            assert november.contains("\"spent\":\"20.00\"");
        } finally {
            deleteTree(dir);
        }
    }

    /** D2/D3: the seeded repo data links A002 to TNG and reconnect matches by remoteRef. */
    private static void checkSeededTngLink() throws IOException {
        File src = new File("data");
        File dir = Files.createTempDirectory("fop-seeded-tng-").toFile();
        try {
            String[] files = {"accounts.txt", "transactions.txt", "budgets.txt", "loans.txt", "payees.txt",
                "bills.txt", "payments.txt", "savedbills.txt", "links.txt"};
            for (int i = 0; i < files.length; i++) Files.copy(new File(src, files[i]).toPath(),
                new File(dir, files[i]).toPath());
            String[] markers = {".finance-v2", ".finance-bills", ".finance-savedbills", ".finance-links"};
            for (int i = 0; i < markers.length; i++) Files.copy(new File(src, markers[i]).toPath(),
                new File(dir, markers[i]).toPath());
            LedgerService ledger = new LedgerService(dir);
            String providers = ledger.providers();
            int tng = providers.indexOf("{\"code\":\"TNG\"");
            assert tng >= 0 : providers;
            assert providers.indexOf("\"status\":\"CONNECTED\"", tng) >= 0
                && providers.indexOf("\"status\":\"CONNECTED\"", tng) < providers.indexOf("\"code\":\"BOOST\"", tng)
                && providers.indexOf("\"accountId\":\"A002\"", tng) < providers.indexOf("\"code\":\"BOOST\"", tng);
            String first = ledger.edit("syncProvider", "TNG", new FinanceInput("{}"));
            assert first.contains("\"imported\":4") : first;
            assert ledger.edit("syncProvider", "TNG", new FinanceInput("{}")).contains("\"imported\":0");
            ledger.edit("unlinkProvider", "TNG", null);
            ledger.edit("linkProvider", "TNG", new FinanceInput("{}"));
            String after = ledger.providers();
            int tng2 = after.indexOf("{\"code\":\"TNG\"");
            assert after.indexOf("\"status\":\"CONNECTED\"", tng2) >= 0
                && after.indexOf("\"status\":\"CONNECTED\"", tng2) < after.indexOf("\"code\":\"BOOST\"", tng2);
            assert after.indexOf("\"accountId\":\"A002\"", tng2) < after.indexOf("\"code\":\"BOOST\"", tng2);
            try {
                ledger.find("accounts", "TNG-EW");
                throw new AssertionError("Reconnecting the seeded TNG link must not create TNG-EW.");
            } catch (EntityNotFoundException expected) {
                assert expected.getMessage().contains("TNG-EW");
            }
        } finally {
            deleteTree(dir);
        }
    }

    private static int countOf(String haystack, String needle) {
        int count = 0;
        for (int i = haystack.indexOf(needle); i >= 0; i = haystack.indexOf(needle, i + needle.length())) count++;
        return count;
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

    private static void deleteTree(File dir) throws IOException {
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
                "{\"accountId\":\"a\",\"biller\":\"air_selangor\",\"billAccountNo\":\"3000123456\",\"amount\":\"10.00\",\"date\":\"2026-11-15\",\"allowOverBudget\":true}"));
            assert paid.contains("AIR_SELANGOR");
        } finally {
            Locale.setDefault(previous);
            deleteTree(dir);
        }
    }

    private static void checkDuitNowRecipients() throws IOException {
        File dir = Files.createTempDirectory("fop-finance-duitnow-").toFile();
        try {
            LedgerService ledger = new LedgerService(dir);
            account(ledger, "SAVINGS", "a", "500.00");
            String paid = ledger.edit("payBill", null, new FinanceInput(
                "{\"accountId\":\"a\",\"biller\":\"tnb\",\"billAccountNo\":\"220012345678\",\"amount\":\"10.00\",\"date\":\"2026-11-15\",\"allowOverBudget\":true}"));
            assert paid.contains("\"extraField\":\"TNB · 220012345678\"");
            // One-off MOBILE: bankName is ignored for MOBILE and the display uses the +(60) form.
            String oneOff = ledger.edit("duitNowTransfer", null, new FinanceInput(
                "{\"accountId\":\"a\",\"recipientName\":\"Siti Nur\",\"proxyType\":\"MOBILE\",\"proxyValue\":\"0123456789\",\"bankName\":\"CIMB Bank\",\"amount\":\"5.00\",\"date\":\"2026-11-15\",\"allowOverBudget\":true}"));
            assert oneOff.contains("\"extraField\":\"Siti Nur · Mobile +(60)12-345-6789\"");
            assert oneOff.contains("\"description\":\"DuitNow to Siti Nur\"");
            // One-off ACCOUNT with a valid Maybank length and a non-trivial number.
            String account = ledger.edit("duitNowTransfer", null, new FinanceInput(
                "{\"accountId\":\"a\",\"recipientName\":\"Ali bin Abu\",\"proxyType\":\"ACCOUNT\",\"proxyValue\":\"512345678901\",\"bankName\":\"Maybank\",\"amount\":\"5.00\",\"allowOverBudget\":true}"));
            assert account.contains("· Account 512345678901 · Maybank");
            // One-off NRIC.
            String nric = ledger.edit("duitNowTransfer", null, new FinanceInput(
                "{\"accountId\":\"a\",\"recipientName\":\"Nurul Huda\",\"proxyType\":\"NRIC\",\"proxyValue\":\"990101145678\",\"amount\":\"5.00\",\"allowOverBudget\":true}"));
            assert nric.contains("NRIC 990101-14-5678");
            // Failures: every row must be rejected with IllegalArgumentException.
            String[][] bad = {
                {"ACCOUNT", "123456789012", "", "missing bank"},
                {"ACCOUNT", "51234567890", "Maybank", "11 digits"},
                {"ACCOUNT", "123456789012", "Maybank", "ascending run"},
                {"ACCOUNT", "111111111111", "Maybank", "repeated digit"},
                {"MOBILE", "0111234567", "", "011 needs 11 digits"},
                {"NRIC", "991301145678", "", "month 13"},
                {"NRIC", "990101175678", "", "place 17"}
            };
            for (int i = 0; i < bad.length; i++) {
                try {
                    ledger.edit("duitNowTransfer", null, new FinanceInput(
                        "{\"accountId\":\"a\",\"recipientName\":\"Bad\",\"proxyType\":\"" + bad[i][0] + "\",\"proxyValue\":\"" + bad[i][1]
                            + "\",\"bankName\":\"" + bad[i][2] + "\",\"amount\":\"5.00\",\"allowOverBudget\":true}"));
                    throw new AssertionError("Expected rejection for " + bad[i][3]);
                } catch (IllegalArgumentException expected) { }
            }
            // Display of an 11-digit (011) mobile.
            assert "+(60)11-1234-5678".equals(my.um.fop.service.DuitNowDirectory.display("MOBILE", "01112345678"));
            assert "[]".equals(ledger.list("payees"));
            // A9: the directory must be sorted case-insensitively and every length spec must parse.
            for (int i = 0; i < my.um.fop.service.DuitNowDirectory.bankCount(); i++) {
                if (i > 0) {
                    String prev = my.um.fop.service.DuitNowDirectory.bankName(i - 1);
                    String cur = my.um.fop.service.DuitNowDirectory.bankName(i);
                    assert prev.compareToIgnoreCase(cur) <= 0 : "NAMES not sorted at " + i;
                }
                String spec = my.um.fop.service.DuitNowDirectory.bankLengths(i);
                String[] parts = spec.split(",", -1);
                for (int j = 0; j < parts.length; j++) {
                    String part = parts[j].trim();
                    int dash = part.indexOf("-");
                    int lo = dash < 0 ? Integer.parseInt(part) : Integer.parseInt(part.substring(0, dash));
                    int hi = dash < 0 ? lo : Integer.parseInt(part.substring(dash + 1));
                    assert lo >= 1 && hi >= lo : "Bad length spec " + spec;
                }
            }
            // A1/A3: every bank exposes a bundled logo path ("" when none), aligned with NAMES by index.
            int maybankIdx = -1;
            int logoCount = 0;
            for (int i = 0; i < my.um.fop.service.DuitNowDirectory.bankCount(); i++) {
                String logo = my.um.fop.service.DuitNowDirectory.bankLogo(i);
                assert logo != null : "Null logo at index " + i;
                if (!logo.isEmpty()) {
                    logoCount++;
                    assert logo.startsWith("banks/") : "Logo outside banks/: " + logo;
                    assert logo.indexOf("..") < 0 : "Logo path traversal: " + logo;
                    assert logo.endsWith(".png") || logo.endsWith(".ico") || logo.endsWith(".svg")
                        || logo.endsWith(".jpg") || logo.endsWith(".webp") : "Logo extension unsupported: " + logo;
                    assert new java.io.File("src/main/resources/web/" + logo).isFile() : "Logo file missing: " + logo;
                }
                if ("Maybank".equals(my.um.fop.service.DuitNowDirectory.bankName(i))) maybankIdx = i;
            }
            assert logoCount == 41 : "Expected 41 bundled logos but found " + logoCount;
            assert maybankIdx >= 0 : "Maybank not found in directory";
            assert "banks/maybank.ico".equals(my.um.fop.service.DuitNowDirectory.bankLogo(maybankIdx))
                : "Maybank logo wrong";
            String banksJson = my.um.fop.service.DuitNowDirectory.banksJson();
            int maybankNameAt = banksJson.indexOf("\"name\":\"Maybank\"");
            assert maybankNameAt >= 0 : "banksJson missing Maybank";
            int maybankLogoAt = banksJson.indexOf("\"logo\":\"banks/maybank.ico\"", maybankNameAt);
            int nextNameAt = banksJson.indexOf("\"name\":", maybankNameAt + 1);
            assert maybankLogoAt >= 0 && (nextNameAt < 0 || maybankLogoAt < nextNameAt)
                : "Maybank logo not in the same bank object";
            int logoKeyCount = 0;
            for (int at = banksJson.indexOf("\"logo\":"); at >= 0; at = banksJson.indexOf("\"logo\":", at + 1)) {
                logoKeyCount++;
            }
            assert logoKeyCount == my.um.fop.service.DuitNowDirectory.bankCount()
                : "banksJson logo count " + logoKeyCount + " != bank count";
            // A4: addPayee normalises too; a Maybank account with 11 digits is rejected.
            try {
                ledger.edit("addPayee", null, new FinanceInput(
                    "{\"id\":\"bad1\",\"name\":\"Bad Payee\",\"proxyType\":\"ACCOUNT\",\"proxyValue\":\"51234567890\",\"bankName\":\"Maybank\"}"));
                throw new AssertionError("addPayee must reject an 11-digit Maybank account.");
            } catch (IllegalArgumentException expected) { }
            // Saved payee: addPayee canonicalises the bank name; the transfer goes by payeeId.
            ledger.edit("addPayee", null, new FinanceInput(
                "{\"id\":\"p1\",\"name\":\"Ali Ahmad\",\"proxyType\":\"ACCOUNT\",\"proxyValue\":\"512345678901\",\"bankName\":\"maybank\"}"));
            String saved = ledger.edit("duitNowTransfer", null, new FinanceInput(
                "{\"accountId\":\"a\",\"payeeId\":\"p1\",\"description\":\"  \",\"amount\":\"5.00\",\"allowOverBudget\":true}"));
            assert saved.contains("\"description\":\"DuitNow to Ali Ahmad\"");
            assert saved.contains("· Account 512345678901 · Maybank");
            assert !saved.contains("512345678901 · \"");
        } finally {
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
            String bill = "{\"accountId\":\"s1\",\"biller\":\"TNB\",\"billAccountNo\":\"220012345678\",\"amount\":\"80.00\",\"date\":\"2026-11-15\"";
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
