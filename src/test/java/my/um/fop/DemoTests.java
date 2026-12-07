package my.um.fop;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.time.LocalDate;
import java.time.YearMonth;
import my.um.fop.exception.BudgetLimitExceededException;
import my.um.fop.exception.FinanceException;
import my.um.fop.model.Budget;
import my.um.fop.model.Transaction;
import my.um.fop.service.DemoDirectorService;
import my.um.fop.service.DemoTemplateService;
import my.um.fop.service.LedgerService;
import my.um.fop.util.FinanceInput;
import my.um.fop.util.Json;

/** Plain-JDK acceptance checks for Director Mode: locking, the approval gate, persona
 * persistence, autoplay re-arm, per-persona scripts, clock-following fixture dates,
 * the budget buster and the randomize preview. Each check builds its own temp ledger.
 */
final class DemoTests {
    private DemoTests() {}

    static void run() throws IOException {
        checkDeadlockAndGate();
        checkLoadKeepsWork();
        checkAutoplayRearm();
        checkAutoplaySteps();
        checkPerPersonaScripts();
        checkFixtureDatesFollowClock();
        checkShiftOverloads();
        checkBudgetBuster();
        checkRandomizePreview();
        checkAnchorReshift();
        checkMonthRolloverWhileActive();
        System.out.println("Demo director tests OK");
    }

    /** Reads the numeric scriptPosition field out of a director status JSON string. */
    private static int scriptPositionOf(String status) {
        int idx = status.indexOf("\"scriptPosition\":");
        assert idx >= 0 : "status() must include scriptPosition: " + status;
        int end = status.indexOf(',', idx);
        return Integer.parseInt(status.substring(idx + "\"scriptPosition\":".length(), end < 0 ? status.length() : end).trim());
    }

    /** Every fixture persona id, straight from the template catalogue. */
    private static final String[] PERSONA_IDS =
        {"student", "shopee-seller", "fresh-graduate", "freelancer", "family", "investor"};

    private static File tempDir(String prefix) throws IOException {
        return Files.createTempDirectory(prefix).toFile();
    }

    /** Ledger + director pair wired exactly as Main.startServer does. */
    private static DemoDirectorService director(LedgerService ledger) {
        DemoDirectorService director = new DemoDirectorService(ledger);
        ledger.attachDirector(director);
        return director;
    }

    private static void ignore(Object ignored) {}

    private static void checkDeadlockAndGate() throws IOException {
        File dir = tempDir("fop-demo-deadlock-");
        try {
            LedgerService ledger = new LedgerService(dir);
            DemoDirectorService director = director(ledger);
            ledger.activatePersona("shopee-seller");
            final LedgerService sharedLedger = ledger;
            final DemoDirectorService sharedDirector = director;
            final boolean[] running = {true};
            Thread triggers = new Thread(() -> {
                for (int i = 0; i < 300; i++) {
                    try {
                        ignore(sharedDirector.action(new FinanceInput("{\"action\":\"trigger\",\"event\":\"customer_refund\"}")));
                    } catch (FinanceException | IOException expected) {
                        // Concurrency with the reset loop can reject the event; only hangs matter.
                    }
                }
            });
            Thread resets = new Thread(() -> {
                for (int i = 0; i < 300 && running[0]; i++) {
                    try {
                        ignore(sharedLedger.resetPersona("shopee-seller"));
                    } catch (IOException expected) {
                        // Same as above: the race is the point of the test.
                    }
                }
            });
            triggers.setDaemon(true);
            resets.setDaemon(true);
            triggers.start();
            resets.start();
            join(triggers, 20000);
            running[0] = false;
            join(resets, 20000);
            assert !triggers.isAlive() && !resets.isAlive()
                : "Director/ledger lock ordering still deadlocks (threads did not finish).";

            // Approval gate: second unusual transfer must be rejected, not recorded.
            ledger.activatePersona("shopee-seller");
            int before = countTransactions(ledger);
            ignore(director.action(new FinanceInput("{\"action\":\"trigger\",\"event\":\"unusual_transfer\"}")));
            boolean rejected = false;
            try {
                ignore(director.action(new FinanceInput("{\"action\":\"trigger\",\"event\":\"unusual_transfer\"}")));
            } catch (FinanceException ex) {
                rejected = ex.status == 409;
            }
            assert rejected : "Second unusual transfer should throw FinanceException 409.";
            assert countTransactions(ledger) == before
                : "A pending transfer must not record; count changed from " + before;
            // D7: "next" must hit the approval gate the same way. Walk the scripted order
            // (read from scriptForTest, not hardcoded) until the event at the current position
            // needs approval while one is already pending: that next call must 409 WITHOUT
            // consuming the scripted position. Resolve the pending transfer at the end.
            int guard = 0;
            while (guard++ < 12) {
                my.um.fop.service.DirectorEvent[] script = director.scriptForTest("shopee-seller");
                int pos = scriptPositionOf(director.status());
                if (script[pos % script.length].needsApproval()) break;
                try {
                    ignore(director.action(new FinanceInput("{\"action\":\"next\"}")));
                } catch (FinanceException drain) {
                    // Repeated scripted expenses may hit the backend budget gate or the
                    // spendable-balance floor mid-walk; the position walk still holds.
                }
            }
            int gatePos = scriptPositionOf(director.status());
            my.um.fop.service.DirectorEvent[] gateScript = director.scriptForTest("shopee-seller");
            assert gateScript[gatePos % gateScript.length].needsApproval()
                : "The scripted event at position " + gatePos + " must need approval.";
            boolean blockedNext = false;
            try {
                ignore(director.action(new FinanceInput("{\"action\":\"next\"}")));
            } catch (FinanceException blocked) {
                blockedNext = blocked.status == 409;
            }
            assert blockedNext : "next on a pending gate must 409.";
            assert scriptPositionOf(director.status()) == gatePos
                : "A blocked next must not consume the scripted position (" + gatePos + " -> "
                    + scriptPositionOf(director.status()) + ").";
            // Reject the pending transfer so the demo state is unambiguous again.
            ignore(director.reject());
        } finally {
            deleteTree(dir);
        }
    }

    private static void join(Thread thread, long timeoutMillis) {
        try {
            thread.join(timeoutMillis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private static int countTransactions(LedgerService ledger) throws IOException {
        return ledger.transactionList(null, null, null, null, null, null).length;
    }

    private static void checkLoadKeepsWork() throws IOException {
        File dir = tempDir("fop-demo-load-");
        try {
            LedgerService ledger = new LedgerService(dir);
            DemoDirectorService director = director(ledger);
            ledger.activatePersona("student");
            int templateCount = countTransactions(ledger);
            ignore(director.action(new FinanceInput("{\"action\":\"trigger\",\"event\":\"mamak_meal\"}")));
            int afterEvent = countTransactions(ledger);
            assert afterEvent == templateCount + 1 : "Triggered event should be recorded once.";
            // The real GUI flow: return to the operator's own data, then load the demo
            // again; the demo work made above must survive that round trip too.
            ledger.activateOwnData();
            // Re-activation (no reset) must preserve demo work within the same month.
            ledger.activatePersona("student");
            assert countTransactions(ledger) == afterEvent
                : "Re-activating the persona wiped demo work; expected " + afterEvent;
            ledger.resetPersona("student");
            assert countTransactions(ledger) == templateCount
                : "Reset should restore the template count " + templateCount;
        } finally {
            deleteTree(dir);
        }
    }

    private static void checkAutoplayRearm() throws IOException {
        File dir = tempDir("fop-demo-autoplay-");
        try {
            LedgerService ledger = new LedgerService(dir);
            // No real 1 s timer here: it would race stepForTest() and make the re-arm
            // assertions below flaky instead of deterministic.
            DemoDirectorService director = noTimerDirector(ledger);
            ledger.activatePersona("shopee-seller");
            ignore(director.action(new FinanceInput("{\"action\":\"autoplay\",\"on\":true}")));
            ignore(director.action(new FinanceInput("{\"action\":\"trigger\",\"event\":\"unusual_transfer\"}")));
            ignore(director.approve());
            assert director.stepForTest() : "Autoplay must still be armed after approve().";
            ignore(director.action(new FinanceInput("{\"action\":\"trigger\",\"event\":\"unusual_transfer\"}")));
            ignore(director.reject());
            assert director.stepForTest() : "Autoplay must still be armed after reject().";
            ignore(director.action(new FinanceInput("{\"action\":\"autoplay\",\"on\":false}")));
            assert !director.stepForTest() : "Autoplay off must disarm the tick chain.";
        } finally {
            deleteTree(dir);
        }
    }

    /**
     * Drives the real autoplay claim+step chain (stepForTest: tick() minus the 12 s wait) against
     * the exact student script order [allowance, mamak, grab, ptptn(needsApproval), textbook,
     * gaming(buster)]: two consecutive steps must both record (post-fire re-arm), a step while a
     * transfer is pending must re-arm without recording (holdoff), and the step after
     * approve()/reject() must record again (decision re-arms).
     */
    private static void checkAutoplaySteps() throws IOException {
        File dir = tempDir("fop-demo-steps-");
        try {
            // approve path
            {
                LedgerService ledger = new LedgerService(dir);
                DemoDirectorService director = noTimerDirector(ledger);
                ledger.activatePersona("student");
                ignore(director.action(new FinanceInput("{\"action\":\"autoplay\",\"on\":true}")));
                int base = countTransactions(ledger);
                // 1-2: two consecutive steps each record one transaction (post-fire re-arm).
                assert director.stepForTest() : "First step must claim the armed tick chain.";
                int after1 = countTransactions(ledger);
                assert after1 == base + 1 : "Step 1 must record exactly one transaction.";
                assert director.stepForTest() : "Second step must still find an armed chain (post-fire re-arm).";
                assert countTransactions(ledger) == after1 + 1
                    : "Step 2 must record exactly one transaction (post-fire re-arm missing).";
                // 3: keep stepping until the scripted approval event is pending, then one more
                // step must re-arm via the holdoff WITHOUT recording.
                int safety = 0;
                while (director.status().indexOf("\"pending\":{") < 0 && safety++ < 10) {
                    if (!director.stepForTest()) throw new AssertionError("Tick chain died before the pending event.");
                }
                assert director.status().indexOf("\"pending\":{") >= 0
                    : "Autoplay must stage the scripted student transfer (pending).";
                int after2 = countTransactions(ledger);
                assert director.stepForTest() : "A step while pending must re-arm via the holdoff.";
                assert countTransactions(ledger) == after2
                    : "Holdoff step must not record (pending transfer stands).";
                // 4: approve commits the pending row, and the next step records again.
                ignore(director.approve());
                int afterApprove = countTransactions(ledger);
                assert afterApprove == after2 + 1 : "approve() must commit exactly the pending transaction.";
                assert director.stepForTest() : "Autoplay must re-arm after approve().";
                assert countTransactions(ledger) == afterApprove + 1
                    : "One step after approve must record exactly one transaction (approve re-arm missing).";
            }
            // reject path (fresh persona state in the same temp ledger)
            {
                LedgerService ledger = new LedgerService(dir);
                DemoDirectorService director = noTimerDirector(ledger);
                ledger.activatePersona("student");
                ignore(director.action(new FinanceInput("{\"action\":\"autoplay\",\"on\":true}")));
                int base = countTransactions(ledger);
                int safety = 0;
                while (director.status().indexOf("\"pending\":{") < 0 && safety++ < 10) {
                    if (!director.stepForTest()) throw new AssertionError("Tick chain died before the pending event.");
                }
                assert director.status().indexOf("\"pending\":{") >= 0
                    : "Reject path: autoplay must stage a pending transfer.";
                // One holdoff step while pending must re-arm without recording.
                int beforeReject = countTransactions(ledger);
                assert director.stepForTest() : "Reject path: pending step must re-arm via the holdoff.";
                assert countTransactions(ledger) == beforeReject
                    : "Reject path: holdoff step must not record.";
                ignore(director.reject());
                assert countTransactions(ledger) == beforeReject : "reject() must not record anything.";
                assert director.stepForTest() : "Autoplay must re-arm after reject().";
                assert countTransactions(ledger) == beforeReject + 1
                    : "One step after reject must record exactly one transaction (reject re-arm missing).";
                assert countTransactions(ledger) >= base : "Sanity: the reject path recorded rows.";
            }
        } finally {
            deleteTree(dir);
        }
    }

    /** Ledger + director pair with the daemon tick thread disabled (tests drive the steps). */
    private static DemoDirectorService noTimerDirector(LedgerService ledger) {
        DemoDirectorService director = new DemoDirectorService(ledger, false);
        ledger.attachDirector(director);
        return director;
    }

    private static void checkPerPersonaScripts() throws IOException {
        File dir = tempDir("fop-demo-personas-");
        try {
            LedgerService ledger = new LedgerService(dir);
            DemoDirectorService director = director(ledger);
            for (int i = 0; i < PERSONA_IDS.length; i++) {
                String id = PERSONA_IDS[i];
                ledger.activatePersona(id);
                String status = director.status();
                boolean containsShopee = status.contains("\"id\":\"shopee_payment\"")
                    || status.contains("\"label\":\"New Shopee payment\"");
                if ("shopee-seller".equals(id)) {
                    assert containsShopee : "shopee-seller must keep its Shopee script: " + status;
                } else {
                    assert !containsShopee : id + " must not run the Shopee-seller script: " + status;
                }
                assert status.contains("\"events\":[{") : "status() must list the script events: " + status;
                String eventId = Json.extractString(status, "id");
                assert eventId != null && eventId.contains("_") : "Expected snake_case event id: " + eventId;
            }
        } finally {
            deleteTree(dir);
        }
    }

    private static void checkFixtureDatesFollowClock() throws IOException {
        File dir = tempDir("fop-demo-dates-");
        try {
            LedgerService ledger = new LedgerService(dir);
            DemoDirectorService director = director(ledger);
            LocalDate today = LocalDate.now();
            YearMonth currentMonth = YearMonth.from(today);
            for (int i = 0; i < PERSONA_IDS.length; i++) {
                ledger.activatePersona(PERSONA_IDS[i]);
                Transaction[] txs = ledger.transactionList(null, null, null, null, null, null);
                for (int t = 0; t < txs.length; t++) {
                    assert !txs[t].date.isAfter(today) : PERSONA_IDS[i] + " fixture tx " + txs[t].id()
                        + " lands in the future (" + txs[t].date + " > " + today + ").";
                }
                my.um.fop.model.Loan[] loans = ledger.loanList();
                for (int l = 0; l < loans.length; l++) {
                    assert !loans[l].startDate.isAfter(today) : PERSONA_IDS[i] + " loan " + loans[l].id()
                        + " starts in the future (" + loans[l].startDate + " > " + today + ").";
                }
                Budget[] budgets = ledger.budgetList();
                boolean hasCurrentMonth = false;
                for (int b = 0; b < budgets.length; b++) {
                    assert !budgets[b].month.isAfter(currentMonth) : PERSONA_IDS[i] + " budget " + budgets[b].id()
                        + " month lands in the future (" + budgets[b].month + " > " + currentMonth + ").";
                    if (budgets[b].month.equals(currentMonth)) hasCurrentMonth = true;
                }
                assert hasCurrentMonth
                    : PERSONA_IDS[i] + " budgets must follow the clock (no " + currentMonth + " budget).";
            }
            ignore(director.status());
        } finally {
            deleteTree(dir);
        }
    }

    /** Pure checks of the shiftDate/shiftMonth overloads against a fixed clock. */
    private static void checkShiftOverloads() {
        LocalDate today = LocalDate.of(2027, 1, 15);
        assert "2026-12".equals(DemoTemplateService.shiftMonth("2026-11", today))
            : "shiftMonth(2026-11, 2027-01-15) should be 2026-12";
        assert "2027-01".equals(DemoTemplateService.shiftMonth("2026-12", today))
            : "shiftMonth(2026-12, 2027-01-15) should be 2027-01";
        assert "2027-02-10".equals(DemoTemplateService.shiftDate("2026-12-31", LocalDate.of(2027, 2, 10)))
            : "shiftDate(2026-12-31, 2027-02-10) should clamp to 2027-02-10";
        assert "2027-02-28".equals(DemoTemplateService.shiftDate("2026-11-30", LocalDate.of(2027, 3, 5)))
            : "shiftDate(2026-11-30, 2027-03-05) should clamp to 2027-02-28";
    }

    private static void checkBudgetBuster() throws IOException {
        File dir = tempDir("fop-demo-buster-");
        try {
            LedgerService ledger = new LedgerService(dir);
            DemoDirectorService director = director(ledger);
            ledger.activatePersona("student");
            boolean rejected = false;
            try {
                ignore(director.action(new FinanceInput("{\"action\":\"trigger\",\"event\":\"gaming_splurge\"}")));
            } catch (BudgetLimitExceededException expected) {
                rejected = expected.status == 422;
            }
            assert rejected : "Student buster must raise BudgetLimitExceededException (422).";
        } finally {
            deleteTree(dir);
        }
    }

    private static void checkRandomizePreview() throws IOException {
        File dir = tempDir("fop-demo-random-");
        try {
            LedgerService ledger = new LedgerService(dir);
            DemoDirectorService director = director(ledger);
            ledger.activatePersona("student");
            ignore(director.action(new FinanceInput("{\"action\":\"randomize\",\"on\":true}")));
            String status = director.status();
            // The events[] array precedes nextEvent, so parse from that section onward.
            int nextIdx = status.indexOf("\"nextEvent\":");
            assert nextIdx >= 0 : "status() must include nextEvent: " + status;
            String nextJson = status.substring(nextIdx);
            String previewId = Json.extractString(nextJson, "id");
            String previewLabel = Json.extractString(nextJson, "label");
            try {
                ignore(director.action(new FinanceInput("{\"action\":\"next\"}")));
            } catch (BudgetLimitExceededException expected) {
                // Randomize may pick the budget buster, whose live 422 rejection is the point;
                // it is still logged as an Event: entry before the exception surfaces.
            }
            String log = director.fullLog();
            assert log.contains("Event: " + previewLabel)
                : "Fired event label must equal the previewed label (" + previewLabel + "): " + log;
            assert previewId != null : "Preview must name the next event id: " + status;
            // The first next may have staged an approval event; clear it before the loop so
            // every looped next can actually fire.
            if (director.status().contains("\"pending\":{")) ignore(director.reject());
            // The fired amount (newest "Event:" log line) must equal the previewed amount for
            // 10 consecutive scripted next calls, rejecting any pending approval between calls.
            for (int round = 0; round < 10; round++) {
                String st = director.status();
                int idx = st.indexOf("\"nextEvent\":");
                assert idx >= 0 : "status() must include nextEvent: " + st;
                String roundEventId = Json.extractString(st.substring(idx), "id");
                String roundLabel = Json.extractString(st.substring(idx), "label");
                String about = Json.extractString(st.substring(idx), "about");
                assert about != null && about.startsWith("RM")
                    : "Preview about must start with RM: " + about;
                assert roundEventId != null && roundLabel != null
                    : "Preview must name the next event id and label: " + st;
                String previewAmount = about.substring(2, about.indexOf(' ', 2) < 0 ? about.length() : about.indexOf(' ', 2));
                if (about.contains("(")) previewAmount = about.substring(2, about.indexOf("(") - 1).trim();
                try {
                    ignore(director.action(new FinanceInput("{\"action\":\"next\"}")));
                } catch (BudgetLimitExceededException expected) {
                    // The buster's live 422 rejection is still logged as an Event: entry.
                }
                String fired = newestEventAmount(director);
                assert fired != null : "No Event: log entry after next (round " + round + ").";
                assert previewAmount.equals(fired) : "Previewed amount RM" + previewAmount
                    + " must equal fired amount RM" + fired + " (round " + round + "). Log: " + director.fullLog();
                assertAmountWithinEvent(director, "student", roundEventId, fired, round);
                // Reject any event the next call left waiting for approval.
                String st2 = director.status();
                if (st2.contains("\"pending\":{")) ignore(director.reject());
            }
            // Randomize must SURVIVE a month rebuild: with randomize on, a stale anchor and a
            // stop action rebuild the month yet keep the toggle (it is a mode, not demo work).
            File randomAnchor = new File(new File(dir, "personas"), "student/.anchor");
            Files.write(randomAnchor.toPath(), "2000-01".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            String stopStatus = director.action(new FinanceInput("{\"action\":\"stop\"}"));
            assert stopStatus != null && stopStatus.contains("\"randomize\":true")
                : "randomize must survive the new-month rebuild: " + stopStatus;
            assert director.fullLog().contains("new month")
                : "A stop on a stale month must log the new-month rebuild: " + director.fullLog();
        } finally {
            deleteTree(dir);
        }
    }

    /**
     * E3: the fired amount must sit inside the named event's [min, max] range. A stale cached
     * amount (advanceScript() forgetting to clear it) can match the preview yet carry a value
     * belonging to the previous event's range, which this bounds check catches.
     */
    private static void assertAmountWithinEvent(DemoDirectorService director, String personaId,
                                                String eventId, String fired, int round) {
        java.math.BigDecimal amount;
        try {
            amount = new java.math.BigDecimal(fired);
        } catch (NumberFormatException ex) {
            throw new AssertionError("Fired amount is not numeric: " + fired);
        }
        my.um.fop.service.DirectorEvent[] script = director.scriptForTest(personaId);
        for (int i = 0; i < script.length; i++) {
            if (script[i].id().equals(eventId)) {
                assert amount.compareTo(script[i].min()) >= 0 && amount.compareTo(script[i].max()) <= 0
                    : "Fired amount RM" + fired + " for " + eventId + " is outside its range [RM"
                        + script[i].min().toPlainString() + ", RM" + script[i].max().toPlainString()
                        + "] (round " + round + ") \u2014 stale randomize preview cache?";
                return;
            }
        }
        throw new AssertionError("Event id not found in the " + personaId + " script: " + eventId);
    }

    /** E4: crossing a month boundary while a persona stays loaded rebuilds, not records. */
    private static void checkMonthRolloverWhileActive() throws IOException {
        File dir = tempDir("fop-demo-month-");
        try {
            LedgerService ledger = new LedgerService(dir);
            DemoDirectorService director = noTimerDirector(ledger);
            ledger.activatePersona("student");
            int templateCount = countTransactions(ledger);
            File anchor = new File(new File(dir, "personas"), "student/.anchor");
            assert anchor.isFile() : "activation must write personas/student/.anchor";
            Files.write(anchor.toPath(), "2000-01".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            // The manual path: action(next) rebuilds and returns without firing or throwing.
            String result = director.action(new FinanceInput("{\"action\":\"next\"}"));
            assert result != null : "action(next) on a stale month must return status JSON.";
            String log = director.fullLog();
            assert log.contains("new month") : "The rebuild must log the new-month entry: " + log;
            assert countTransactions(ledger) == templateCount
                : "A stale-month next must not record (expected " + templateCount + ")";
            // The autoplay path: turning autoplay on applies to the rebuilt month (not swallowed),
            // a claimed step rebuilds again, the chain stays armed and nothing is recorded.
            String autoplayStatus = director.action(new FinanceInput("{\"action\":\"autoplay\",\"on\":true}"));
            assert autoplayStatus != null && autoplayStatus.contains("\"autoplay\":true")
                : "autoplay on a stale month must be applied and reported: " + autoplayStatus;
            Files.write(anchor.toPath(), "2000-01".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            boolean staleStepped = false;
            for (int guard = 0; guard < 3 && !staleStepped; guard++) {
                staleStepped = director.stepForTest();
            }
            assert staleStepped : "The autoplay step must still run on a stale month.";
            String rolloverLog = director.fullLog();
            assert rolloverLog.contains("new month")
                : "The autoplay path must log the new-month rebuild: " + rolloverLog;
            assert rolloverLog.contains("autoplay continues")
                : "The autoplay rollover must log that autoplay continues: " + rolloverLog;
            assert countTransactions(ledger) == templateCount
                : "A stale-month autoplay step must not record (expected " + templateCount + ")";
            String statusAfterRollover = director.status();
            assert statusAfterRollover.contains("\"autoplay\":true")
                : "Autoplay must survive the month rollover: " + statusAfterRollover;
            assert director.stepForTest() : "The rebuilt month must still fire scripted events.";
            assert countTransactions(ledger) == templateCount + 1
                : "The step after the rollover must record exactly one event (student script position 0)";
            // randomize must also be applied after a rebuild instead of being swallowed.
            Files.write(anchor.toPath(), "2000-01".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            String randomizeStatus = director.action(new FinanceInput("{\"action\":\"randomize\",\"on\":true}"));
            assert randomizeStatus != null && randomizeStatus.contains("\"randomize\":true")
                : "randomize on a stale month must be applied and reported: " + randomizeStatus;
            assert director.fullLog().contains("new month")
                : "The randomize path must log the new-month rebuild: " + director.fullLog();
        } finally {
            deleteTree(dir);
        }
    }

    /** Amount (RMx) of the newest "Event:" entry in the director log, or null. */
    private static String newestEventAmount(DemoDirectorService director) {
        String log = director.fullLog();
        int idx = log.lastIndexOf("Event: ");
        if (idx < 0) return null;
        String tail = log.substring(idx);
        int rm = tail.indexOf("RM");
        if (rm < 0) return null;
        int end = rm + 2;
        while (end < tail.length() && (Character.isDigit(tail.charAt(end)) || tail.charAt(end) == '.')) end++;
        return tail.substring(rm + 2, end);
    }

    /** D3: a stale .anchor month forces ensureMaterialised to re-shift the persona. */
    private static void checkAnchorReshift() throws IOException {
        File dir = tempDir("fop-demo-anchor-");
        try {
            LedgerService ledger = new LedgerService(dir);
            DemoDirectorService director = director(ledger);
            ledger.activatePersona("student");
            int templateCount = countTransactions(ledger);
            ignore(director.action(new FinanceInput("{\"action\":\"trigger\",\"event\":\"mamak_meal\"}")));
            assert countTransactions(ledger) == templateCount + 1 : "Triggered event should be recorded once.";
            File anchor = new File(new File(dir, "personas"), "student/.anchor");
            assert anchor.isFile() : "rebuild() must write personas/student/.anchor";
            Files.write(anchor.toPath(), "2000-01".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            ledger.activateOwnData();
            ledger.activatePersona("student");
            assert countTransactions(ledger) == templateCount
                : "Stale .anchor must re-shift/rebuild the persona to the template count " + templateCount;
        } finally {
            deleteTree(dir);
        }
    }

    private static void deleteTree(File dir) throws IOException {
        File[] files = dir.listFiles();
        if (files != null) for (File f : files) {
            if (f.isDirectory()) deleteTree(f);
            else if (!f.delete()) f.deleteOnExit();
        }
        if (!dir.delete()) dir.deleteOnExit();
    }
}
