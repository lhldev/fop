package my.um.fop.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.UUID;
import my.um.fop.exception.FinanceException;
import my.um.fop.util.FinanceInput;
import static my.um.fop.util.Json.quote;

/**
 * Director Mode engine for the scenario-based demo. A director event is staged, classified by
 * deterministic Java rules, and then either committed through the normal transaction path
 * (LedgerService.edit) or, for unusually large transfers, held for explicit user approval.
 * Nothing here touches the operator's own data: every action requires an active persona and
 * the ledger only ever points at the persona's isolated directory while one is loaded.
 *
 * The director shares the LEDGER object as its only monitor: LedgerService methods are
 * synchronized on the ledger and call personaChanged() while holding it, so a second lock here
 * would let a tick (director lock, then ledger lock) race a persona switch (ledger lock, then
 * director lock) into a deadlock. One shared monitor removes the ordering hazard completely;
 * the tick loop always sleeps outside the monitor so waits are never held.
 */
public final class DemoDirectorService {
    private static final int LOG_LIMIT = 100;
    private static final String AUTO_RECORD_LIMIT = "1,000";
    private static final long AUTOPLAY_INTERVAL_MS = 5000;

    private final LedgerService ledger;
    /** Single shared monitor (the ledger object) for all ledger+director state. */
    private final Object lock;
    private final DirectorLogEntry[] log = new DirectorLogEntry[LOG_LIMIT];
    private int logCount;
    private String activePersona;
    private boolean randomize;
    private boolean autoplay;
    private int scriptPosition;
    private String pendingEventId;
    private String pendingAmount;
    private boolean ticking;
    private int tickingHoldoff;
    /** Randomize preview: the index and amount chosen for the next event, or -1/null when unset. */
    private int nextRandomIndex = -1;
    private String nextRandomAmount;
    /** Event outcome history (drop-oldest, newest last) shown in the Director History zone. */
    private final DirectorOutcome[] history = new DirectorOutcome[LOG_LIMIT];
    private int historyCount;
    /** Last sequence number given to a history entry; never reset, so keys stay unique across personas. */
    private long outcomeSeq;
    /** Last outcome and amount of each script event (index = script index) in this demo session. */
    private final String[] eventOutcome = new String[16];
    private final String[] eventAmount = new String[16];
    /** Net balance movement per account caused by Director events, in first-seen order. */
    private final String[] netIds = new String[16];
    private final BigDecimal[] netAmounts = new BigDecimal[16];
    private int netCount;

    /** Checklist beats in display order; ticks come from the Java backend only. */
    private static final String[][] BEATS = {
        {"expense", "Add an expense by hand"},
        {"budget_blocked", "Hit a budget limit (HTTP 422)"},
        {"budget_override", "Save it with Force Override Budget Limit"},
        {"director_event", "Record a Director event"},
        {"approval", "Approve or reject the held transfer"},
        {"duitnow", "Send a DuitNow transfer by hand"},
        {"insights", "Open Insights"},
        {"assistant", "Get an answer from the Assistant"}
    };
    private final boolean[] beatDone = new boolean[BEATS.length];

    public DemoDirectorService(LedgerService ledger) {
        this(ledger, true);
    }

    /**
     * Test seam: pass startTimer = false to skip the daemon tick thread entirely (tests drive
     * the autoplay claim+step chain manually through stepForTest()); production code always
     * uses the 1-arg form above.
     */
    public DemoDirectorService(LedgerService ledger, boolean startTimer) {
        this.ledger = ledger;
        this.lock = ledger;
        if (!startTimer) return;
        Thread timer = new Thread("demo-director") {
            @Override public void run() {
                while (true) {
                    try {
                        Thread.sleep(1000);
                    } catch (InterruptedException e) {
                        return;
                    }
                    // A RuntimeException escaping one tick must never kill the
                    // "demo-director" thread: log it under the lock and keep serving ticks.
                    try {
                        tick();
                    } catch (RuntimeException ex) {
                        synchronized (lock) {
                            logLocked("director", "Director: autoplay tick crashed \u2014 " + ex, null, null, null);
                        }
                    }
                }
            }
        };
        // Daemon: a non-daemon timer would keep the JVM alive after main returns.
        timer.setDaemon(true);
        timer.start();
    }

    /** The fixed eight-event script for one persona (ids per DemoTemplateService.PERSONAS). */
    private static DirectorEvent[] scriptFor(String personaId) {
        switch (personaId) {
            case "student" -> {
                return new DirectorEvent[] {
                    new DirectorEvent("allowance_topup", "Allowance top-up", "INCOME", "Allowance", "300", "500", false, false),
                    new DirectorEvent("mamak_meal", "Mamak meal", "EXPENSE", "Food", "8", "20", false, false),
                    new DirectorEvent("grab_ride", "Grab ride", "EXPENSE", "Transport", "10", "35", false, false),
                    new DirectorEvent("ptptn_refund", "PTPTN refund transfer", "INCOME", "Other Income", "3000", "4500", true, false),
                    new DirectorEvent("textbook", "Second-hand textbook", "EXPENSE", "Education", "30", "90", false, false),
                    new DirectorEvent("duitnow_housemate", "DuitNow to housemate", "DUITNOW", "DuitNow Transfer", "15", "40", false, false),
                    new DirectorEvent("maxis_bill", "Maxis postpaid bill", "BILL", "Bills", "35", "50", false, false),
                    // Entertainment budget RM100 (current month) -> buster at RM250.
                    new DirectorEvent("gaming_splurge", "Gaming splurge", "EXPENSE", "Entertainment", "250", "250", false, true)
                };
            }
            case "freelancer" -> {
                return new DirectorEvent[] {
                    new DirectorEvent("invoice_paid", "Client invoice paid", "INCOME", "Freelance", "400", "1200", false, false),
                    new DirectorEvent("software_subscription", "Software subscription", "EXPENSE", "Software", "120", "180", false, false),
                    new DirectorEvent("coworking_daypass", "Coworking day pass", "EXPENSE", "Rent", "30", "60", false, false),
                    new DirectorEvent("retainer_transfer", "Retainer wire transfer", "INCOME", "Other Income", "3000", "4000", true, false),
                    new DirectorEvent("tax_setaside", "LHDN tax set-aside", "EXPENSE", "Tax Saving", "300", "500", false, false),
                    new DirectorEvent("duitnow_subcontractor", "DuitNow to subcontractor", "DUITNOW", "DuitNow Transfer", "200", "450", false, false),
                    new DirectorEvent("unifi_bill", "Unifi home fibre", "BILL", "Bills", "129", "149", false, false),
                    // Equipment budget RM500 (current month) -> buster at RM1300.
                    new DirectorEvent("new_laptop", "New MacBook Pro", "EXPENSE", "Equipment", "1300", "1300", false, true)
                };
            }
            case "investor" -> {
                return new DirectorEvent[] {
                    new DirectorEvent("dca_buy", "Monthly DCA buy", "EXPENSE", "DCA Investing", "300", "400", false, false),
                    new DirectorEvent("trading_fee", "Trading fee", "EXPENSE", "Trading Fees", "8", "25", false, false),
                    new DirectorEvent("dividend_credit", "Dividend credited", "INCOME", "Trading Profit", "60", "200", false, false),
                    new DirectorEvent("bonus_payout_transfer", "Bonus payout transfer", "INCOME", "Other Income", "3500", "5000", true, false),
                    new DirectorEvent("brokerage_topup", "Brokerage top-up", "EXPENSE", "Living Expenses", "100", "400", false, false),
                    new DirectorEvent("duitnow_brokerage", "DuitNow to brokerage", "DUITNOW", "DuitNow Transfer", "200", "400", false, false),
                    new DirectorEvent("tnb_bill", "TNB electricity", "BILL", "Bills", "60", "120", false, false),
                    // DCA Investing budget RM800 (current month) -> buster at RM1800.
                    new DirectorEvent("dip_buy_splurge", "Dip-buy splurge", "EXPENSE", "DCA Investing", "1800", "1800", false, true)
                };
            }
            default -> {
                // shopee-seller: the eight-event script (six original events plus a DuitNow and a bill event before the budget buster).
                return new DirectorEvent[] {
                    new DirectorEvent("shopee_payment", "New Shopee payment", "INCOME", "Sales", "120", "480", false, false),
                    new DirectorEvent("customer_refund", "Customer refund", "EXPENSE", "Refunds", "40", "90", false, false),
                    new DirectorEvent("unusual_transfer", "Unusual transfer", "INCOME", "Other Income", "3000", "5000", true, false),
                    new DirectorEvent("pay_supplier", "Pay supplier", "EXPENSE", "Stock", "200", "400", false, false),
                    new DirectorEvent("ads_spend", "Ads spend", "EXPENSE", "Ads", "80", "150", false, false),
                    new DirectorEvent("duitnow_packaging", "DuitNow to packaging supplier", "DUITNOW", "DuitNow Transfer", "150", "300", false, false),
                    new DirectorEvent("tnb_shop_bill", "TNB shop electricity", "BILL", "Bills", "120", "220", false, false),
                    // Fires WITHOUT the override flag so the backend rejects it with
                    // BudgetLimitExceededException, demonstrating the live 422 banner.
                    new DirectorEvent("budget_buster", "Over-budget spend", "EXPENSE", "Ads", "2500", "2500", false, true)
                };
            }
        }
    }
    /**
     * Test hook: a copy of the named persona's script so tests can read event ids, labels and
     * min/max amount ranges directly instead of parsing status JSON.
     */
    public DirectorEvent[] scriptForTest(String personaId) {
        DirectorEvent[] script = scriptFor(personaId);
        DirectorEvent[] copy = new DirectorEvent[script.length];
        for (int i = 0; i < script.length; i++) copy[i] = script[i];
        return copy;
    }

    /** Called by LedgerService whenever the active persona changes (activate/reset/restore). */
    public void personaChanged(String personaId, boolean reset) {
        synchronized (lock) {
            activePersona = personaId;
            // Every persona change resets the scenario state; the old log entries reference
            // transactions in the previous persona directory and must not linger.
            stopAutoplayLocked();
            scriptPosition = 0;
            clearPending();
            clearLog();
            clearOutcomeState();
            tickingHoldoff = 0;
            nextRandomIndex = -1;
            nextRandomAmount = null;
            for (int i = 0; i < beatDone.length; i++) beatDone[i] = false;
        }
    }

    /** Director state for GET /api/system/personas/director. */
    public String status() {
        synchronized (lock) {
            if (activePersona == null) {
                return "{\"active\":false,\"error\":\"No demo persona is active.\"}";
            }
            StringBuilder json = new StringBuilder(512);
            json.append("{\"active\":true,\"persona\":").append(quote(activePersona))
                .append(",\"autoplay\":").append(autoplay)
                .append(",\"randomize\":").append(randomize)
                .append(",\"scriptPosition\":").append(scriptPosition)
                .append(",\"events\":").append(scriptJson())
                .append(",\"nextEvent\":").append(nextEventPreview())
                .append(",\"pending\":").append(pendingJson())
                .append(",\"log\":").append(logJson(20))
                .append(",\"history\":").append(historyJson(20))
                .append(",\"accountNet\":").append(accountNetJson())
                .append(",\"checklist\":").append(checklistJson())
                .append(",\"checklistDone\":").append(checklistDoneCount())
                .append(",\"budgetHint\":").append(quote(budgetHintFor(activePersona)))
                .append("}");
            return json.toString();
        }
    }

    /** Full log for GET /api/system/personas/director/log. */
    public String fullLog() {
        synchronized (lock) {
            if (activePersona == null) {
                return "{\"active\":false,\"error\":\"No demo persona is active.\"}";
            }
            return "{\"active\":true,\"persona\":" + quote(activePersona) + ",\"log\":" + logJson(LOG_LIMIT) + "}";
        }
    }

    /** POST actions: trigger / next / autoplay / stop / randomize / approve / reject. */
    public String action(FinanceInput fields) throws java.io.IOException {
        String action = fields.get("action");
        if (action == null || action.isBlank()) throw new FinanceException(400, "Director action required.");
        synchronized (lock) {
            if (activePersona == null) {
                throw new FinanceException(422, "Director actions require an active demo persona.");
            }
            // Basic validation first: a malformed request must 400 WITHOUT rebuilding a stale
            // month (a rebuild wipes the persona's demo work, and a request that cannot run
            // anyway must never trigger that wipe).
            String autoplayOn = "autoplay".equals(action) ? fields.getBoolean("on") : null;
            switch (action) {
                case "trigger" -> {
                    String event = fields.get("event");
                    if (event == null || event.isBlank()) throw new FinanceException(400, "Trigger requires an \"event\" id.");
                }
                case "next", "stop" -> { }
                case "autoplay" -> {
                    if (!"true".equals(autoplayOn) && !"false".equals(autoplayOn)) {
                        throw new FinanceException(400, "Autoplay requires \"on\": true or false.");
                    }
                }
                case "randomize" -> {
                    if (fields.getBoolean("on") == null) throw new FinanceException(400, "Randomize requires \"on\": true or false.");
                }
                case "seen" -> {
                    String beat = fields.get("beat");
                    if (!"insights".equals(beat) && !"assistant".equals(beat)) throw new FinanceException(400, "Seen requires \"beat\": insights or assistant.");
                    markBeatLocked(beat);
                    return status();
                }
                default -> throw new FinanceException(400, "Unknown director action: " + action);
            }
            boolean keepAutoplay = !("stop".equals(action) || ("autoplay".equals(action) && "false".equals(autoplayOn)));
            if (ledger.activePersonaMonthStale()) {
                rebuildForNewMonthLocked(keepAutoplay);
                // "trigger" and "next" deliberately do not fire on the rebuilt month: the
                // user sees the fresh state and clicks again. Every other action (autoplay,
                // stop, randomize) must fall through and apply to the rebuilt persona.
                if ("trigger".equals(action) || "next".equals(action)) {
                    return status();
                }
            }
            switch (action) {
                case "trigger" -> {
                    String event = fields.get("event");
                    if (event == null || event.isBlank()) throw new FinanceException(400, "Trigger requires an \"event\" id.");
                    String eventId = event.trim();
                    // Only the event the script is waiting on advances it; firing any other tile
                    // leaves the next event in place so Next event still plays it.
                    boolean isNext = eventId.equals(eventAt(scriptPosition).id());
                    return trigger(eventId, isNext);
                }
                case "next" -> {
                    DirectorEvent event = eventAt(scriptPosition);
                    String amount = amountFor(event);
                    // D7: the approval-gate 409 must fire BEFORE the script advances, so a
                    // blocked next does not consume the scripted position.
                    if (event.needsApproval() && pendingEventId != null) {
                        throw new FinanceException(409, "Another transfer is already waiting for approval. Approve or reject it first.");
                    }
                    advanceScript();
                    return fire(event, amount);
                }
                case "autoplay" -> {
                    String on = fields.getBoolean("on");
                    if ("true".equals(on)) {
                        startAutoplayLocked();
                    } else if ("false".equals(on)) {
                        stopAutoplayLocked();
                    } else {
                        throw new FinanceException(400, "Autoplay requires \"on\": true or false.");
                    }
                }
                case "stop" -> stopAutoplayLocked();
                case "randomize" -> {
                    String on = fields.getBoolean("on");
                    if (on == null) throw new FinanceException(400, "Randomize requires \"on\": true or false.");
                    randomize = "true".equals(on);
                    nextRandomIndex = -1;
                    nextRandomAmount = null;
                    logLocked("director", "Director: randomize " + (randomize ? "on \u2014 events shuffle and amounts vary" : "off \u2014 deterministic script"), null, null, null);
                }
                default -> throw new FinanceException(400, "Unknown director action: " + action);
            }
            return status();
        }
    }

    /** Approves the pending unusual transfer: commits it through the normal transaction path. */
    public String approve() throws java.io.IOException {
        synchronized (lock) {
            if (pendingEventId == null) throw new FinanceException(422, "Nothing is waiting for approval.");
            DirectorEvent event = findEvent(pendingEventId);
            String amount = pendingAmount;
            logLocked("approved", "Approved: you accepted the " + event.label().toLowerCase() + " \u2014 recording it now", null, null, null);
            markBeatLocked("approval");
            // The held entry is replaced by whatever commit() records (recorded/refused/failed).
            removeHeldLocked(event.id());
            try {
                return commit(event, amount);
            } catch (FinanceException e) {
                throw e; // commit() already recorded refused/failed for these
            } catch (java.io.IOException | RuntimeException e) {
                addHistoryLocked(outcomeFor(event, null, amount, "failed", null, "Could not record: " + e.getMessage()));
                recordOutcomeLocked(event, amount, "failed");
                throw e;
            } finally {
                // A failed commit must never leave the event stuck pending.
                clearPending();
                if (autoplay && activePersona != null) ticking = true;
            }
        }
    }

    /** Rejects the pending unusual transfer: discarded, nothing committed. */
    public String reject() {
        synchronized (lock) {
            if (pendingEventId == null) throw new FinanceException(422, "Nothing is waiting for approval.");
            logLocked("rejected", "Rejected: discarded \u2014 nothing was recorded, the ledger is unchanged", null, null, null);
            markBeatLocked("approval");
            DirectorEvent rejectedEvent = findEvent(pendingEventId);
            rejectHeldLocked(pendingEventId);
            recordOutcomeLocked(rejectedEvent, pendingAmount, "rejected");
            clearPending();
            if (autoplay && activePersona != null) ticking = true;
            return status();
        }
    }

    private String trigger(String eventId, boolean advance) throws java.io.IOException {
        DirectorEvent event = findEvent(eventId);
        // Manual trigger: with randomize on, draw a fresh random amount WITHOUT touching the
        // cached preview (the preview still names the scripted next event); with randomize off,
        // the deterministic mid-point. The 409 gate fires before the script advances.
        String amount = randomize ? randomAmount(event) : event.mid().toPlainString();
        if (event.needsApproval() && pendingEventId != null) {
            throw new FinanceException(409, "Another transfer is already waiting for approval. Approve or reject it first.");
        }
        if (advance) {
            advanceScript();
        }
        return fire(event, amount);
    }

    /** Advances the script position and forgets the randomize preview so the next one is fresh. */
    private void advanceScript() {
        scriptPosition = (scriptPosition + 1) % scriptFor(activePersona).length;
        nextRandomIndex = -1;
        nextRandomAmount = null;
    }

    /** Fires one event through the agent pipeline: classify, then commit or hold for approval.
     * The amount is drawn by the caller (amountFor for scripted previews, randomAmount for
     * manual triggers) so the previewed and fired amounts always agree. */
    private String fire(DirectorEvent event, String amount) throws java.io.IOException {
        if (event.needsApproval()) {
            if (pendingEventId != null) {
                // The approval gate: only one unusual transfer may wait at a time; otherwise the
                // second one would silently bypass the approval step and record straight away.
                throw new FinanceException(409, "Another transfer is already waiting for approval. Approve or reject it first.");
            }
            stagePending(event, amount);
            return status();
        }
        return commit(event, amount);
    }

    private String commit(DirectorEvent event, String amount) throws java.io.IOException {
        String category = event.category();
        String accountId = accountIdFor(event);
        String balanceBefore = balanceOf(accountId);
        String result;
        try {
            if ("DUITNOW".equals(event.type()) || "BILL".equals(event.type())) {
                // Banking events go through the real duitNowTransfer/payBill ledger paths (no
                // description: Java builds "DuitNow to <payee>" / "<BILLER> bill").
                FinanceInput input = new FinanceInput("{\"accountId\":\"" + accountId + "\",\"amount\":\"" + amount
                    + "\",\"date\":\"" + java.time.LocalDate.now() + "\",\"allowOverBudget\":true, " + bankingFieldsFor(event) + "}");
                result = ledger.directorBanking("DUITNOW".equals(event.type()) ? "duitNowTransfer" : "payBill", input);
            } else {
                String description = descriptionFor(event, amount);
                // The budget buster intentionally omits the override flag so the backend rejects it.
                boolean override = !event.budgetBuster();
                FinanceInput input = new FinanceInput("{\"accountId\":\"" + accountId + "\",\"type\":\"" + event.type()
                    + "\",\"category\":\"" + category + "\",\"amount\":\"" + amount + "\",\"date\":\"" + java.time.LocalDate.now() + "\""
                    + ",\"description\":" + quote(description) + ",\"allowOverBudget\":" + override + "}");
                result = ledger.directorCommit(input);
            }
            String txId = extractJsonString(result, "id");
            String balanceAfter = balanceOf(accountId);
            logLocked("event", "Event: " + event.label() + " RM" + amount, txId, balanceBefore, balanceAfter);
            logLocked("recorded", "Recorded: classified as " + category + " \u2192 entered the demo ledger ("
                + accountName(accountId) + ", balance RM" + balanceBefore + " \u2192 RM" + balanceAfter + ")", txId, null, null);
            addHistoryLocked(outcomeFor(event, accountId, amount, "recorded", txId, null));
            recordOutcomeLocked(event, amount, "recorded");
            if (balanceBefore != null && balanceAfter != null) {
                try {
                    addNetLocked(accountId, new BigDecimal(balanceAfter).subtract(new BigDecimal(balanceBefore)));
                } catch (NumberFormatException unreadable) {
                    // A "?" balance (unreadable ledger) simply contributes no net movement.
                }
            }
            markBeatLocked("director_event");
            return result;
        } catch (my.um.fop.exception.BudgetLimitExceededException ex) {
            // The intended outcome for the buster: the live 422 exception is the demo.
            logLocked("event", "Event: " + event.label() + " RM" + amount, null, null, null);
            logLocked("rejected", "Rejected: the backend refused the expense \u2014 monthly limit exceeded for " + category
                + ". This is the live BudgetLimitExceededException (HTTP 422) shown in the banner above.", null, null, null);
            addHistoryLocked(outcomeFor(event, accountId, amount, "refused", null,
                "Over the " + category + " budget (HTTP 422)"));
            recordOutcomeLocked(event, amount, "refused");
            throw ex;
        } catch (FinanceException ex) {
            logLocked("event", "Event: " + event.label() + " RM" + amount + " \u2014 rejected by backend: " + ex.getMessage(), null, null, null);
            addHistoryLocked(outcomeFor(event, accountId, amount, "failed", null, ex.getMessage()));
            recordOutcomeLocked(event, amount, "failed");
            throw ex;
        }
    }

    private void stagePending(DirectorEvent event, String amount) {
        pendingEventId = event.id();
        pendingAmount = amount;
        String heldAccountId;
        try {
            heldAccountId = accountIdFor(event);
        } catch (FinanceException unresolved) {
            heldAccountId = null;
        }
        addHistoryLocked(outcomeFor(event, heldAccountId, amount, "held", null, null));
        recordOutcomeLocked(event, amount, "held");
        logLocked("event", "Event: " + event.label() + " RM" + amount, null, null, null);
        logLocked("pending", "Pending: the amount exceeds the auto-record limit (RM" + AUTO_RECORD_LIMIT
            + "), so it is paused for approval \u2014 not recorded yet", null, null, null);
    }

    private void clearPending() {
        pendingEventId = null;
        pendingAmount = null;
    }

    private void startAutoplayLocked() {
        autoplay = true;
        ticking = true;
        logLocked("director", "Director: autoplay on (" + (AUTOPLAY_INTERVAL_MS / 1000) + "s per event)", null, null, null);
    }

    private void stopAutoplayLocked() {
        if (autoplay) logLocked("director", "Director: autoplay off", null, null, null);
        autoplay = false;
        ticking = false;
    }

    /** Timer tick: fires one event per interval while autoplay is on and a persona is active. */
    private void tick() {
        if (!claimAutoplayTick()) return;
        try {
            // Wait out the interval first; re-arm only when autoplay survived the whole wait.
            long deadline = System.currentTimeMillis() + AUTOPLAY_INTERVAL_MS;
            while (System.currentTimeMillis() < deadline) {
                Thread.sleep(250);
                synchronized (lock) {
                    if (!autoplay || activePersona == null) return;
                }
            }
            stepAutoplayTick();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Claims the single autoplay tick chain: the winner clears {@code ticking} (a tick and a
     * test step can never run the same step twice), anyone else returns false. Shared by the
     * real timer tick and stepForTest() so the two paths can never drift apart.
     */
    private boolean claimAutoplayTick() {
        synchronized (lock) {
            if (!ticking) return false;
            ticking = false;
            return true;
        }
    }

    /** One post-wait autoplay step: month-stale guard first, then the scripted event. */
    private void stepAutoplayTick() {
        synchronized (lock) {
            if (!autoplay || activePersona == null) return;
            if (ledger.activePersonaMonthStale()) {
                try {
                    rebuildForNewMonthLocked(true);
                } catch (Exception ex) {
                    logLocked("director", "Director: new-month rebuild failed \u2014 " + ex.getMessage(), null, null, null);
                    // A failed rebuild must not end autoplay while status still reports
                    // autoplay:true; re-arm so the next step retries the rebuild.
                    if (autoplay && activePersona != null) ticking = true;
                }
                return;
            }
            autoplayStepLocked();
        }
    }

    /**
     * Test hook: exactly one tick() claim+step without the 5 s wait. Returns false when there
     * is no live tick chain to claim (autoplay off, or a re-arm path was deleted), so tests can
     * assert that every re-arm (post-fire, holdoff, approve, reject) really keeps autoplay alive.
     */
    public boolean stepForTest() {
        if (!claimAutoplayTick()) return false;
        stepAutoplayTick();
        return true;
    }

    /** One autoplay step: fire the scripted next event, or hold while one waits for approval.
     * The month-stale rebuild already happened in stepAutoplayTick() before this runs. */
    private void autoplayStepLocked() {
        // Autoplay pauses while a transfer waits for approval so the pending state stays unambiguous.
        if (pendingEventId != null) {
            if (tickingHoldoff++ % 20 == 0) {
                logLocked("director", "Autoplay paused: an event is waiting for your approval", null, null, null);
            }
            ticking = true;
            return;
        }
        DirectorEvent event = eventAt(scriptPosition);
        String amount = amountFor(event);
        advanceScript();
        try {
            fire(event, amount);
        } catch (Exception ex) {
            logLocked("director", "Director: autoplay event failed \u2014 " + ex.getMessage(), null, null, null);
        }
        // Re-arm after the event fired; a staged approval re-arms itself via
        // approve()/reject() so autoplay never stops for good after a decision.
        if (autoplay && activePersona != null) ticking = true;
    }

    // ---------- helpers ----------

    private DirectorEvent eventAt(int position) {
        DirectorEvent[] script = scriptFor(activePersona);
        if (randomize) {
            // The preview and the fired event must agree: pick once and remember it.
            if (nextRandomIndex < 0) {
                nextRandomIndex = (int) (Math.abs(UUID.randomUUID().getLeastSignificantBits()) % script.length);
            }
            return script[nextRandomIndex];
        }
        return script[position % script.length];
    }

    private String nextEventPreview() {
        DirectorEvent event = eventAt(scriptPosition);
        String about = "RM" + amountFor(event);
        if (event.needsApproval()) about += " (needs approval)";
        return "{\"id\":" + quote(event.id()) + ",\"label\":" + quote(event.label()) + ",\"about\":" + quote(about) + "}";
    }

    /**
     * A month passed since the persona was activated: re-activate it (same ledger lock, so the
     * call is reentrant) which re-shifts the template to the new month and resets director
     * state, then log the rebuild and return the fresh status. Never fires an event itself.
     * keepAutoplay is false when the action that triggered the rebuild is stop or
     * autoplay-off: no "autoplay continues" line is logged and the chain is not re-armed.
     */
    private String rebuildForNewMonthLocked(boolean keepAutoplay) throws java.io.IOException {
        // activatePersona() resets all director state via personaChanged(); remember the
        // toggles so a month rollover during autoplay or randomize does not end the demo.
        boolean wasAutoplay = autoplay;
        boolean wasRandom = randomize;
        ledger.activatePersona(activePersona);
        randomize = wasRandom;
        if (wasAutoplay) {
            autoplay = true;
            if (keepAutoplay) {
                ticking = true;
                logLocked("director", "Director: autoplay continues in the new month", null, null, null);
            }
        }
        logLocked("director", "Director: new month \u2014 the demo was rebuilt with dates moved to "
            + YearMonth.now(), null, null, null);
        return status();
    }

    /** Cached amount for the previewed next event; the cache is cleared only in
     * advanceScript(), on randomize toggle and on persona change. */
    private String amountFor(DirectorEvent event) {
        if (!randomize) {
            return event.mid().toPlainString();
        }
        // With randomize on the amount is chosen once per staged event, so the preview
        // shows exactly the amount that will fire.
        if (nextRandomAmount == null) {
            nextRandomAmount = randomAmount(event);
        }
        return nextRandomAmount;
    }

    /** Pure random draw within the event range; never touches the preview cache. */
    private String randomAmount(DirectorEvent event) {
        BigDecimal min = event.min();
        BigDecimal span = event.max().subtract(min);
        long bits = Math.abs(UUID.randomUUID().getMostSignificantBits());
        BigDecimal fraction = new BigDecimal(Long.toString(bits % 101)).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
        return min.add(span.multiply(fraction)).setScale(2, RoundingMode.HALF_UP).toPlainString();
    }
    /** The account the event applies to: first account of the active persona ledger. */
    private String accountIdFor(DirectorEvent event) {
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

    /** Extra JSON fields (payee/biller identity) one banking Director event commits through. */
    private static String bankingFieldsFor(DirectorEvent event) {
        return switch (event.id()) {
            case "duitnow_housemate" -> "\"payeeId\":\"SP02\"";
            case "duitnow_packaging" -> "\"payeeId\":\"BP02\"";
            case "duitnow_subcontractor" -> "\"payeeId\":\"FP02\"";
            case "duitnow_brokerage" -> "\"payeeId\":\"VP01\"";
            case "maxis_bill" -> "\"biller\":\"MAXIS\",\"billAccountNo\":\"0123456789\"";
            case "tnb_shop_bill", "tnb_bill" -> "\"biller\":\"TNB\",\"billAccountNo\":\"220012345678\"";
            case "unifi_bill" -> "\"biller\":\"UNIFI\",\"billAccountNo\":\"1000234567\"";
            default -> throw new IllegalStateException("No banking fields for " + event.id());
        };
    }

    private static String descriptionFor(DirectorEvent event, String amount) {
        return switch (event.id()) {
            case "shopee_payment" -> "Shopee customer payment";
            case "customer_refund" -> "Refund to customer";
            case "unusual_transfer" -> "Unusually large incoming transfer";
            case "pay_supplier" -> "Supplier payment";
            case "ads_spend" -> "Shopee ads campaign";
            default -> event.label();
        };
    }

    /** Searches the ACTIVE persona script; unknown ids keep the existing 404 behaviour. */
    private DirectorEvent findEvent(String eventId) {
        DirectorEvent[] script = scriptFor(activePersona);
        for (int i = 0; i < script.length; i++) {
            if (script[i].id().equals(eventId)) return script[i];
        }
        throw new FinanceException(404, "Unknown director event: " + eventId);
    }

    private String pendingJson() {
        if (pendingEventId == null) return "null";
        DirectorEvent event = findEvent(pendingEventId);
        return "{\"id\":" + quote(pendingEventId) + ",\"label\":" + quote(event.label())
            + ",\"amount\":\"" + pendingAmount + "\",\"source\":\"simulated event\"}";
    }

    /** The active persona script as the GUI trigger-button list (plain labels, no emoji). */
    private String scriptJson() {
        DirectorEvent[] script = scriptFor(activePersona);
        // Resolve the next event once: with randomize on these calls fill the preview cache.
        DirectorEvent next = eventAt(scriptPosition);
        String nextAmount = amountFor(next);
        StringBuilder json = new StringBuilder(512);
        json.append("[");
        for (int i = 0; i < script.length; i++) {
            if (i > 0) json.append(",");
            String id = script[i].id();
            String status;
            if (id.equals(pendingEventId)) {
                status = "held";
            } else if (id.equals(next.id())) {
                status = "next";
            } else if (i < eventOutcome.length && eventOutcome[i] != null) {
                status = eventOutcome[i];
            } else {
                status = "queued";
            }
            String amount;
            if (i < eventAmount.length && eventAmount[i] != null) {
                amount = eventAmount[i];
            } else if (id.equals(next.id())) {
                amount = nextAmount;
            } else {
                amount = script[i].mid().toPlainString();
            }
            json.append("{\"id\":").append(quote(id))
                .append(",\"label\":").append(quote(script[i].label()))
                .append(",\"needsApproval\":").append(script[i].needsApproval())
                .append(",\"budgetBuster\":").append(script[i].budgetBuster())
                .append(",\"type\":").append(quote(script[i].type()))
                .append(",\"category\":").append(quote(script[i].category()))
                .append(",\"min\":").append(quote(script[i].min().toPlainString()))
                .append(",\"max\":").append(quote(script[i].max().toPlainString()))
                .append(",\"amount\":").append(quote(amount))
                .append(",\"status\":").append(quote(status))
                .append("}");
        }
        return json.append("]").toString();
    }

    // ---------- outcome history ----------

    private static String nowHhMm() {
        LocalTime t = LocalTime.now();
        return String.format("%02d:%02d", t.getHour(), t.getMinute());
    }

    private DirectorOutcome outcomeFor(DirectorEvent event, String accountId, String amount,
                                       String outcome, String txId, String message) {
        outcomeSeq++;
        return new DirectorOutcome(outcomeSeq, event.id(), event.label(), event.type(), event.category(), accountId,
            amount, outcome, txId, nowHhMm(), message);
    }

    /** Drop-oldest append, same pattern as logLocked. */
    private void addHistoryLocked(DirectorOutcome o) {
        if (historyCount == LOG_LIMIT) {
            for (int i = 0; i < historyCount - 1; i++) {
                history[i] = history[i + 1];
            }
            historyCount--;
            history[historyCount] = null;
        }
        history[historyCount] = o;
        historyCount++;
    }

    /** Index of the newest "held" history entry for the event, or -1. */
    private int newestHeldIndexLocked(String eventId) {
        for (int i = historyCount - 1; i >= 0; i--) {
            if ("held".equals(history[i].outcome()) && history[i].eventId().equals(eventId)) return i;
        }
        return -1;
    }

    /** Removes the newest held entry for the event, shifting later entries left. */
    private void removeHeldLocked(String eventId) {
        int idx = newestHeldIndexLocked(eventId);
        if (idx < 0) return;
        for (int i = idx; i < historyCount - 1; i++) {
            history[i] = history[i + 1];
        }
        historyCount--;
        history[historyCount] = null;
    }

    /** Replaces the newest held entry for the event with an identical "rejected" one. */
    private void rejectHeldLocked(String eventId) {
        int idx = newestHeldIndexLocked(eventId);
        if (idx < 0) return;
        history[idx] = history[idx].withOutcome("rejected", "Rejected by you, nothing recorded");
    }

    /** Remembers the last outcome and amount of one script event for the script tiles. */
    private void recordOutcomeLocked(DirectorEvent e, String amount, String outcome) {
        DirectorEvent[] script = scriptFor(activePersona);
        for (int i = 0; i < script.length && i < eventOutcome.length; i++) {
            if (script[i].id().equals(e.id())) {
                eventOutcome[i] = outcome;
                eventAmount[i] = amount;
                return;
            }
        }
    }

    /** Adds a signed balance movement to the account's slot, creating the slot if needed. */
    private void addNetLocked(String accountId, BigDecimal delta) {
        if (accountId == null) return;
        for (int i = 0; i < netCount; i++) {
            if (netIds[i].equals(accountId)) {
                netAmounts[i] = netAmounts[i].add(delta);
                return;
            }
        }
        if (netCount == netIds.length) return;
        netIds[netCount] = accountId;
        netAmounts[netCount] = delta;
        netCount++;
    }

    private void clearOutcomeState() {
        for (int i = 0; i < history.length; i++) history[i] = null;
        historyCount = 0;
        for (int i = 0; i < eventOutcome.length; i++) {
            eventOutcome[i] = null;
            eventAmount[i] = null;
        }
        for (int i = 0; i < netIds.length; i++) {
            netIds[i] = null;
            netAmounts[i] = null;
        }
        netCount = 0;
    }

    /** History entries newest first, at most {@code limit}. */
    private String historyJson(int limit) {
        StringBuilder json = new StringBuilder(256);
        json.append("[");
        int shown = 0;
        for (int i = historyCount - 1; i >= 0 && shown < limit; i--) {
            DirectorOutcome o = history[i];
            if (shown > 0) json.append(",");
            json.append("{\"seq\":").append(o.seq())
                .append(",\"eventId\":").append(quote(o.eventId()))
                .append(",\"label\":").append(quote(o.label()))
                .append(",\"type\":").append(quote(o.type()))
                .append(",\"category\":").append(quote(o.category()))
                .append(",\"accountId\":").append(o.accountId() == null ? "null" : quote(o.accountId()))
                .append(",\"amount\":").append(quote(o.amount()))
                .append(",\"outcome\":").append(quote(o.outcome()))
                .append(",\"txId\":").append(o.txId() == null ? "null" : quote(o.txId()))
                .append(",\"time\":").append(quote(o.time()))
                .append(",\"message\":").append(o.message() == null ? "null" : quote(o.message()))
                .append("}");
            shown++;
        }
        return json.append("]").toString();
    }

    /** Signed net movement per account caused by Director events, in slot order. */
    private String accountNetJson() {
        StringBuilder json = new StringBuilder(64);
        json.append("[");
        for (int i = 0; i < netCount; i++) {
            if (i > 0) json.append(",");
            json.append("{\"accountId\":").append(quote(netIds[i]))
                .append(",\"amount\":").append(quote(netAmounts[i].toPlainString()))
                .append("}");
        }
        return json.append("]").toString();
    }

    /** Marks one checklist beat done; called by LedgerService and the "seen" action. */
    public void markBeat(String beat) {
        synchronized (lock) {
            markBeatLocked(beat);
        }
    }

    private void markBeatLocked(String beat) {
        if (activePersona == null) return;
        for (int i = 0; i < BEATS.length; i++) {
            if (BEATS[i][0].equals(beat)) {
                beatDone[i] = true;
                return;
            }
        }
        throw new IllegalArgumentException("Unknown checklist step: " + beat);
    }

    /** Checklist rows in BEATS order with their done flags. */
    private String checklistJson() {
        StringBuilder json = new StringBuilder(256);
        json.append("[");
        for (int i = 0; i < BEATS.length; i++) {
            if (i > 0) json.append(",");
            json.append("{\"id\":").append(quote(BEATS[i][0]))
                .append(",\"label\":").append(quote(BEATS[i][1]))
                .append(",\"done\":").append(beatDone[i])
                .append("}");
        }
        return json.append("]").toString();
    }

    private int checklistDoneCount() {
        int done = 0;
        for (int i = 0; i < BEATS.length; i++) if (beatDone[i]) done++;
        return done;
    }

    /** Over-budget expense suggestion shown next to the checklist. */
    private static String budgetHintFor(String personaId) {
        return switch (personaId) {
            case "student" -> "Try Entertainment RM150 (budget RM100).";
            case "shopee-seller" -> "Try Ads RM350 (budget RM300).";
            case "freelancer" -> "Try Equipment RM600 (budget RM500).";
            case "investor" -> "Try Trading Fees RM60 (budget RM60, RM18 already spent).";
            default -> "";
        };
    }

    /** Adds one structured timeline entry; kind drives the GUI styling and icon. */
    private void logLocked(String kind, String text, String txId, String balanceBefore, String balanceAfter) {
        if (logCount == LOG_LIMIT) {
            // Drop-oldest: left-shift the plain array and null the vacated tail slot.
            for (int i = 0; i < logCount - 1; i++) {
                log[i] = log[i + 1];
            }
            logCount--;
            log[logCount] = null;
        }
        log[logCount] = new DirectorLogEntry(kind, LocalTime.now().withNano(0) + " \u00b7 " + text,
            txId, balanceBefore, balanceAfter);
        logCount++;
    }

    private void clearLog() {
        logCount = 0;
        for (int i = 0; i < LOG_LIMIT; i++) {
            log[i] = null;
        }
    }

    private String logJson(int limit) {
        StringBuilder json = new StringBuilder(256);
        json.append("[");
        int from = Math.max(0, logCount - limit);
        boolean first = true;
        for (int i = from; i < logCount; i++) {
            if (!first) json.append(",");
            json.append("{\"kind\":").append(quote(log[i].kind()))
                .append(",\"text\":").append(quote(log[i].text()))
                .append(",\"txId\":").append(log[i].txId() == null ? "null" : quote(log[i].txId()));
            if (log[i].balanceBefore() != null && log[i].balanceAfter() != null) {
                json.append(",\"balanceBefore\":\"").append(log[i].balanceBefore())
                    .append("\",\"balanceAfter\":\"").append(log[i].balanceAfter()).append("\"");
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
