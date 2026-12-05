package my.um.fop.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalTime;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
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
        {"ads_spend", "Ads spend", "EXPENSE", "Ads", "80", "150", "false"}
    };

    private static final int LOG_LIMIT = 100;
    private static final long[] SPEEDS_MS = {20000, 12000, 5000};

    private final LedgerService ledger;
    private final String[] logLines = new String[LOG_LIMIT];
    private int logCount;
    private String activePersona;
    private boolean randomize;
    private boolean autoplay;
    private int speedIndex = 1;
    private int scriptPosition;
    private String pendingEventId;
    private String pendingAmount;
    private final ScheduledExecutorService timer =
        Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "demo-director");
            return thread;
        });
    private final AtomicBoolean ticking = new AtomicBoolean(false);
    private int tickingHoldoff;

    public DemoDirectorService(LedgerService ledger) {
        this.ledger = ledger;
        timer.scheduleAtFixedRate(this::tick, 1, 1, TimeUnit.SECONDS);
    }

    /** Called by LedgerService whenever the active persona changes (activate/reset/restore). */
    public synchronized void personaChanged(String personaId, boolean reset) {
        activePersona = personaId;
        // Any persona switch interrupts the running wait chain; it exits on the next 250ms poll.
        if (personaId == null || reset) {
            stopAutoplay();
            scriptPosition = 0;
            clearPending();
            if (reset) clearLog();
        }
    }

    /** Director state for GET /api/system/personas/director. */
    public synchronized String status() {
        if (activePersona == null) {
            return "{\"active\":false,\"error\":\"No demo persona is active.\"}";
        }
        StringBuilder json = new StringBuilder(512);
        json.append("{\"active\":true,\"persona\":").append(quote(activePersona))
            .append(",\"autoplay\":").append(autoplay)
            .append(",\"speedMs\":").append(SPEEDS_MS[speedIndex])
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
                    applySpeed(fields.get("speedMs"));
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
                log("Director: randomize " + (randomize ? "on — events shuffle and amounts vary" : "off — deterministic script"));
            }
            default -> throw new FinanceException(400, "Unknown director action: " + action);
        }
        return status();
    }

    /** Approves the pending unusual transfer: commits it through the normal transaction path. */
    public synchronized String approve() throws java.io.IOException {
        if (pendingEventId == null) throw new FinanceException(422, "Nothing is waiting for approval.");
        String[] event = findEvent(pendingEventId);
        log("Approved: you accepted the " + event[1].toLowerCase() + " — now recording it");
        String result = commit(event, pendingAmount);
        clearPending();
        return result;
    }

    /** Rejects the pending unusual transfer: discarded, nothing committed. */
    public synchronized String reject() {
        if (pendingEventId == null) throw new FinanceException(422, "Nothing is waiting for approval.");
        log("Rejected: the unusual transfer was discarded — the ledger was never changed");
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
        FinanceInput input = new FinanceInput("{\"accountId\":\"" + accountId + "\",\"type\":\"" + event[2]
            + "\",\"category\":\"" + category + "\",\"amount\":\"" + amount + "\",\"date\":\"" + java.time.LocalDate.now() + "\""
            + ",\"description\":" + quote(description) + ",\"allowOverBudget\":true}");
        try {
            String result = ledger.directorCommit(input);
            log("Event: " + event[1] + " RM" + amount);
            log("Recorded: classified as " + category + " → entered the demo ledger (" + accountName(accountId) + ")");
            return result;
        } catch (FinanceException ex) {
            log("Event: " + event[1] + " RM" + amount + " — rejected by backend: " + ex.getMessage());
            throw ex;
        }
    }

    private void stagePending(String[] event, String amount) {
        pendingEventId = event[0];
        pendingAmount = amount;
        log("Event: " + event[1] + " RM" + amount);
        log("Pending: too large to auto-record — waiting for your approval (nothing entered the ledger yet)");
    }

    private void clearPending() {
        pendingEventId = null;
        pendingAmount = null;
    }

    private synchronized void startAutoplay() {
        autoplay = true;
        ticking.set(true);
        log("Director: autoplay on (" + (SPEEDS_MS[speedIndex] / 1000) + "s per event)");
    }

    /** Maps a requested speed in milliseconds onto the closest supported speed slot. */
    private void applySpeed(String speedMs) {
        if (speedMs == null || speedMs.isBlank()) return;
        long requested;
        try {
            requested = Long.parseLong(speedMs.trim());
        } catch (NumberFormatException ex) {
            throw new FinanceException(400, "speedMs must be a number of milliseconds.");
        }
        int best = 0;
        long bestGap = Long.MAX_VALUE;
        for (int i = 0; i < SPEEDS_MS.length; i++) {
            long gap = Math.abs(SPEEDS_MS[i] - requested);
            if (gap < bestGap) {
                bestGap = gap;
                best = i;
            }
        }
        speedIndex = best;
    }

    private synchronized void stopAutoplay() {
        if (autoplay) log("Director: autoplay off");
        autoplay = false;
    }

    /** Timer tick: fires one event per speed interval while autoplay is on and a persona is active. */
    private void tick() {
        if (!ticking.compareAndSet(true, false)) return;
        try {
            // Wait out the interval first; re-arm only when autoplay survived the whole wait.
            long deadline = System.currentTimeMillis() + SPEEDS_MS[speedIndex];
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
                            log("Autoplay paused: an event is waiting for your approval");
                        }
                        ticking.set(true);
                        return;
                    }
                    String[] event = eventAt(scriptPosition);
                    scriptPosition = (scriptPosition + 1) % EVENTS.length;
                    try {
                        fire(event);
                    } catch (Exception ex) {
                        log("Director: autoplay event failed — " + ex.getMessage());
                    }
                    // Re-arm only after the event fired, so exactly one tick chain ever runs.
                    if (autoplay && activePersona != null && pendingEventId == null) ticking.set(true);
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
            + ",\"amount\":\"" + pendingAmount + "\"}";
    }

    private void log(String line) {
        String stamped = LocalTime.now().withNano(0) + " · " + line;
        if (logCount == LOG_LIMIT) {
            for (int i = 0; i < LOG_LIMIT - 1; i++) logLines[i] = logLines[i + 1];
            logCount--;
        }
        logLines[logCount++] = stamped;
    }

    private void clearLog() {
        logCount = 0;
        for (int i = 0; i < LOG_LIMIT; i++) logLines[i] = null;
    }

    private String logJson(int limit) {
        StringBuilder json = new StringBuilder(256);
        json.append("[");
        int from = Math.max(0, logCount - limit);
        boolean first = true;
        for (int i = from; i < logCount; i++) {
            if (!first) json.append(",");
            json.append(quote(logLines[i]));
            first = false;
        }
        return json.append("]").toString();
    }
}
