# Campus Ledger judging walkthrough

Run `powershell -ExecutionPolicy Bypass -File docs/demo/Start-Demo.ps1` from the project root, then open http://127.0.0.1:8090. Every launch starts an empty demo ledger in `build/campus-demo/data`; your own `data/` folder is never touched. Keep the server running for the whole walkthrough.

The Assistant step needs an ILMU API key. Copy `config.txt.example` to `config.txt` and fill it in, or run `$env:ILMU_API_KEY = "..."` in the same PowerShell window before you start `Start-Demo.ps1`. Java does not read `.env`. There is no offline fallback: without a key the Assistant shows `AIServiceException` (HTTP 503).

## Run one persona's full demo

Every persona supports the same eight steps. The checklist on the Demos tab ticks each step by itself as you do it, in this order:

1. **Add an expense by hand.** Open **Demos** from the ••• menu and press **Load** on a persona card. Go to Overview, press **Add expense** and save a small expense.
2. **Hit a budget limit.** Add an expense that goes over one of the persona's budgets (see the table below). Saving is refused with `BudgetLimitExceededException`, HTTP 422, and the form keeps your fields.
3. **Save it anyway.** Tick **Force Override Budget Limit** and save again. The expense is recorded and the budget shows as over.
4. **Record a Director event.** Back on Demos, press **Next event** in Director mode, or **Autoplay** to fire one event every 5 seconds. The event log shows each one as it lands. The script includes a DuitNow transfer and a bill payment, which go through the same banking code as the Transfer tab, and ends with an over-budget event that the backend refuses with HTTP 422.
5. **Approve or reject the held transfer.** One event per script needs approval. It is held, not recorded, until you press **Approve** or **Reject**. Autoplay pauses while it waits.
6. **Send a DuitNow transfer by hand.** Open **Transfer**, choose **DuitNow**, then go through **Type**, **Recipient** and **Amount** and send it.
7. **Open Insights** from the ••• menu to see category spending, monthly cash flow and account distribution.
8. **Ask the Assistant.** Open the floating **Assistant** button and ask the suggested question. The step ticks only when an answer comes back.

## What to try per persona

| Persona | Over-budget expense to try | Director over-budget event | Held transfer | Director DuitNow event | Director bill event | Suggested Assistant question |
|---|---|---|---|---|---|---|
| Student | Entertainment RM150 (budget RM100) | Gaming splurge | PTPTN refund transfer | DuitNow to housemate | Maxis postpaid bill | How does PTPTN repayment work? |
| Shopee Seller | Ads RM350 (budget RM300) | Over-budget spend | Unusual transfer | DuitNow to packaging supplier | TNB shop electricity | Do I need to pay tax on my Shopee income? |
| Freelancer | Equipment RM600 (budget RM500) | New MacBook Pro | Retainer wire transfer | DuitNow to subcontractor | Unifi home fibre | Which LHDN tax reliefs can a freelancer claim? |
| Investor | Trading Fees RM60 (budget RM60, RM18 spent) | Dip-buy splurge | Bonus payout transfer | DuitNow to brokerage | TNB electricity | Is ASNB safer than crypto for savings? |

## Switching and resetting

**Return to my data** leaves the demo and puts your own ledger back. **Reset** on a loaded persona rebuilds it from its template and clears the checklist. A persona also rebuilds by itself when the month changes, so its dates stay current.

## Small screens and keyboard

At a 390px viewport the persona cards stack in one column and no page scrolls sideways. Tab reaches every control, the arrow keys move between the header tabs, and Escape closes the receipt and the Reset confirm.

## Restart without resetting

Relaunching `Start-Demo.ps1` always starts a fresh demo ledger. To check that the data survives a JVM restart instead, stop the server with Ctrl+C and run the normal Java launch with `FOP_DATA_DIR=build/campus-demo/data`, `FOP_API_BASE_URL=http://127.0.0.1:8090` and the classes from `build/campus-demo/classes`.

## For reviewers

- **Isolation.** Loading a persona points the app at its own folder, `<data>/personas/<id>/`. Every write while a demo is active, by hand or from the Director, lands there. Returning to your own data restores your ledger unchanged.
- **Same code paths.** Director events are committed through the normal `LedgerService` paths: `createTransaction` for income and expenses, `duitNowTransfer` and `payBill` for the banking events. Validation, budget enforcement, assistant alerts and persistence behave as they do for real input. No real bank is involved.
- **Approval gate.** An event that needs approval is held in memory and recorded only on Approve.
- **Autoplay** fires one event every 5 seconds and pauses while a transfer waits for approval.
- **Randomize** shuffles the event order and draws each amount uniformly from that event's min-max range (`DemoDirectorService.java`, `randomAmount`).
- **Endpoints:** `GET/POST /api/system/personas` (activate, restore, reset); `GET/POST /api/system/personas/director` with actions `trigger`, `next`, `autoplay`, `stop`, `randomize` and `seen`; `POST .../director/approve`, `.../director/reject`; `GET .../director/log`.
- **FOP rules:** plain arrays and counters only, no collections, no `var`.

Optional browser regression check: install Playwright in your development environment (it is not an app dependency), then run `node src/test/web/ui.test.cjs`. `FOP_PLAYWRIGHT_MODULE` can point to an existing `playwright` or `playwright-core` package; `FOP_BROWSER_PATH` can identify a Chromium executable. Compile current Java sources to `out/` first, or set `FOP_TEST_CLASSES`. The check uses temporary isolated records.
