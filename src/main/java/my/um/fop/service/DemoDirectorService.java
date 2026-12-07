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
    private static final long AUTOPLAY_INTERVAL_MS = 12000;

    /** Single shared monitor (the ledger object) for all ledger+director state. */
    private final LedgerService ledger;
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

    public DemoDirectorService(LedgerService ledger) {
        this(ledger, true);
    }

    /**
     * Test seam: pass startTimer = false to skip the daemon tick thread entirely (tests drive
     * the autoplay claim+step chain manually through stepForTest()); production code always
     * uses the 1-arg form above.
     */
    public DemoDirectorService(LedgerService ledger, boolean startTimer) {
        this.lock = ledger;
        this.ledger = ledger;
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

    /** The fixed six-event script for one persona (ids per DemoTemplateService.PERSONAS). */
    private static DirectorEvent[] scriptFor(String personaId) {
        switch (personaId) {
            case "student" -> {
                return new DirectorEvent[] {
                    new DirectorEvent("allowance_topup", "Allowance top-up", "INCOME", "Allowance", "300", "500", false, false),
                    new DirectorEvent("mamak_meal", "Mamak meal", "EXPENSE", "Food", "8", "20", false, false),
                    new DirectorEvent("grab_ride", "Grab ride", "EXPENSE", "Transport", "10", "35", false, false),
                    new DirectorEvent("ptptn_refund", "PTPTN refund transfer", "INCOME", "Other Income", "3000", "4500", true, false),
                    new DirectorEvent("textbook", "Second-hand textbook", "EXPENSE", "Education", "30", "90", false, false),
                    // Entertainment budget RM100 (current month) -> buster at RM250.
                    new DirectorEvent("gaming_splurge", "Gaming splurge", "EXPENSE", "Entertainment", "250", "250", false, true)
                };
            }
            case "fresh-graduate" -> {
                return new DirectorEvent[] {
                    new DirectorEvent("salary_credit", "Salary credited", "INCOME", "Salary", "4200", "4200", false, false),
                    new DirectorEvent("rent_payment", "Rent payment", "EXPENSE", "Rent", "1200", "1200", false, false),
                    new DirectorEvent("car_loan_instalment", "Car loan instalment", "EXPENSE", "Car Loan", "780", "780", false, false),
                    new DirectorEvent("bonus_transfer", "Year-end bonus transfer", "INCOME", "Other Income", "3500", "5000", true, false),
                    new DirectorEvent("wallet_topup", "Wallet top-up", "EXPENSE", "Transport", "50", "150", false, false),
                    // Travel budget RM400 (current month) -> buster at RM1400.
                    new DirectorEvent("langkawi_trip", "Langkawi trip", "EXPENSE", "Travel", "1400", "1400", false, true)
                };
            }
            case "freelancer" -> {
                return new DirectorEvent[] {
                    new DirectorEvent("invoice_paid", "Client invoice paid", "INCOME", "Freelance", "400", "1200", false, false),
                    new DirectorEvent("software_subscription", "Software subscription", "EXPENSE", "Software", "120", "180", false, false),
                    new DirectorEvent("coworking_daypass", "Coworking day pass", "EXPENSE", "Rent", "30", "60", false, false),
                    new DirectorEvent("retainer_transfer", "Retainer wire transfer", "INCOME", "Other Income", "3000", "4000", true, false),
                    new DirectorEvent("tax_setaside", "LHDN tax set-aside", "EXPENSE", "Tax Saving", "300", "500", false, false),
                    // Equipment budget RM500 (current month) -> buster at RM1300.
                    new DirectorEvent("new_laptop", "New MacBook Pro", "EXPENSE", "Equipment", "1300", "1300", false, true)
                };
            }
            case "family" -> {
                return new DirectorEvent[] {
                    new DirectorEvent("spouse_salary", "Spouse salary credited", "INCOME", "Salary", "3600", "5100", false, false),
                    new DirectorEvent("wet_market_run", "Wet market run", "EXPENSE", "Groceries", "80", "200", false, false),
                    new DirectorEvent("school_fees", "School fees", "EXPENSE", "School Fees", "300", "800", false, false),
                    new DirectorEvent("family_duitnow_transfer", "Extended family DuitNow transfer", "INCOME", "Other Income", "3000", "4500", true, false),
                    new DirectorEvent("utility_bills", "Electricity and water", "EXPENSE", "Bills", "150", "350", false, false),
                    // Groceries budget RM1200 (current month) -> buster at RM2500.
                    new DirectorEvent("festive_shopping", "Festive season shopping", "EXPENSE", "Groceries", "2500", "2500", false, true)
                };
            }
            case "investor" -> {
                return new DirectorEvent[] {
                    new DirectorEvent("dca_buy", "Monthly DCA buy", "EXPENSE", "DCA Investing", "300", "400", false, false),
                    new DirectorEvent("trading_fee", "Trading fee", "EXPENSE", "Trading Fees", "8", "25", false, false),
                    new DirectorEvent("dividend_credit", "Dividend credited", "INCOME", "Trading Profit", "60", "200", false, false),
                    new DirectorEvent("bonus_payout_transfer", "Bonus payout transfer", "INCOME", "Other Income", "3500", "5000", true, false),
                    new DirectorEvent("brokerage_topup", "Brokerage top-up", "EXPENSE", "Living Expenses", "100", "400", false, false),
                    // DCA Investing budget RM800 (current month) -> buster at RM1800.
                    new DirectorEvent("dip_buy_splurge", "Dip-buy splurge", "EXPENSE", "DCA Investing", "1800", "1800", false, true)
                };
            }
            default -> {
                // shopee-seller: the original six events, unchanged.
                return new DirectorEvent[] {
                    new DirectorEvent("shopee_payment", "New Shopee payment", "INCOME", "Sales", "120", "480", false, false),
                    new DirectorEvent("customer_refund", "Customer refund", "EXPENSE", "Refunds", "40", "90", false, false),
                    new DirectorEvent("unusual_transfer", "Unusual transfer", "INCOME", "Other Income", "3000", "5000", true, false),
                    new DirectorEvent("pay_supplier", "Pay supplier", "EXPENSE", "Stock", "200", "400", false, false),
                    new DirectorEvent("ads_spend", "Ads spend", "EXPENSE", "Ads", "80", "150", false, false),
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
            tickingHoldoff = 0;
            nextRandomIndex = -1;
            nextRandomAmount = null;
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
                    return trigger(event.trim(), true);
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
            try {
                return commit(event, amount);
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
        String description = descriptionFor(event, amount);
        String balanceBefore = balanceOf(accountId);
        // The budget buster intentionally omits the override flag so the backend rejects it.
        boolean override = !event.budgetBuster();
        FinanceInput input = new FinanceInput("{\"accountId\":\"" + accountId + "\",\"type\":\"" + event.type()
            + "\",\"category\":\"" + category + "\",\"amount\":\"" + amount + "\",\"date\":\"" + java.time.LocalDate.now() + "\""
            + ",\"description\":" + quote(description) + ",\"allowOverBudget\":" + override + "}");
        try {
            String result = ledger.directorCommit(input);
            String txId = extractJsonString(result, "id");
            String balanceAfter = balanceOf(accountId);
            logLocked("event", "Event: " + event.label() + " RM" + amount, txId, balanceBefore, balanceAfter);
            logLocked("recorded", "Recorded: classified as " + category + " \u2192 entered the demo ledger ("
                + accountName(accountId) + ", balance RM" + balanceBefore + " \u2192 RM" + balanceAfter + ")", txId, null, null);
            return result;
        } catch (my.um.fop.exception.BudgetLimitExceededException ex) {
            // The intended outcome for the buster: the live 422 exception is the demo.
            logLocked("event", "Event: " + event.label() + " RM" + amount, null, null, null);
            logLocked("rejected", "Rejected: the backend refused the expense \u2014 monthly limit exceeded for " + category
                + ". This is the live BudgetLimitExceededException (HTTP 422) shown in the banner above.", null, null, null);
            throw ex;
        } catch (FinanceException ex) {
            logLocked("event", "Event: " + event.label() + " RM" + amount + " \u2014 rejected by backend: " + ex.getMessage(), null, null, null);
            throw ex;
        }
    }

    private void stagePending(DirectorEvent event, String amount) {
        pendingEventId = event.id();
        pendingAmount = amount;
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
     * Test hook: exactly one tick() claim+step without the 12 s wait. Returns false when there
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
        StringBuilder json = new StringBuilder(256);
        json.append("[");
        for (int i = 0; i < script.length; i++) {
            if (i > 0) json.append(",");
            json.append("{\"id\":").append(quote(script[i].id()))
                .append(",\"label\":").append(quote(script[i].label()))
                .append(",\"needsApproval\":").append(script[i].needsApproval())
                .append(",\"budgetBuster\":").append(script[i].budgetBuster())
                .append("}");
        }
        return json.append("]").toString();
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
