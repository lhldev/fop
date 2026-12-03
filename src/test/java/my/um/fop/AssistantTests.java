package my.um.fop;

import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import my.um.fop.service.AssistantService;
import my.um.fop.service.LedgerService;
import my.um.fop.util.FinanceInput;
import my.um.fop.util.Json;

/**
 * Acceptance tests for the proactive assistant using isolated fixture data and a
 * controllable "today" (setTodayOverride). All assertions run against the same
 * shared mutation path the GUI and MCP tools use.
 */
final class AssistantTests {
    private AssistantTests() {}

    static void run() throws IOException {
        mergeRegressions();
        acceptanceDemo();
        ordinaryPurchaseBelowThreshold();
        secondPurchaseAboveThreshold();
        overBudgetRejectionThenOverride();
        unusuallyLargeExpense();
        finalDayOfMonth();
        reviewDeduplicationAcrossRestart();
        legacyDirectoryWithoutAssistantFile();
    }

    private static void mergeRegressions() throws IOException {
        File dir = temp("assistant-merge");
        LedgerService ledger = new LedgerService(dir);
        AssistantService assistant = new AssistantService(dir, ledger);
        ledger.attachAssistant(assistant);
        assistant.setTodayOverride("2026-12-26");
        seedAccount(ledger, "wallet", "500.00");
        seedBudget(ledger, "old", "Food", "200.00", 80, "2026-11");
        seedBudget(ledger, "now", "Food", "100.00", 80, "2026-12");
        String preview = assistant.preview("Food", "15.00", "2026-11");
        assert preview.contains("\"month\":\"2026-11\"") && preview.contains("\"limit\":\"200.00\"");
        assert preview.contains("\"dailyAllowance\":null");
        assistant.setSettings("true", "false");
        File blocked = new File(dir, "assistant.txt.tmp");
        assert blocked.mkdir();
        try {
            assistant.setSettings("false", "true");
            throw new AssertionError("Failed save must report an error.");
        } catch (my.um.fop.exception.FinanceException expected) {
            assert expected.status == 500;
            assert assistant.settings().contains("\"weeklyReview\":true");
        } finally {
            Files.delete(blocked.toPath());
        }
        final Throwable[] failure = new Throwable[2];
        Thread writer = new Thread(() -> {
            try {
                for (int i = 0; i < 30; i++) createExpense(ledger, "concurrent-" + i, "wallet", "Food", "1.00", "2026-12-26", "Lunch");
            } catch (Throwable ex) { failure[0] = ex; }
        });
        Thread reader = new Thread(() -> {
            try {
                for (int i = 0; i < 30; i++) assistant.preview("Food", "1.00");
            } catch (Throwable ex) { failure[1] = ex; }
        });
        writer.setDaemon(true);
        reader.setDaemon(true);
        writer.start();
        reader.start();
        try {
            writer.join(5000);
            reader.join(5000);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AssertionError(ex);
        }
        assert !writer.isAlive() && !reader.isAlive() : "Save and preview deadlocked.";
        assert failure[0] == null && failure[1] == null;
    }

    /** RM200 Food budget, 80% alert, RM147.50 spent, 5 days left; RM12.50 Nasi lemak. */
    private static void acceptanceDemo() throws IOException {
        File dir = temp("assistant-demo");
        LedgerService ledger = new LedgerService(dir);
        AssistantService assistant = new AssistantService(dir, ledger);
        ledger.attachAssistant(assistant);
        // Nov 2026 has 30 days; "today" = 2026-11-26 leaves five days (26..30).
        assistant.setTodayOverride("2026-11-26");
        seedAccount(ledger, "wallet", "200.00");
        seedBudget(ledger, "b1", "Food", "200.00", 80, "2026-11");
        seedExpense(ledger, "seed", "Food", "147.50", "2026-11-20", "Groceries");
        // No alert from seeding history: alerts only trigger on the below->at/above transition.
        String feed = assistant.feed();
        assert assistant.unreadCount() == 0 : "Seeding must not create alerts: " + feed;

        String tx = createExpense(ledger, "nasi", "wallet", "Food", "12.50", "2026-11-26", "Nasi lemak");
        feed = assistant.feed();
        assert assistant.unreadCount() == 1
            : "Exactly one unread alert expected, got " + assistant.unreadCount() + ": " + feed;
        String body = Json.extractString(findMessage(feed, tx), "body");
        assert body != null && body.contains("RM160.00") && body.contains("RM200.00")
            : "Expected 'used RM160.00 of your RM200.00 Food budget': " + body;
        assert body.contains("RM40.00 left for 5 days") && body.contains("RM8.00 per day including today")
            : "Expected RM40.00 remaining and RM8.00/day: " + body;
        String title = Json.extractString(findMessage(feed, tx), "title");
        assert title != null && title.startsWith("80%") : "Expected 80% threshold title: " + title;

        // Preview RM15.00 dinner: RM25.00 left, RM5.00/day for the same five days.
        String preview = assistant.preview("Food", "15.00");
        assert "25.00".equals(Json.extractString(preview, "remainingAfter"))
            : "Preview should leave RM25.00: " + preview;
        assert "5.00".equals(Json.extractString(preview, "dailyAllowance"))
            : "Preview daily allowance should be RM5.00: " + preview;
        assert "5".equals(Json.extractString(preview, "daysRemaining")) : "Five days expected: " + preview;
        assert preview.contains("no transaction") : "Preview must state it records nothing: " + preview;
        // Ledger unchanged by the preview.
        assert findMessage(assistant.feed(), tx) != null;
        assert "160.00".equals(categorySpend(ledger, "Food", "2026-11").toPlainString())
            : "Preview must not mutate the ledger";
        assert ledger.transactions("", "", "", "", "", "", "").split("\"id\"", -1).length - 1 == 2
            : "Preview must not create transactions";
    }

    /** An ordinary purchase below threshold creates no alert. */
    private static void ordinaryPurchaseBelowThreshold() throws IOException {
        File dir = temp("assistant-below");
        LedgerService ledger = new LedgerService(dir);
        AssistantService assistant = new AssistantService(dir, ledger);
        ledger.attachAssistant(assistant);
        assistant.setTodayOverride("2026-11-10");
        seedAccount(ledger, "wallet", "500.00");
        seedBudget(ledger, "b1", "Food", "200.00", 80, "2026-11");
        createExpense(ledger, "t1", "wallet", "Food", "20.00", "2026-11-10", "Lunch");
        assert assistant.unreadCount() == 0 : "Below-threshold purchase must not alert: " + assistant.feed();
    }

    /** A second purchase crossing the threshold alerts once, then stays quiet. */
    private static void secondPurchaseAboveThreshold() throws IOException {
        File dir = temp("assistant-second");
        LedgerService ledger = new LedgerService(dir);
        AssistantService assistant = new AssistantService(dir, ledger);
        ledger.attachAssistant(assistant);
        assistant.setTodayOverride("2026-11-12");
        seedAccount(ledger, "wallet", "500.00");
        seedBudget(ledger, "b1", "Food", "200.00", 80, "2026-11");
        createExpense(ledger, "t1", "wallet", "Food", "150.00", "2026-11-10", "Groceries");
        createExpense(ledger, "t2", "wallet", "Food", "20.00", "2026-11-12", "Dinner");
        assert assistant.unreadCount() == 1 : "Threshold crossing should alert once: " + assistant.feed();
        // Third purchase still above threshold but no new crossing: no new alert.
        createExpense(ledger, "t3", "wallet", "Food", "10.00", "2026-11-12", "Kuih");
        assert assistant.unreadCount() == 1 : "No second alert for the same threshold: " + assistant.feed();
    }

    /** Over-budget rejection creates no alert; the explicit override creates exactly one over-budget alert. */
    private static void overBudgetRejectionThenOverride() throws IOException {
        File dir = temp("assistant-over");
        LedgerService ledger = new LedgerService(dir);
        AssistantService assistant = new AssistantService(dir, ledger);
        ledger.attachAssistant(assistant);
        assistant.setTodayOverride("2026-11-15");
        seedAccount(ledger, "wallet", "500.00");
        seedBudget(ledger, "b1", "Food", "100.00", 80, "2026-11");
        createExpense(ledger, "t1", "wallet", "Food", "70.00", "2026-11-14", "Groceries");
        // Rejected over-budget attempt: must not alert (no transaction created).
        try {
            ledger.edit("createTransaction", null, new FinanceInput(
                "{\"type\":\"EXPENSE\",\"accountId\":\"wallet\",\"category\":\"Food\",\"amount\":\"50.00\","
                + "\"date\":\"2026-11-15\",\"description\":\"Big dinner\"}"));
            throw new AssertionError("Over-budget rejection expected");
        } catch (my.um.fop.exception.BudgetLimitExceededException expected) {
            assert assistant.unreadCount() == 0 : "Failed transaction must never alert: " + assistant.feed();
        }
        // Explicit override commits; one over-budget alert (crossing 100%).
        ledger.edit("createTransaction", null, new FinanceInput(
            "{\"type\":\"EXPENSE\",\"accountId\":\"wallet\",\"category\":\"Food\",\"amount\":\"50.00\","
            + "\"date\":\"2026-11-15\",\"description\":\"Big dinner\",\"allowOverBudget\":true}"));
        String feed = assistant.feed();
        assert assistant.unreadCount() == 1 : "Override creates exactly one alert: " + feed;
        String body = Json.extractString(feed, "body");
        assert body != null && body.contains("RM20.00 over budget") : "Over-budget message expected: " + body;
    }

    /** An unusually large expense is explained with the actual category comparison. */
    private static void unusuallyLargeExpense() throws IOException {
        File dir = temp("assistant-anomaly");
        LedgerService ledger = new LedgerService(dir);
        AssistantService assistant = new AssistantService(dir, ledger);
        ledger.attachAssistant(assistant);
        assistant.setTodayOverride("2026-12-05");
        seedAccount(ledger, "wallet", "500.00");
        seedBudget(ledger, "b1", "Books", "100.00", 90, "2026-12");
        // Four RM10 entries, then a RM30 entry (30*5=150 > 70*2=140 — the exact comparison flagged() makes).
        for (int i = 1; i <= 4; i++) createExpense(ledger, "n" + i, "wallet", "Books", "10.00", "2026-12-0" + i, "Notebook");
        createExpense(ledger, "big", "wallet", "Books", "30.00", "2026-12-05", "Textbook");
        String feed = assistant.feed();
        assert assistant.unreadCount() == 1 : "Anomaly alert expected: " + feed;
        String body = Json.extractString(feed, "body");
        assert body != null && body.contains("average RM14.00") && body.contains("5 entries")
            : "Anomaly must cite the category comparison Java actually made: " + body;
        assert body.contains("double the average") : "Anomaly wording expected: " + body;
        // A budget-threshold flag alone is not described as unusually large.
        createExpense(ledger, "t2", "wallet", "Books", "10.00", "2026-12-05", "Pen");
        String feed2 = assistant.feed();
        assert !feed2.contains("unusually large") || Json.extractString(feed2, "title").contains("90%")
            : "Budget threshold alert must not masquerade as an unusual purchase: " + feed2;
    }

    /** On the final day of a month, the daily figure covers exactly one day. */
    private static void finalDayOfMonth() throws IOException {
        File dir = temp("assistant-lastday");
        LedgerService ledger = new LedgerService(dir);
        AssistantService assistant = new AssistantService(dir, ledger);
        ledger.attachAssistant(assistant);
        assistant.setTodayOverride("2026-11-30"); // Nov 2026 ends on the 30th
        seedAccount(ledger, "wallet", "500.00");
        seedBudget(ledger, "b1", "Food", "200.00", 50, "2026-11");
        createExpense(ledger, "t1", "wallet", "Food", "110.00", "2026-11-29", "Party");
        String feed = assistant.feed();
        String body = Json.extractString(feed, "body");
        assert body != null && body.contains("RM90.00 left for 1 day, or RM90.00 per day")
            : "Final day should allow the whole remaining budget today: " + body;
    }

    /** Review dedup: delivered reviews never repeat after refresh, reload or JVM restart. */
    private static void reviewDeduplicationAcrossRestart() throws IOException {
        File dir = temp("assistant-reviews");
        LedgerService ledger = new LedgerService(dir);
        AssistantService assistant = new AssistantService(dir, ledger);
        ledger.attachAssistant(assistant);
        assistant.setTodayOverride("2026-12-07"); // Monday: latest completed week 23–29 Nov, month Nov
        seedAccount(ledger, "wallet", "500.00");
        seedBudget(ledger, "b1", "Food", "200.00", 80, "2026-11");
        // Two weeks of history: 23–29 Nov (previous, RM100) and 30 Nov–6 Dec (latest completed, RM150).
        createExpense(ledger, "w1a", "wallet", "Food", "60.00", "2026-11-24", "Week A");
        createExpense(ledger, "w1b", "wallet", "Transport", "40.00", "2026-11-26", "Week A");
        createExpense(ledger, "w2a", "wallet", "Food", "90.00", "2026-12-01", "Week B");
        createExpense(ledger, "w2b", "wallet", "Transport", "60.00", "2026-12-04", "Week B");
        createExpense(ledger, "m1", "wallet", "Food", "30.00", "2026-11-05", "Early Nov");

        // Opt in to both review kinds.
        assistant.setSettings("true", "true");
        String first = assistant.checkReviews();
        assert first.contains("\"deliveredWeekly\":true") && first.contains("\"deliveredMonthly\":true")
            : "First visit should deliver both reviews: " + first;

        String feed = assistant.feed();
        String weeklyBody = messageBodyByKind(feed, "WEEKLY_REVIEW");
        assert weeklyBody != null && weeklyBody.contains("RM150.00") && weeklyBody.contains("up RM50.00")
            && weeklyBody.contains("50% more") : "Weekly comparison from actual records: " + weeklyBody;
        String monthlyBody = messageBodyByKind(feed, "MONTHLY_REVIEW");
        assert monthlyBody != null && monthlyBody.contains("Spending: RM130.00") : "Monthly total expected: " + monthlyBody;

        // Same visit again (refresh): no repeats.
        String second = assistant.checkReviews();
        assert second.contains("\"deliveredWeekly\":false") && second.contains("\"deliveredMonthly\":false")
            : "Reviews must not repeat within the same period: " + second;
        int reviews = countKind(assistant.feed(), "WEEKLY_REVIEW") + countKind(assistant.feed(), "MONTHLY_REVIEW");
        assert reviews == 2 : "Exactly one weekly and one monthly review: " + reviews;

        // JVM restart: fresh services over the same files.
        LedgerService ledger2 = new LedgerService(dir);
        AssistantService assistant2 = new AssistantService(dir, ledger2);
        ledger2.attachAssistant(assistant2);
        assistant2.setTodayOverride("2026-12-07");
        String third = assistant2.checkReviews();
        assert third.contains("\"deliveredWeekly\":false") && third.contains("\"deliveredMonthly\":false")
            : "Reviews must not repeat after restart: " + third;
        // Reload (file re-read) must not repeat them either.
        ledger2.reload();
        String fourth = assistant2.checkReviews();
        assert fourth.contains("\"deliveredWeekly\":false") && fourth.contains("\"deliveredMonthly\":false")
            : "Reviews must not repeat after reload: " + fourth;

        // Read/dismiss state also survives restart.
        String feed2 = assistant2.feed();
        assistant2.markAllRead();
        assert new AssistantService(dir, ledger2).feed().contains("\"read\":true")
            : "Read state must survive restart";
    }

    /** An existing data directory without assistant.txt loads fine and has no messages. */
    private static void legacyDirectoryWithoutAssistantFile() throws IOException {
        File dir = temp("assistant-legacy");
        LedgerService ledger = new LedgerService(dir);
        seedAccount(ledger, "wallet", "100.00");
        AssistantService assistant = new AssistantService(dir, ledger);
        ledger.attachAssistant(assistant);
        String feed = assistant.feed();
        assert feed.contains("\"messages\":[]") : "Legacy directory should start empty: " + feed;
        // Loading history does not replay old transaction alerts.
        createExpense(ledger, "past", "wallet", "Food", "10.00", "2026-11-01", "Old");
        AssistantService reloaded = new AssistantService(dir, ledger);
        assert reloaded.feed().contains("\"messages\":[]") || reloaded.unreadCount() == 0
            : "Historical load must not replay alerts: " + reloaded.feed();
    }

    /* ---------------- helpers ---------------- */

    private static File temp(String prefix) throws IOException {
        File dir = Files.createTempDirectory(prefix + "-").toFile();
        dir.deleteOnExit();
        return dir;
    }

    private static void seedAccount(LedgerService ledger, String id, String balance) throws IOException {
        ledger.edit("createAccount", null, new FinanceInput(
            "{\"type\":\"STUDENT_EWALLET\",\"id\":\"" + id + "\",\"name\":\"Test wallet\",\"balance\":\"" + balance + "\"}"));
    }

    private static void seedBudget(LedgerService ledger, String id, String category, String limit, int pct, String month)
            throws IOException {
        ledger.edit("createBudget", null, new FinanceInput(
            "{\"id\":\"" + id + "\",\"category\":\"" + category + "\",\"monthlyLimit\":\"" + limit
                + "\",\"alertThresholdPct\":\"" + pct + "\",\"month\":\"" + month + "\"}"));
    }

    private static void seedExpense(LedgerService ledger, String id, String category, String amount,
                                    String date, String description) throws IOException {
        ledger.edit("createTransaction", null, new FinanceInput(
            "{\"type\":\"EXPENSE\",\"id\":\"" + id + "\",\"accountId\":\"wallet\",\"category\":\"" + category
                + "\",\"amount\":\"" + amount + "\",\"date\":\"" + date + "\",\"description\":\"" + description + "\"}"));
    }

    private static String createExpense(LedgerService ledger, String id, String account, String category,
                                        String amount, String date, String description) throws IOException {
        ledger.edit("createTransaction", null, new FinanceInput(
            "{\"type\":\"EXPENSE\",\"id\":\"" + id + "\",\"accountId\":\"" + account + "\",\"category\":\"" + category
                + "\",\"amount\":\"" + amount + "\",\"date\":\"" + date + "\",\"description\":\"" + description + "\"}"));
        return id;
    }

    private static BigDecimal categorySpend(LedgerService ledger, String category, String month) throws IOException {
        BigDecimal total = BigDecimal.ZERO;
        String json = ledger.transactions("", "", "", "", "", "", month);
        int idx;
        while ((idx = json.indexOf("\"category\":\"" + category + "\"")) >= 0) {
            int amt = json.indexOf("\"amount\":\"", idx);
            if (amt < 0) break;
            int start = amt + 10, end = json.indexOf('"', start);
            total = total.add(new BigDecimal(json.substring(start, end)));
            json = json.substring(end);
        }
        return total;
    }

    /** Finds the message JSON object that references the given transaction ID. */
    private static String findMessage(String feed, String txId) {
        String marker = "\"transactionId\":\"" + txId + "\"";
        int idx = feed.indexOf(marker);
        if (idx < 0) return "{}";
        int start = feed.lastIndexOf("{\"id\":", idx);
        int end = feed.indexOf("},", idx);
        int end2 = feed.indexOf("}]", idx);
        int stop = end < 0 ? end2 : (end2 >= 0 && end2 < end ? end2 : end);
        return start >= 0 && stop > start ? feed.substring(start, stop + 1) : "{}";
    }

    private static String messageBodyByKind(String feed, String kind) {
        int idx = feed.indexOf("\"kind\":\"" + kind + "\"");
        if (idx < 0) return null;
        int start = feed.lastIndexOf("{\"id\":", idx);
        int stop = feed.indexOf("}]", idx);
        if (stop < 0) stop = feed.indexOf("},", idx);
        return start >= 0 && stop > start ? feed.substring(start, stop + 1) : null;
    }

    private static int countKind(String feed, String kind) {
        int count = 0;
        int idx = 0;
        String marker = "\"kind\":\"" + kind + "\"";
        while ((idx = feed.indexOf(marker, idx)) >= 0) {
            count++;
            idx += marker.length();
        }
        return count;
    }
}
