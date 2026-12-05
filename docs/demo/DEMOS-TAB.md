# Demos Tab — Scenario Demo & Director Mode

A new **Demos** tab (next to Ledger and Assistant) lets anyone load a ready-made persona ledger
and watch the system react to simulated events. It lives on branch `feature/persona-demos-tab`.

## The one guarantee that matters

**Your own data is never touched while a demo is active.** Loading a persona points the app at an
isolated directory (`data/personas/<persona>/`); every write — manual or simulated — lands there.
Returning to your own data restores your ledger exactly (verified by checksum across all tests).
A chip in the status bar always shows which demo is active.

## 60-second walkthrough

1. Open the **Demos** tab, pick a persona card (e.g. Shopee Seller) → **Load demo**.
2. In Director Mode, click **🟢 New Shopee payment** — the event log shows the classification
   and the balance change (e.g. RM 4,800 → RM 5,100).
3. Click **⚠️ Unusual transfer** — it is held, *not recorded*, until you **Approve** or **Reject**.
4. Click **🔥 Over-budget spend** — the backend rejects it live with
   `BudgetLimitExceededException` (HTTP 422) in the red banner, same as a real user would see.
5. Explore the Ledger tab and Assistant, then press **Return to my data**.

## Personas

Student · Shopee Seller · Fresh Graduate · Freelancer · Small Family · Investor.
Each is a full ledger (accounts, transactions, budgets, loans/payees where fitting) generated
from a Java template (`DemoTemplateService`).

## Director Mode

- **Trigger buttons** fire scripted events: payment / refund / unusual transfer / supplier /
  ads / over-budget spend.
- **Auto-play** fires one event every 12 seconds; it pauses whenever a transfer awaits approval.
- **🎲 Randomize** shuffles order and varies amounts ±20%.
- Every event is classified by deterministic Java rules and committed through the *normal*
  transaction path — validation, budget enforcement, assistant alerts and persistence behave
  exactly like real user input. No real bank is involved; the tab carries a persistent
  "Simulated data" banner.

## How it relates to Start-Demo.ps1

`Start-Demo.ps1` (port 8090) is the scripted judge walkthrough with a fresh one-wallet fixture —
use it for step-by-step grading. The Demos tab (port 8080) is the exploratory layer: many
scenarios, live event simulation, approval gates. Both use the same isolation principle; neither
touches real data.

## Technical notes (for reviewers)

- New Java: `service/DemoTemplateService.java` (persona templates), `service/DemoDirectorService.java`
  (event engine + approval gate + autoplay scheduler).
- Endpoints: `GET/POST /api/system/personas` (activate/restore/reset), `GET/POST /api/system/personas/director`
  (trigger/next/autoplay/randomize), `.../director/approve`, `.../director/reject`, `.../director/log`.
- FOP rules: plain arrays only, no collections, no `var`; imports limited to the allowlisted
  `java.util` classes (audit-clean).
- `data/personas/` is generated on demand — recommend adding it to `.gitignore`.
