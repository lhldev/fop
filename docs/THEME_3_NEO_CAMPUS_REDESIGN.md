# Campus Ledger — Theme 3 ("Malaysian Neo-Campus Pop") UI/UX Redesign Plan & AI Prompt

> **How to use this file:** Attach your target UI reference image (e.g., from Figma, a screenshot, or `campus_ledger_theme_concepts.html`) alongside this `.md` file and paste the **Copy-Paste AI Prompt** below into your coding agent.

---

## Copy-Paste AI Implementation Prompt

```text
Redesign the Campus Ledger web UI/UX using the attached visual reference and the specification in `docs/THEME_3_NEO_CAMPUS_REDESIGN.md` ("Theme 3: Malaysian Neo-Campus Pop" — inspired by GXBank, Monzo, and TNG eWallet).

Execute in phases:
1. Update the design system tokens, typography, layout, and components in `src/main/resources/web/styles.css`, `src/main/resources/web/index.html`, and `src/main/resources/web/app.js` (zero external CSS/JS frameworks or CDNs).
2. Fix all existing UI/UX bugs listed in Section 3 (SVG dark-mode donut contrast, category label truncation, live RAG citation wiring, dynamic modal labels, Banking pill tabs + Officer role separation, Monthly Statement export, mobile card responsiveness, and compact AI tool-call pills).
3. Implement the Theme 3 student fintech features in Section 4 (Safe-to-Spend Runway, 50/30/20 Student Split, Tabung Savings Goals, PTPTN Ujrah Simulator, LHDN Relief Tracker, and 1-click AI Apply proposals), keeping 100% of business logic, math, sorting, filtering, and persistence in the pure Java backend (`src/main/java/my/um/fop/`).
4. Strictly obey all WIX1002 FOP constraints in `AGENTS.md` (zero `java.util.*` collections, zero `var`, manual `T[] + int count` resizing/deletion, 2-arg `split("\\|", -1)`, UTF-8 I/O) and preserve or cleanly update all regression selectors in `src/test/web/ui.test.cjs`.
5. Run all build, unit, MCP, Playwright UI, and static zero-collection audit gates in Section 6 before finishing.
```

---

## 1. Visual Design System — "Malaysian Neo-Campus Pop"

### 1.1 Aesthetic Direction
- **Inspiration:** GXBank, Monzo, TNG eWallet, MAE by Maybank2u.
- **Personality:** Bright, approachable, tactile Malaysian student neobank—clean hierarchy, zero clutter, generous rounded surfaces (`16px`–`20px`), and crisp tabular figures for `RM` currency.
- **Zero External Dependencies:** Must stay pure HTML/CSS/Vanilla JS served by Java `StaticWebHandler` (works 100% offline in bare-JDK mode without CDNs).

### 1.2 Color Tokens (`styles.css`)

Define matching Light (default or toggleable) and Dark theme tokens on `:root` and `:root[data-theme="dark"]`:

| Token | Light Mode (Default Neo-Campus) | Dark Mode (Neo-Campus Night) | Usage |
|---|---|---|---|
| `--bg` | `#F3F6FC` | `#0B1020` | Page canvas |
| `--bg-elev` | `#E9EFFA` | `#121A2F` | Subtle wells, nav pills, table headers |
| `--bg-card` | `#FFFFFF` | `#161F38` | Cards, dialogs, bento tiles |
| `--border` | `#DDE5F2` | `#253252` | Hairline borders & dividers |
| `--text` | `#0F172A` | `#F1F5F9` | Primary headings & body text |
| `--text-dim` | `#475569` | `#94A3B8` | Captions, hints, secondary labels |
| `--accent` | `#2563EB` | `#60A5FA` | Primary Cobalt brand CTA & active tabs |
| `--accent-soft` | `rgba(37, 99, 235, 0.12)` | `rgba(96, 165, 250, 0.16)` | Active nav pills, badges |
| `--accent-pop` | `#EC4899` | `#F472B6` | DuitNow Pink highlights & hero gradient stop |
| `--pos` | `#10B981` | `#34D399` | Income, savings, within-budget mint |
| `--warn` | `#F59E0B` | `#FBBF24` | Budget alert threshold (e.g. ≥ 80%) |
| `--neg` / `--danger` | `#E11D48` | `#FB7185` | Expenses, over-budget, anomalies |
| `--hero-grad` | `linear-gradient(135deg, #2563EB 0%, #4F46E5 55%, #EC4899 100%)` | `linear-gradient(135deg, #1D4ED8 0%, #4338CA 55%, #BE185D 100%)` | Student Wallet Hero Banner |
| `--radius-card` | `20px` | `20px` | Bento cards & hero banner |
| `--radius-pill` | `999px` | `999px` | Action chips, tabs, status badges |

### 1.3 Typography & Elevation
- **UI Font Stack:** `"Plus Jakarta Sans", "Inter", "Segoe UI", system-ui, -apple-system, sans-serif` (no external Google Fonts required; uses clean system fallback if offline).
- **Numeric / Money Stack:** `font-variant-numeric: tabular-nums;` on all `RM` totals, KPI counters, table amounts, and statement figures; monospace (`"Cascadia Code", Consolas, monospace`) for IDs and `SOURCE` badges.
- **Shadows:** Soft elevation (`0 8px 24px -6px rgba(15, 23, 42, 0.08)` in light mode; `0 8px 24px -6px rgba(0, 0, 0, 0.45)` in dark mode).

---

## 2. Layout & Information Architecture Redesign

### 2.1 Top Chrome & Navigation
- **Header:** Brand mark + `Campus Ledger` (`UM Track 8`), segmented pill switcher (`Ledger`, `Assistant` + unread dot/badge), quick `+ Add Expense` button, and Light/Dark theme toggle.
- **Compact Persistence Strip:** Subtle single-line status bar (`3 accounts · 21 transactions · 5 budgets · Synced`) with a `Reload` pill button.
- **Persistent Exception Banner:** High-contrast alert strip (`#exception-banner`) showing Java exception class name + HTTP status + message cleanly at top.

### 2.2 Gradient Student Wallet Hero (Top of Ledger Workspace)
- Replace the flat month header with a **Neo-Campus Gradient Hero Card** (preserving `.month-heading`, `#month-title`, `#ledger-month`, `#stat-expense`, `#btn-add-expense`, and `.month-illustration` for responsive SVG artwork):
  - Displays active month (`December 2026`), month picker, **Spent this month**, **Net Worth**, and **Safe-to-Spend Today (`RM/day`)**.
  - Includes **4 quick-action pill buttons** right inside the hero:
    1. `Add Expense` (`#btn-add-expense`)
    2. `Scan DuitNow` (opens simulated QR / DuitNow transfer modal or auto-categorizer)
    3. `Pay Bill` (jumps/opens Bills panel)
    4. `Transfer` (opens Transfer mode in `#tx-form`)

### 2.3 Bento Analytics & Budget Grid
- **This Month's Budgets + 50/30/20 Split:**
  - Colorful rounded progress pills with threshold tick markers and a top **50/30/20 Malaysian Student Split** stacked bar (`Needs 50% · Wants 30% · Savings 20%`).
- **Tabung Savings Goals + PTPTN Quick Card:**
  - Circular SVG progress rings for student savings goals (*Laptop Fund*, *Emergency Tabung*) alongside an active `PTPTN / Study Loan` summary pill (`1.00% Ujrah · Outstanding RM`).
- **Recent Transactions + Category Icons:**
  - Clean search + collapsible filter/sort bar, crisp category badges (`Food`, `Transport`, `Study`, `Bills`, `Loan Repayment`, `DuitNow`), and expandable row details.

---

## 3. Mandatory UI/UX Bug Fixes (Verified on Localhost)

1. **Fix Dark-Mode Donut Chart Contrast (`app.js`):**
   - `drawAccountDonut` currently resolves `INK()`, `INK_DIM()`, and `CARD()` to static hex strings on render and `applyTheme()` does not redraw SVGs.
   - **Fix:** Use CSS custom properties directly on SVG attributes (`fill="var(--text)"`, `fill="var(--text-dim)"`, `stroke="var(--bg-card)"`) and invoke chart redraw inside `applyTheme()`.
2. **Fix Category Bar Chart Label Truncation (`app.js`):**
   - `drawCategoryChart` currently sets `L = 70` and slices labels to 10 characters (`"Loan Repayment"` → `"Loan Repay"`).
   - **Fix:** Widen `L` (e.g., `108`–`116`) or wrap/truncate at ~18 chars with an SVG `<title>` tooltip containing the full category name.
3. **Wire Live RAG Citations (`AiChatHandler.java`, `PiHarnessService.java`, `app.js`):**
   - Even when `malaysian-finance-rag` MCP calls (`search_knowledge` / `get_document`) succeed in live streaming mode, `donePayload.citations` is empty and `#knowledge-citations` stays `"No citations yet"`.
   - **Fix:** Populate `citations` in the `/api/ai/chat/stream` `done` payload (and/or parse `SOURCE|TITLE|URL` from `search_knowledge`/`get_document` tool results in `app.js`) so both inline `Sources for this answer` and the sidebar `Cited Knowledge Sources` render clickable source links.
4. **Fix Transaction Modal & Banking Form Context Leaks (`index.html`, `app.js`):**
   - Relabel `"Paid from"` dynamically: `"Paid from"` (`EXPENSE`), `"Deposit to"` (`INCOME`), `"From account"` (`TRANSFER`).
   - Hide `"Force override budget limit"` (`allowOverBudget`) when transaction type is `INCOME` or `TRANSFER`, and hide it in `#cash-form` when `Action = Deposit`.
   - Update `#tx-form-cancel` `aria-label` dynamically (`"Close dialog"` or matching `"Add income"` / `"Add transfer"`).
5. **Replace Hidden `<select id="banking-task">` with Pill Tabs + Isolate Officer Mode (`index.html`, `app.js`):**
   - Render visible segmented pill tabs (`Deposit / Withdraw`, `Pay a Bill`, `Payees`, `DuitNow Transfer`, `Loans`, `Monthly Statement`) so users discover all banking features immediately.
   - Move `Bank Officer` behind a clear role toggle / collapsible **Officer Admin** drawer (`Lock / Unlock Officer Mode`) so the `Officer Token` field isn't mixed into everyday student tasks.
   - **Important for tests:** Keep `<select id="banking-task">` hidden/synced (or update `src/test/web/ui.test.cjs` line 168) so automated tests continue passing.
6. **Add Monthly Statement Browser Export (`app.js`):**
   - Keep the saved server path info (`data/reports/...`) and add **Download `.txt`**, **Download `.csv`**, and **Print Statement** buttons generated from the statement JSON response.
7. **Fix Desktop Wrapping & Mobile Table Clipping (`styles.css`):**
   - Prevent `"This month's budgets"` + `"Manage budgets"` from wrapping onto 2 lines on `1280px` desktop.
   - Below `640px` (`@media (max-width: 640px)`), stack wide tables (`Loans`, `Budgets`, `Accounts`) into clean mobile summary cards so status pills (`ACTIVE`, `PENDING`) never clip mid-word.
8. **Collapse AI Reasoning & MCP Tool Payloads by Default (`app.js`):**
   - Collapse `Thinking` and raw JSON `TOOL CALLS` inside a compact summary pill (`✓ 4 MCP calls · 140ms`) so the formatted answer appears immediately above the fold on both desktop and mobile.

---

## 4. New Malaysian Student Fintech Features (Java Backend + Frontend)

> **Architecture Rule:** 100% of calculations, data structures (`T[] + int count`), filtering, sorting, and `.txt` persistence live in `src/main/java/my/um/fop/`. Frontend JS only renders JSON from Java endpoints.

1. **Safe-to-Spend Daily Runway (`AnalyticsService.java`):**
   - Compute `liquidBalance` (sum of `SavingsAccount` + `StudentEWalletAccount`), `remainingDaysInMonth`, and `safeDailySpend = liquidBalance / remainingDaysInMonth` (using `BigDecimal.divide(..., 2, RoundingMode.HALF_UP)`).
   - Return in `GET /api/analytics/summary` and display in the Neo-Campus Hero Card.
2. **50/30/20 Student Budget Benchmark & Auto-Setup (`AnalyticsService.java`, `FinanceHandler.java`):**
   - Map expense categories in Java to `NEEDS` (`Food`, `Transport`, `Bills`, `Study`), `WANTS` (`Entertainment`, `Shopping`, `Other`), and `SAVINGS` (net positive savings / loan principal).
   - Return actual vs. `50% / 30% / 20%` targets in `/api/analytics/summary`.
   - Optional UI button: **"Apply 50/30/20 Budgets"** calling `POST /api/budgets` based on current monthly income.
3. **Tabung Savings Goals (`model/SavingsGoal.java` or `data/goals.txt` + `LedgerService.java`):**
   - Add a `SavingsGoal` model (`GOAL|ID|NAME|TARGET_MYR|SAVED_MYR|ACCOUNT_ID|DEADLINE_ISO`) persisted in `data/goals.txt` via `RecordTable<SavingsGoal>` (plain array + `int count`, 2-arg `split("\\|", -1)`).
   - Expose `GET/POST/DELETE /api/goals` and `POST /api/goals/{id}/contribute` in `FinanceHandler`.
   - Render circular SVG progress rings in the Neo-Campus dashboard.
4. **PTPTN Ujrah & Post-Graduation Simulator (`Loans` Panel):**
   - For `STUDY` loans (or via a quick calculator toggle in `Loans`), allow students to preview the **12-month post-graduation grace period**, **1% Ujrah** total fee, monthly instalment, and **10%–15% early-settlement** scenarios (cross-linked to `knowledge/epf_kwsp_ptptn_student.md`).
5. **LHDN Student & Lifestyle Relief Tracker (`AnalyticsService.java`):**
   - Support an optional `reliefTag` (`NONE`, `LIFESTYLE_TECH`, `BOOKS`, `INTERNET`, `SPORTS`, `SSPN`) in transaction `extraField` / metadata and aggregate YTD eligible spend against the **RM 2,500** LHDN Lifestyle cap in `/api/analytics/summary` (cross-linked to `knowledge/lhdn_tax_reliefs.md`).
6. **Simulated DuitNow QR / eWallet Auto-Categorizer Preview (`FinanceHandler.java`, `app.js`):**
   - Upgrade `sync_duitnow_feed` / hero **"Scan DuitNow"** with a preview step showing Java-inferred categories (*Mamak / GrabFood → Food*, *RapidKL → Transport*, *Popular → Study*) before committing.
7. **One-Click AI Action Proposals (`Apply to Ledger`) (`AssistantService.java` / `app.js`):**
   - When the Assistant outputs structured suggestions (e.g. creating a budget or logging a recurring savings transfer), render an inline **Apply / Prefill** action card below the message that pre-fills or submits to the Java API with user confirmation.

---

## 5. Regression Selectors & Constraints Checklist

Do **not** break or remove these selectors asserted by `src/test/web/ui.test.cjs` (unless deliberately updating the test alongside the UI):
- Tabs & Theme: `#tab-btn-viz`, `#tab-btn-ai`, `#btn-theme-toggle`
- Hero & Artwork: `.month-heading`, `#month-title`, `#ledger-month`, `#stat-expense`, `#btn-add-expense`, `.month-illustration img` (`month-ledger.svg` at `>= 768px`, `ledger-receipt.svg` at `< 768px`)
- Transaction Modal: `#receipt`, `#tx-form`, `#receipt-amount`, `#receipt-error`, `#tx-form-account`, `#tx-form-type`, `#tx-form-secondary`, `#transaction-options`, `#save-expense`, `#btn-add-tx`
- Tables & Gauges: `#accounts-tbody`, `#budgets-tbody`, `#transactions-tbody`, `#gauges`, `#ledger-filters`, `#tx-filter-q`, `#tx-filter-form`, `#save-feedback`, `#spending-error`, `#retry-spending`, `#btn-reload-data`
- Banking Switcher: `#banking-task` and `[data-banking-task]` panels (`cash`, `bills`, `payees`, `duitnow`, `loans`, `officer`, `statement`)
- AI Assistant: `#quick-chips`, `#chat-log .citation-list`, `#ai-mode-badge`

---

## 6. Verification Gates (Must All Pass After Implementation)

1. **Java Compile & Unit Tests:**
   - Compile `src/main/java` with `javac -encoding UTF-8 -Xlint:all` (0 errors/warnings).
   - Compile & run `my.um.fop.TestRunner` with `-ea` (all tests pass).
2. **Zero-Collections Static Audit (`AGENTS.md` §8.1):**
   - Run the Python string/comment-stripped regex audit across `src/**/*.java` — must return **0 violations** (no `List`, `Map`, `Set`, `ArrayList`, `HashMap`, `Arrays`, `Stream`, `Optional`, `var`, `System.arraycopy`, 1-arg `split("\\|")`, `new BigDecimal(double)`).
3. **MCP & Java Integration Tests:**
   - `node --test src/test/mcp/finance-java.test.js`
4. **Playwright Web UI Regression (`src/test/web/ui.test.cjs`):**
   - Verify desktop (`1440px`, `1280px`, `1024px`, `820px`, `768px`) and mobile (`390px`, `320px`) with zero horizontal overflow (`scrollWidth <= innerWidth`), both Light and Dark themes, and `0` console/page errors.
5. **Live Browser Walkthrough:**
   - Start server on `127.0.0.1:8080`, verify all tabs, Banking pills, Officer drawer, SVG charts in Dark & Light modes, Monthly Statement download, and Assistant RAG citations.
