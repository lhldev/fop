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
        checkDirectorHistory();
        checkTileTriggerKeepsNext();
        checkAutoplayRearm();
        checkAutoplaySteps();
        checkPerPersonaScripts();
        checkFixtureDatesFollowClock();
        checkShiftOverloads();
        checkBudgetBuster();
        checkRandomizePreview();
        checkAnchorReshift();
        checkMonthRolloverWhileActive();
        checkScriptsShape();
        checkBankingEvents();
        checkChecklist();
        checkRejectApproval();
        checkDirectorOnlyTicks();
        checkSeenWithoutPersona();
        checkTemplateVersionRebuild();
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
        {"student", "shopee-seller", "freelancer", "investor"};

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

    /** Clicking a tile that is not the next event fires it without moving the script position. */
    private static void checkTileTriggerKeepsNext() throws IOException {
        File dir = tempDir("fop-demo-tilenext-");
        try {
            LedgerService ledger = new LedgerService(dir);
            DemoDirectorService director = director(ledger);
            ledger.activatePersona("student");
            int start = scriptPositionOf(director.status());
            ignore(director.action(new FinanceInput("{\"action\":\"trigger\",\"event\":\"textbook\"}")));
            String s = director.status();
            assert scriptPositionOf(s) == start
                : "Triggering a non-next tile must not move the script position (" + start + " -> " + scriptPositionOf(s) + ").";
            assert eventJson(s, "allowance_topup").contains("\"status\":\"next\"")
                : "allowance_topup must still be next: " + eventJson(s, "allowance_topup");
            ignore(director.action(new FinanceInput("{\"action\":\"trigger\",\"event\":\"allowance_topup\"}")));
            s = director.status();
            assert scriptPositionOf(s) == start + 1
                : "Triggering the next tile must advance the position (" + start + " -> " + scriptPositionOf(s) + ").";
        } finally {
            deleteTree(dir);
        }
    }

    /** The script object of one event inside status(): from its "id" up to the closing brace. */
    private static String eventJson(String status, String eventId) {
        int idx = status.indexOf("\"id\":\"" + eventId + "\"");
        assert idx >= 0 : "status() events must include " + eventId + ": " + status;
        int end = status.indexOf('}', idx);
        return status.substring(idx, end);
    }

    private static int countOf(String text, String needle) {
        int count = 0;
        int from = 0;
        while (true) {
            int at = text.indexOf(needle, from);
            if (at < 0) return count;
            count++;
            from = at + needle.length();
        }
    }

    private static void checkDirectorHistory() throws IOException {
        File dir = tempDir("fop-demo-history-");
        try {
            LedgerService ledger = new LedgerService(dir);
            DemoDirectorService director = director(ledger);
            ledger.activatePersona("student");
            String empty = director.status();
            assert empty.contains("\"history\":[]") && empty.contains("\"accountNet\":[]")
                : "A fresh persona must start with empty history and accountNet: " + empty;

            // Triggering a tile that is not the next event leaves the position alone, so these
            // two never occupy the "next" slot (a "next" tile shows next, not its outcome).
            ignore(director.action(new FinanceInput("{\"action\":\"trigger\",\"event\":\"textbook\"}")));
            ignore(director.action(new FinanceInput("{\"action\":\"trigger\",\"event\":\"mamak_meal\"}")));
            String s = director.status();
            assert s.contains("\"outcome\":\"recorded\"") && s.contains("\"eventId\":\"mamak_meal\"")
                : "A recorded event must appear in history: " + s;
            assert eventJson(s, "mamak_meal").contains("\"status\":\"recorded\"")
                : "mamak_meal tile must be recorded: " + eventJson(s, "mamak_meal");
            int netAt = s.indexOf("\"accountNet\":[");
            assert netAt >= 0 : "status() must include accountNet.";
            String net = s.substring(netAt, s.indexOf(']', netAt));
            assert countOf(net, "\"accountId\"") == 1 && net.contains("\"amount\":\"-")
                : "A recorded expense must leave one negative account net entry: " + net;

            ignore(director.action(new FinanceInput("{\"action\":\"trigger\",\"event\":\"ptptn_refund\"}")));
            s = director.status();
            assert s.contains("\"outcome\":\"held\"") : "A held transfer must appear in history: " + s;
            assert eventJson(s, "ptptn_refund").contains("\"status\":\"held\"")
                : "ptptn_refund tile must be held: " + eventJson(s, "ptptn_refund");

            s = director.reject();
            assert !s.contains("\"outcome\":\"held\"") : "reject() must remove the held entry: " + s;
            assert countOf(s, "\"outcome\":\"rejected\"") == 1 : "reject() must leave one rejected entry: " + s;

            // Two other events first, so the script position is not parked on ptptn_refund.
            ignore(director.action(new FinanceInput("{\"action\":\"trigger\",\"event\":\"grab_ride\"}")));
            ignore(director.action(new FinanceInput("{\"action\":\"trigger\",\"event\":\"ptptn_refund\"}")));
            ignore(director.approve());
            s = director.status();
            assert !s.contains("\"outcome\":\"held\"") : "approve() must remove the held entry: " + s;
            assert eventJson(s, "ptptn_refund").contains("\"status\":\"recorded\"")
                : "ptptn_refund tile must be recorded after approve: " + eventJson(s, "ptptn_refund");

            boolean refused = false;
            try {
                ignore(director.action(new FinanceInput("{\"action\":\"trigger\",\"event\":\"gaming_splurge\"}")));
            } catch (BudgetLimitExceededException expected) {
                refused = true;
            }
            assert refused : "gaming_splurge must throw BudgetLimitExceededException.";
            s = director.status();
            assert s.contains("\"outcome\":\"refused\"") : "A refused event must appear in history: " + s;
            assert eventJson(s, "gaming_splurge").contains("\"status\":\"refused\"")
                : "gaming_splurge tile must be refused: " + eventJson(s, "gaming_splurge");

            // Two consecutive triggers of the same event must give two entries with different seq keys.
            ignore(director.action(new FinanceInput("{\"action\":\"trigger\",\"event\":\"mamak_meal\"}")));
            ignore(director.action(new FinanceInput("{\"action\":\"trigger\",\"event\":\"mamak_meal\"}")));
            s = director.status();
            int seqAt1 = s.indexOf("\"seq\":");
            int seqAt2 = seqAt1 < 0 ? -1 : s.indexOf("\"seq\":", seqAt1 + 1);
            assert seqAt2 > 0 : "History must carry a seq on each entry: " + s;
            String seq1 = s.substring(seqAt1, s.indexOf(',', seqAt1));
            String seq2 = s.substring(seqAt2, s.indexOf(',', seqAt2));
            assert !seq1.equals(seq2) : "Two history entries must have different seq values: " + seq1 + " / " + seq2;

            ledger.resetPersona("student");
            s = director.status();
            assert s.contains("\"history\":[]") && s.contains("\"accountNet\":[]")
                : "A persona reset must clear history and accountNet: " + s;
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
     * Drives the real autoplay claim+step chain (stepForTest: tick() minus the 5 s wait) against
     * the exact student script order [allowance, mamak, grab, ptptn(needsApproval), textbook,
     * duitnow, maxis(bill), gaming(buster)]: two consecutive steps must both record (post-fire
     * re-arm), a step while a transfer is pending must re-arm without recording (holdoff), and
     * the step after approve()/reject() must record again (decision re-arms).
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

    /** Every persona script has exactly eight events, one approval, one DuitNow, one bill, buster last. */
    private static void checkScriptsShape() throws IOException {
        File dir = tempDir("fop-demo-shape-");
        try {
            LedgerService ledger = new LedgerService(dir);
            DemoDirectorService director = noTimerDirector(ledger);
            for (int i = 0; i < PERSONA_IDS.length; i++) {
                my.um.fop.service.DirectorEvent[] script = director.scriptForTest(PERSONA_IDS[i]);
                assert script.length == 8 : PERSONA_IDS[i] + " script must have 8 events, has " + script.length;
                assert script[script.length - 1].budgetBuster()
                    : PERSONA_IDS[i] + " last event must be the budget buster";
                int approvals = 0, duitnow = 0, bills = 0, busters = 0;
                for (int e = 0; e < script.length; e++) {
                    if (script[e].needsApproval()) approvals++;
                    if ("DUITNOW".equals(script[e].type())) duitnow++;
                    if ("BILL".equals(script[e].type())) bills++;
                    if (script[e].budgetBuster()) busters++;
                }
                assert approvals == 1 : PERSONA_IDS[i] + " must have exactly one approval event, has " + approvals;
                assert duitnow == 1 : PERSONA_IDS[i] + " must have exactly one DuitNow event, has " + duitnow;
                assert bills == 1 : PERSONA_IDS[i] + " must have exactly one BILL event, has " + bills;
                assert busters == 1 : PERSONA_IDS[i] + " must have exactly one budget buster, has " + busters;
            }
        } finally {
            deleteTree(dir);
        }
    }

    /** Director DuitNow/bill events commit through the real ledger paths with payee/biller text. */
    private static void checkBankingEvents() throws IOException {
        File dir = tempDir("fop-demo-banking-");
        try {
            LedgerService ledger = new LedgerService(dir);
            DemoDirectorService director = director(ledger);
            ledger.activatePersona("student");
            String duitnow = director.action(new FinanceInput("{\"action\":\"trigger\",\"event\":\"duitnow_housemate\"}"));
            assert duitnow != null && duitnow.contains("Hafiz Housemate")
                : "DuitNow event must commit to the SP02 payee: " + duitnow;
            assert duitnow.contains("\"category\":\"DuitNow Transfer\"")
                : "DuitNow event must record under DuitNow Transfer: " + duitnow;
            String bill = director.action(new FinanceInput("{\"action\":\"trigger\",\"event\":\"maxis_bill\"}"));
            assert bill != null && bill.contains("Maxis \u00b7 0123456789")
                : "Bill event must carry the Maxis biller reference: " + bill;
            // Every persona: every DUITNOW and BILL event in its script must commit through
            // the real ledger path (a "\"transaction\":" row), not silently no-op.
            for (int i = 0; i < PERSONA_IDS.length; i++) {
                String id = PERSONA_IDS[i];
                ledger.activatePersona(id);
                my.um.fop.service.DirectorEvent[] script = director.scriptForTest(id);
                for (int e = 0; e < script.length; e++) {
                    if (!"DUITNOW".equals(script[e].type()) && !"BILL".equals(script[e].type())) continue;
                    String result = director.action(new FinanceInput(
                        "{\"action\":\"trigger\",\"event\":\"" + script[e].id() + "\"}"));
                    assert result != null && result.contains("\"transaction\":")
                        : id + " event " + script[e].id() + " must commit a transaction: " + result;
                }
            }
            ledger.activateOwnData();
        } finally {
            deleteTree(dir);
        }
    }

    /** Checklist beats tick from backend state, clear on persona change, reject unknown beats. */
    private static void checkChecklist() throws IOException {
        File dir = tempDir("fop-demo-checklist-");
        try {
            LedgerService ledger = new LedgerService(dir);
            DemoDirectorService director = noTimerDirector(ledger);
            ledger.activatePersona("student");
            String status = director.status();
            assert status.contains("\"checklistDone\":0") : "Fresh persona checklist must start at 0: " + status;
            // Manual expense ticks "expense".
            String expense = ledger.edit("createTransaction", null, new FinanceInput(
                "{\"type\":\"EXPENSE\",\"accountId\":\"S002\",\"category\":\"Food\",\"amount\":\"5.00\"," +
                "\"date\":\"" + LocalDate.now() + "\",\"description\":\"Manual lunch\"}"));
            assert expense != null;
            assert director.status().contains("\"id\":\"expense\",\"label\":\"Add an expense by hand\",\"done\":true")
                : "A manual expense must tick the expense beat: " + director.status();
            // An in-budget expense with the override flag must NOT tick budget_override:
            // post() returns true only when the saved expense really exceeds the limit.
            ignore(ledger.edit("createTransaction", null, new FinanceInput(
                "{\"type\":\"EXPENSE\",\"accountId\":\"S001\",\"category\":\"Entertainment\",\"amount\":\"60.00\"," +
                "\"date\":\"" + LocalDate.now() + "\",\"description\":\"Streaming subscription\",\"allowOverBudget\":true}")));
            assert director.status().contains("\"id\":\"budget_override\",\"label\":\"Save it with Force Override Budget Limit\",\"done\":false")
                : "An in-budget override save must not tick budget_override (counted the expense twice?): " + director.status();
            // createBudget with monthlyLimit 0 must throw BudgetLimitExceededException (Budget
            // validation) without ticking budget_blocked.
            boolean badBudget = false;
            try {
                ignore(ledger.edit("createBudget", null, new FinanceInput(
                    "{\"category\":\"Waste\",\"monthlyLimit\":\"0\",\"alertThresholdPct\":\"80\",\"month\":\"" + YearMonth.now() + "\"}")));
            } catch (BudgetLimitExceededException expected) {
                badBudget = true;
            }
            assert badBudget : "createBudget with monthlyLimit 0 must throw BudgetLimitExceededException.";
            assert director.status().contains("\"id\":\"budget_blocked\",\"label\":\"Hit a budget limit (HTTP 422)\",\"done\":false")
                : "An invalid budget create must not tick budget_blocked: " + director.status();
            // Over-budget without override throws and ticks budget_blocked.
            boolean blocked = false;
            try {
                ignore(ledger.edit("createTransaction", null, new FinanceInput(
                    "{\"type\":\"EXPENSE\",\"accountId\":\"S002\",\"category\":\"Entertainment\",\"amount\":\"150.00\"," +
                    "\"date\":\"" + LocalDate.now() + "\",\"description\":\"Splurge\"}")));
            } catch (BudgetLimitExceededException expected) {
                blocked = true;
            }
            assert blocked : "Entertainment RM150 over a RM100 budget must throw BudgetLimitExceededException.";
            assert director.status().contains("\"id\":\"budget_blocked\",\"label\":\"Hit a budget limit (HTTP 422)\",\"done\":true")
                : "The blocked expense must tick budget_blocked: " + director.status();
            // Same expense with the override flag ticks budget_override.
            ignore(ledger.edit("createTransaction", null, new FinanceInput(
                "{\"type\":\"EXPENSE\",\"accountId\":\"S002\",\"category\":\"Entertainment\",\"amount\":\"150.00\"," +
                "\"date\":\"" + LocalDate.now() + "\",\"description\":\"Splurge\",\"allowOverBudget\":true}")));
            assert director.status().contains("\"id\":\"budget_override\",\"label\":\"Save it with Force Override Budget Limit\",\"done\":true")
                : "The override save must tick budget_override: " + director.status();
            // "seen" ticks insights; an unknown beat 400s.
            ignore(director.action(new FinanceInput("{\"action\":\"seen\",\"beat\":\"insights\"}")));
            assert director.status().contains("\"id\":\"insights\",\"label\":\"Open Insights\",\"done\":true")
                : "seen insights must tick the insights beat: " + director.status();
            boolean badBeat = false;
            try {
                ignore(director.action(new FinanceInput("{\"action\":\"seen\",\"beat\":\"bogus\"}")));
            } catch (FinanceException expected) {
                badBeat = expected.status == 400;
            }
            assert badBeat : "seen with a bogus beat must throw FinanceException 400.";
            // Manual DuitNow transfer ticks duitnow.
            ignore(ledger.edit("duitNowTransfer", null, new FinanceInput(
                "{\"accountId\":\"S001\",\"payeeId\":\"SP01\",\"amount\":\"5.00\"," +
                "\"date\":\"" + LocalDate.now() + "\"}")));
            assert director.status().contains("\"id\":\"duitnow\",\"label\":\"Send a DuitNow transfer by hand\",\"done\":true")
                : "A manual DuitNow transfer must tick the duitnow beat: " + director.status();
            // Approving the held transfer ticks approval.
            ignore(director.action(new FinanceInput("{\"action\":\"trigger\",\"event\":\"ptptn_refund\"}")));
            ignore(director.approve());
            assert director.status().contains("\"id\":\"approval\",\"label\":\"Approve or reject the held transfer\",\"done\":true")
                : "Approving the held transfer must tick the approval beat: " + director.status();
            ignore(director.action(new FinanceInput("{\"action\":\"seen\",\"beat\":\"assistant\"}")));
            assert director.status().contains("\"id\":\"assistant\",\"label\":\"Get an answer from the Assistant\",\"done\":true")
                : "seen assistant must tick the assistant beat: " + director.status();
            // Switching personas clears the checklist.
            ledger.activatePersona("shopee-seller");
            assert director.status().contains("\"checklistDone\":0")
                : "A persona switch must clear the checklist: " + director.status();
        } finally {
            deleteTree(dir);
        }
    }

    /** seen/insights without an active persona is a 422 FinanceException. */
    private static void checkSeenWithoutPersona() throws IOException {
        File dir = tempDir("fop-demo-seen-");
        try {
            LedgerService ledger = new LedgerService(dir);
            DemoDirectorService director = director(ledger);
            boolean rejectedSeen = false;
            try {
                ignore(director.action(new FinanceInput("{\"action\":\"seen\",\"beat\":\"insights\"}")));
            } catch (FinanceException ex) {
                rejectedSeen = ex.status == 422;
            }
            assert rejectedSeen : "seen without an active persona must throw FinanceException 422.";
            boolean rejectedStatus = false;
            try {
                ignore(director.status());
            } catch (FinanceException expected) {
                rejectedStatus = true;
            }
            assert !rejectedStatus : "status() must work without an active persona (it reports none).";
        } finally {
            deleteTree(dir);
        }
    }

    /** Rejecting the held transfer also ticks the approval beat. */
    private static void checkRejectApproval() throws IOException {
        File dir = tempDir("fop-demo-reject-");
        try {
            LedgerService ledger = new LedgerService(dir);
            DemoDirectorService director = noTimerDirector(ledger);
            ledger.activatePersona("freelancer");
            ignore(director.action(new FinanceInput("{\"action\":\"trigger\",\"event\":\"retainer_transfer\"}")));
            ignore(director.reject());
            assert director.status().contains("\"id\":\"approval\",\"label\":\"Approve or reject the held transfer\",\"done\":true")
                : "Rejecting the held transfer must tick the approval beat: " + director.status();
        } finally {
            deleteTree(dir);
        }
    }

    /** Director commits tick director_event and budget_blocked but never the user beats. */
    private static void checkDirectorOnlyTicks() throws IOException {
        File dir = tempDir("fop-demo-ticks-");
        try {
            LedgerService ledger = new LedgerService(dir);
            DemoDirectorService director = noTimerDirector(ledger);
            // Reset clears the checklist (it reactivates the active persona), then
            // Director-only activity fills it.
            ledger.activatePersona("student");
            ledger.resetPersona("student");
            // A persona budget the Director script will overrun: the textbook event (Education,
            // RM30-90) commits with the override flag, so budget_override must stay unticked
            // (Director commits never tick user beats) — the assert below is only meaningful
            // when the commit really was over budget.
            ignore(ledger.edit("createBudget", null, new FinanceInput(
                "{\"category\":\"Education\",\"monthlyLimit\":\"10.00\",\"alertThresholdPct\":\"80\",\"month\":\"" + YearMonth.now() + "\"}")));
            ignore(director.action(new FinanceInput("{\"action\":\"trigger\",\"event\":\"textbook\"}")));
            ignore(director.action(new FinanceInput("{\"action\":\"trigger\",\"event\":\"mamak_meal\"}")));
            ignore(director.action(new FinanceInput("{\"action\":\"trigger\",\"event\":\"duitnow_housemate\"}")));
            boolean buster = false;
            try {
                ignore(director.action(new FinanceInput("{\"action\":\"trigger\",\"event\":\"gaming_splurge\"}")));
            } catch (BudgetLimitExceededException expected) {
                buster = true;
            }
            assert buster : "The Director buster must still throw BudgetLimitExceededException.";
            String status = director.status();
            assert status.contains("\"id\":\"director_event\",\"label\":\"Record a Director event\",\"done\":true")
                : "A Director commit must tick director_event: " + status;
            assert status.contains("\"id\":\"budget_blocked\",\"label\":\"Hit a budget limit (HTTP 422)\",\"done\":true")
                : "The Director buster must tick budget_blocked: " + status;
            assert status.contains("\"id\":\"expense\",\"label\":\"Add an expense by hand\",\"done\":false")
                : "A Director commit must never tick the user expense beat: " + status;
            assert status.contains("\"id\":\"duitnow\",\"label\":\"Send a DuitNow transfer by hand\",\"done\":false")
                : "A Director commit must never tick the user duitnow beat: " + status;
            assert status.contains("\"id\":\"budget_override\",\"label\":\"Save it with Force Override Budget Limit\",\"done\":false")
                : "A Director commit must never tick budget_override: " + status;
        } finally {
            deleteTree(dir);
        }
    }

    /** A stale .template (missing or old version) rebuilds on activation; current keeps work. */
    private static void checkTemplateVersionRebuild() throws IOException {
        File dir = tempDir("fop-demo-version-");
        try {
            // Case (a): .template overwritten with "1".
            {
                LedgerService ledger = new LedgerService(dir);
                ledger.activatePersona("student");
                int templateCount = countTransactions(ledger);
                ignore(ledger.edit("createTransaction", null, new FinanceInput(
                    "{\"type\":\"EXPENSE\",\"accountId\":\"S002\",\"category\":\"Food\",\"amount\":\"4.50\"," +
                    "\"date\":\"" + LocalDate.now() + "\",\"description\":\"Extra tx\"}")));
                assert countTransactions(ledger) == templateCount + 1 : "Extra transaction must be recorded.";
                ledger.activateOwnData();
                File template = new File(new File(dir, "personas"), "student/.template");
                assert template.isFile() : "activation must write personas/student/.template";
                Files.write(template.toPath(), "1".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                ledger.activatePersona("student");
                assert countTransactions(ledger) == templateCount
                    : "Old .template must rebuild the persona to the template count " + templateCount;
                assert ledger.list("payees").contains("SP02") : "Rebuild must include the new SP02 payee.";
                assert DemoTemplateService.TEMPLATE_VERSION.equals(new String(Files.readAllBytes(template.toPath()), java.nio.charset.StandardCharsets.UTF_8).trim())
                    : "Rebuild must rewrite .template to TEMPLATE_VERSION: " + new String(Files.readAllBytes(template.toPath()));
            }
            // Case (b): .template deleted.
            {
                LedgerService ledger = new LedgerService(dir);
                ledger.activatePersona("student");
                int templateCount = countTransactions(ledger);
                ignore(ledger.edit("createTransaction", null, new FinanceInput(
                    "{\"type\":\"EXPENSE\",\"accountId\":\"S002\",\"category\":\"Food\",\"amount\":\"3.50\"," +
                    "\"date\":\"" + LocalDate.now() + "\",\"description\":\"Extra tx\"}")));
                ledger.activateOwnData();
                File template = new File(new File(dir, "personas"), "student/.template");
                assert template.delete() : "Case (b) needs .template deleted";
                ledger.activatePersona("student");
                assert countTransactions(ledger) == templateCount
                    : "Missing .template must rebuild the persona to the template count " + templateCount;
                assert ledger.list("payees").contains("SP02") : "Rebuild must include the new SP02 payee.";
                // A current .template keeps demo work (no rebuild).
                ignore(ledger.edit("createTransaction", null, new FinanceInput(
                    "{\"type\":\"EXPENSE\",\"accountId\":\"S002\",\"category\":\"Food\",\"amount\":\"2.50\"," +
                    "\"date\":\"" + LocalDate.now() + "\",\"description\":\"Extra tx\"}")));
                ledger.activateOwnData();
                ledger.activatePersona("student");
                assert countTransactions(ledger) == templateCount + 1
                    : "A current .template must keep the extra transaction (no rebuild)";
            }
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
