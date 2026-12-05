package my.um.fop.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalTime;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import my.um.fop.exception.FinanceException;
import my.um.fop.util.FinanceInput;
import static my.um.fop.util.Json.quote;

/**
 * Director Mode engine for the scenario-based demo. A director event is staged, classified by
 * deterministic Java rules, and then either committed through the normal transaction path
 * (LedgerService.edit) or, for unusually large transfers, held for explicit user approval.
 * Nothing here touches the operator's own data: every action requires an active persona and
 * the ledger only ever points at the persona's isolated directory while one is loaded.
 */
public final class DemoDirectorService {
    /** One scripted event: id, label, type, category, min/max amount, unusual flag. */
    private static final String[][] EVENTS = {
        {"shopee_payment", "New Shopee payment", "INCOME", "Sales", "120", "480", "false"},
        {"customer_refund", "Customer refund", "EXPENSE", "Refunds", "40", "90", "false"},
        {"unusual_transfer", "Unusual transfer", "INCOME", "Other Income", "3000", "5000", "true"},
        {"pay_supplier", "Pay supplier", "EXPENSE", "Stock", "200", "400", "false"},
        {"ads_spend", "Ads spend", "EXPENSE", "Ads", "80", "150", "false"},
        // Fires WITHOUT the override flag so the backend rejects it with BudgetLimitExceededException,
        // demonstrating the live 422 exception banner to the judge.
        {"budget_buster", "Over-budget spend", "EXPENSE", "Ads", "2500", "2500", "false"}
    };

    private static final int LOG_LIMIT = 100;
    private static final String AUTO_RECORD_LIMIT = "1,000";
    private static final long AUTOPLAY_INTERVAL_MS = 12000;

    private final LedgerService ledger;
    private final String[] logKinds = new String[LOG_LIMIT];
    private final String[] logTexts = new String[LOG_LIMIT];
    private final String[] logTxIds = new String[LOG_LIMIT];
    private final String[] logBefore = new String[LOG_LIMIT];
    private final String[] logAfter = new String[LOG_LIMIT];
    private int logCount;
    private String activePersona;
    private boolean randomize;
    private boolean autoplay;
    private int scriptPosition;
    private String pendingEventId;
    private String pendingAmount;
    private final ScheduledExecutorService timer =
        Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "demo-director");
            return thread;
        });
    private boolean ticking;
    private int tickingHoldoff;

    public DemoDirectorService(LedgerService ledger) {
        this.ledger = ledger;
        timer.scheduleAtFixedRate(this::tick, 1, 1, TimeUnit.SECONDS);
    }

    /** Called by LedgerService whenever the active persona changes (activate/reset/restore). */
    public synchronized void personaChanged(String personaId, boolean reset) {
        activePersona = personaId;
        // Every persona change resets the scenario state; the old log entries reference
        // transactions in the previous persona's directory and must not linger.
        stopAutoplay();
        scriptPosition = 0;
        clearPending();
        clearLog();
        tickingHoldoff = 0;
    }

    /** Director state for GET /api/system/personas/director. */
    public synchronized String status() {
        if (activePersona == null) {
            return "{\"active\":false,\"error\":\"No demo persona is active.\"}";
        }
        StringBuilder json = new StringBuilder(512);
        json.append("{\"active\":true,\"persona\":").append(quote(activePersona))
            .append(",\"autoplay\":").append(autoplay)
            .append(",\"randomize\":").append(randomize)
            .append(",\"scriptPosition\":").append(scriptPosition)
            .append(",\"nextEvent\":").append(nextEventPreview())
            .append(",\"pending\":").append(pendingJson())
            .append(",\"log\":").append(logJson(20))
            .append("}");
        return json.toString();
    }

    /** Full log for GET /api/system/personas/director/log. */
    public synchronized String fullLog() {
        if (activePersona == null) {
            return "{\"active\":false,\"error\":\"No demo persona is active.\"}";
        }
        return "{\"active\":true,\"persona\":" + quote(activePersona) + ",\"log\":" + logJson(LOG_LIMIT) + "}";
    }

    /** POST actions: trigger / next / autoplay / stop / randomize / approve / reject. */
    public synchronized String action(FinanceInput fields) throws java.io.IOException {
        String action = fields.get("action");
        if (action == null || action.isBlank()) throw new FinanceException(400, "Director action required.");
        if (activePersona == null) {
            throw new FinanceException(422, "Director actions require an active demo persona.");
        }
        switch (action) {
            case "trigger" -> {
                String event = fields.get("event");
                if (event == null || event.isBlank()) throw new FinanceException(400, "Trigger requires an \"event\" id.");
                return trigger(event.trim(), true);
            }
            case "next" -> {
                String[] event = eventAt(scriptPosition);
                scriptPosition = (scriptPosition + 1) % EVENTS.length;
                return fire(event);
            }
            case "autoplay" -> {
                String on = fields.getBoolean("on");
                if ("true".equals(on)) {
                    startAutoplay();
                } else if ("false".equals(on)) {
                    stopAutoplay();
                } else {
                    throw new FinanceException(400, "Autoplay requires \"on\": true or false.");
                }
            }
            case "stop" -> stopAutoplay();
            case "randomize" -> {
                String on = fields.getBoolean("on");
                if (on == null) throw new FinanceException(400, "Randomize requires \"on\": true or false.");
                randomize = "true".equals(on);
                log("director", "Director: randomize " + (randomize ? "on — events shuffle and amounts vary" : "off — deterministic script"), null, null, null);
            }
            default -> throw new FinanceException(400, "Unknown director action: " + action);
        }
        return status();
    }

    /** Approves the pending unusual transfer: commits it through the normal transaction path. */
    public synchronized String approve() throws java.io.IOException {
        if (pendingEventId == null) throw new FinanceException(422, "Nothing is waiting for approval.");
        String[] event = findEvent(pendingEventId);
        log("approved", "Approved: you accepted the " + event[1].toLowerCase() + " — recording it now", null, null, null);
        String result = commit(event, pendingAmount);
        clearPending();
        return result;
    }

    /** Rejects the pending unusual transfer: discarded, nothing committed. */
    public synchronized String reject() {
        if (pendingEventId == null) throw new FinanceException(422, "Nothing is waiting for approval.");
        log("rejected", "Rejected: discarded — nothing was recorded, the ledger is unchanged", null, null, null);
        clearPending();
        return status();
    }

    private String trigger(String eventId, boolean advance) throws java.io.IOException {
        String[] event = findEvent(eventId);
        if (advance) {
            scriptPosition = (scriptPosition + 1) % EVENTS.length;
        }
        return fire(event);
    }

    /** Fires one event through the agent pipeline: classify, then commit or hold for approval. */
    private String fire(String[] event) throws java.io.IOException {
        String amount = amountFor(event);
        if ("true".equals(event[6]) && pendingEventId == null) {
            stagePending(event, amount);
            return status();
        }
        return commit(event, amount);
    }

    private String commit(String[] event, String amount) throws java.io.IOException {
        String category = classify(event);
        String accountId = accountIdFor(event);
        String description = descriptionFor(event, amount);
        String balanceBefore = balanceOf(accountId);
        // The budget buster intentionally omits the override flag so the backend rejects it.
        boolean override = !"budget_buster".equals(event[0]);
        FinanceInput input = new FinanceInput("{\"accountId\":\"" + accountId + "\",\"type\":\"" + event[2]
            + "\",\"category\":\"" + category + "\",\"amount\":\"" + amount + "\",\"date\":\"" + java.time.LocalDate.now() + "\""
            + ",\"description\":" + quote(description) + ",\"allowOverBudget\":" + override + "}");
        try {
            String result = ledger.directorCommit(input);
            String txId = extractJsonString(result, "id");
            String balanceAfter = balanceOf(accountId);
            log("event", "Event: " + event[1] + " RM" + amount, txId, balanceBefore, balanceAfter);
            log("recorded", "Recorded: classified as " + category + " → entered the demo ledger ("
                + accountName(accountId) + ", balance RM" + balanceBefore + " → RM" + balanceAfter + ")", txId, null, null);
            return result;
        } catch (my.um.fop.exception.BudgetLimitExceededException ex) {
            // The intended outcome for the buster: the live 422 exception is the demo.
            log("event", "Event: " + event[1] + " RM" + amount, null, null, null);
            log("rejected", "Rejected: the backend refused the expense — monthly limit exceeded for " + category
                + ". This is the live BudgetLimitExceededException (HTTP 422) shown in the banner above.", null, null, null);
            throw ex;
        } catch (FinanceException ex) {
            log("event", "Event: " + event[1] + " RM" + amount + " — rejected by backend: " + ex.getMessage(), null, null, null);
            throw ex;
        }
    }

    private void stagePending(String[] event, String amount) {
        pendingEventId = event[0];
        pendingAmount = amount;
        log("event", "Event: " + event[1] + " RM" + amount, null, null, null);
        log("pending", "Pending: the amount exceeds the auto-record limit (RM" + AUTO_RECORD_LIMIT
            + "), so it is paused for approval — not recorded yet", null, null, null);
    }

    private void clearPending() {
        pendingEventId = null;
        pendingAmount = null;
    }

    private synchronized void startAutoplay() {
        autoplay = true;
        ticking = true;
        log("director", "Director: autoplay on (" + (AUTOPLAY_INTERVAL_MS / 1000) + "s per event)", null, null, null);
    }

    private synchronized void stopAutoplay() {
        if (autoplay) log("director", "Director: autoplay off", null, null, null);
        autoplay = false;
    }

    /** Timer tick: fires one event per interval while autoplay is on and a persona is active. */
    private void tick() {
        synchronized (this) {
            // Claim the single wait chain; a competing tick returns immediately.
            if (!ticking) return;
            ticking = false;
        }
        try {
            // Wait out the interval first; re-arm only when autoplay survived the whole wait.
            long deadline = System.currentTimeMillis() + AUTOPLAY_INTERVAL_MS;
            while (System.currentTimeMillis() < deadline) {
                Thread.sleep(250);
                synchronized (this) {
                    if (!autoplay || activePersona == null) return;
                }
            }
            synchronized (this) {
                if (autoplay && activePersona != null) {
                    // Autoplay pauses while a transfer waits for approval so the pending state stays unambiguous.
                    if (pendingEventId != null) {
                        if (tickingHoldoff++ % 20 == 0) {
                            log("director", "Autoplay paused: an event is waiting for your approval", null, null, null);
                        }
                        ticking = true;
                        return;
                    }
                    String[] event = eventAt(scriptPosition);
                    scriptPosition = (scriptPosition + 1) % EVENTS.length;
                    try {
                        fire(event);
                    } catch (Exception ex) {
                        log("director", "Director: autoplay event failed — " + ex.getMessage(), null, null, null);
                    }
                    // Re-arm only after the event fired, so exactly one tick chain ever runs.
                    if (autoplay && activePersona != null && pendingEventId == null) ticking = true;
                }
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    // ---------- helpers ----------

    private String[] eventAt(int position) {
        if (randomize) {
            int index = (int) (Math.abs(UUID.randomUUID().getLeastSignificantBits()) % EVENTS.length);
            return EVENTS[index];
        }
        return EVENTS[position % EVENTS.length];
    }

    private String nextEventPreview() {
        String[] event = eventAt(scriptPosition);
        BigDecimal mid = new BigDecimal(event[4]).add(new BigDecimal(event[5])).divide(new BigDecimal("2"), 2, RoundingMode.HALF_UP);
        return "{\"id\":" + quote(event[0]) + ",\"label\":" + quote(event[1]) + ",\"about\":\"RM"
            + mid.toPlainString() + " " + ("true".equals(event[6]) ? "(needs approval)" : "") + "\"}";
    }

    private String amountFor(String[] event) {
        BigDecimal min = new BigDecimal(event[4]);
        BigDecimal max = new BigDecimal(event[5]);
        if (!randomize) {
            return min.add(max).divide(new BigDecimal("2"), 2, RoundingMode.HALF_UP).toPlainString();
        }
        BigDecimal span = max.subtract(min);
        long bits = Math.abs(UUID.randomUUID().getMostSignificantBits());
        BigDecimal fraction = new BigDecimal(Long.toString(bits % 101)).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
        return min.add(span.multiply(fraction)).setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    /** Deterministic Java classification: the honest "agent judgment" step. */
    private static String classify(String[] event) {
        return switch (event[0]) {
            case "shopee_payment" -> "Sales";
            case "customer_refund" -> "Refunds";
            case "unusual_transfer" -> "Other Income";
            case "pay_supplier" -> "Stock";
            case "ads_spend" -> "Ads";
            case "budget_buster" -> "Ads";
            default -> "Other";
        };
    }

    /** The account the event applies to: first account of the active persona ledger. */
    private String accountIdFor(String[] event) {
        my.um.fop.model.Account[] accounts;
        try {
            accounts = ledger.accountList();
        } catch (java.io.IOException ex) {
            throw new FinanceException(500, "Cannot read active persona accounts: " + ex.getMessage());
        }
        if (accounts.length == 0) throw new FinanceException(422, "Active persona has no accounts.");
        return accounts[0].id();
    }

    private String accountName(String accountId) {
        try {
            my.um.fop.model.Account[] accounts = ledger.accountList();
            for (int i = 0; i < accounts.length; i++) {
                if (accounts[i].id().equals(accountId)) return accounts[i].getRecordType() + " " + accountId;
            }
        } catch (java.io.IOException ex) {
            return accountId;
        }
        return accountId;
    }

    private static String descriptionFor(String[] event, String amount) {
        return switch (event[0]) {
            case "shopee_payment" -> "Shopee customer payment";
            case "customer_refund" -> "Refund to customer";
            case "unusual_transfer" -> "Unusually large incoming transfer";
            case "pay_supplier" -> "Supplier payment";
            case "ads_spend" -> "Shopee ads campaign";
            default -> "Director event";
        };
    }

    private String[] findEvent(String eventId) {
        for (int i = 0; i < EVENTS.length; i++) {
            if (EVENTS[i][0].equals(eventId)) return EVENTS[i];
        }
        throw new FinanceException(404, "Unknown director event: " + eventId);
    }

    private String pendingJson() {
        if (pendingEventId == null) return "null";
        String[] event = findEvent(pendingEventId);
        return "{\"id\":" + quote(pendingEventId) + ",\"label\":" + quote(event[1])
            + ",\"amount\":\"" + pendingAmount + "\",\"source\":\"simulated event\"}";
    }

    /** Adds one structured timeline entry; kind drives the GUI styling and icon. */
    private void log(String kind, String text, String txId, String balanceBefore, String balanceAfter) {
        if (logCount == LOG_LIMIT) {
            for (int i = 0; i < logCount - 1; i++) {
                logKinds[i] = logKinds[i + 1];
                logTexts[i] = logTexts[i + 1];
                logTxIds[i] = logTxIds[i + 1];
                logBefore[i] = logBefore[i + 1];
                logAfter[i] = logAfter[i + 1];
            }
            logCount--;
        }
        logKinds[logCount] = kind;
        logTexts[logCount] = LocalTime.now().withNano(0) + " · " + text;
        logTxIds[logCount] = txId;
        logBefore[logCount] = balanceBefore;
        logAfter[logCount] = balanceAfter;
        logCount++;
    }

    private void clearLog() {
        logCount = 0;
        for (int i = 0; i < LOG_LIMIT; i++) {
            logKinds[i] = null;
            logTexts[i] = null;
            logTxIds[i] = null;
            logBefore[i] = null;
            logAfter[i] = null;
        }
    }

    private String logJson(int limit) {
        StringBuilder json = new StringBuilder(256);
        json.append("[");
        int from = Math.max(0, logCount - limit);
        boolean first = true;
        for (int i = from; i < logCount; i++) {
            if (!first) json.append(",");
            json.append("{\"kind\":").append(quote(logKinds[i]))
                .append(",\"text\":").append(quote(logTexts[i]))
                .append(",\"txId\":").append(logTxIds[i] == null ? "null" : quote(logTxIds[i]));
            if (logBefore[i] != null && logAfter[i] != null) {
                json.append(",\"balanceBefore\":\"").append(logBefore[i]).append("\",\"balanceAfter\":\"").append(logAfter[i]).append("\"");
            }
            json.append("}");
            first = false;
        }
        return json.append("]").toString();
    }

    /** Current balance of one account as a plain string, or "?" when unreadable. */
    private String balanceOf(String accountId) {
        try {
            my.um.fop.model.Account[] accounts = ledger.accountList();
            for (int i = 0; i < accounts.length; i++) {
                if (accounts[i].id().equals(accountId)) return accounts[i].balance().toPlainString();
            }
        } catch (java.io.IOException ex) {
            return "?";
        }
        return "?";
    }

    /** Extracts one top-level string field from a flat JSON object without collections. */
    private static String extractJsonString(String json, String key) {
        String needle = "\"" + key + "\":\"";
        int start = json.indexOf(needle);
        if (start < 0) return null;
        start += needle.length();
        int end = json.indexOf('"', start);
        return end > start ? json.substring(start, end) : null;
    }
}
