# Campus Ledger — Malaysian Student Budget & Expense Tracker

**Universiti Malaya — WIX1002 Fundamentals of Programming (FOP)**
**Track 8:** Fintech & Personal Finance — *Student Budget & Expense Tracker*

A self-hosted, Malaysia-focused personal finance system for university students managing PTPTN loans,
DuitNow/FPX payments, budgets, and savings.

- **Pure Java 21 backend** (`com.sun.net.httpserver.HttpServer`, zero external JARs). All domain logic,
  validation, analytics, and JSON serialization live in Java. Storage uses **plain `T[]` arrays + `int`
  counters** — no Java Collections Framework, no streams, no `var` (WIX1002 Part A compliance).
- **AI via Pi agent:** `@earendil-works/pi-coding-agent` (`pi-config/`) running **ILMU-GLM-5.3** — built by
  YTL AI Labs in partnership with Z.ai on sovereign Malaysian infrastructure, adopted first at Universiti
  Malaya via the ILMUcode program — with direct bank, analyzer, and RAG MCP tools (`pi-config/mcp.json`).
- **Web GUI** (static HTML/CSS/JS in `src/main/resources/web/`): Overview, Transfer and History tabs, a More menu (Accounts, Budgets, Insights, Loans, Officer, Demos) and a floating Assistant window, plus an optional `Scanner` text
  menu (`--bank-menu`), both backed by the same Java ledger.

## UN Sustainable Development Goals

- **SDG 4 — Quality Education (primary):** The AI financial harness teaches financial literacy through
  conversation: students ask about PTPTN repayment, EPF i-Saraan, LHDN tax reliefs, PIDM protection, and
  BNM scam awareness, and receive cited answers from the curated Malaysian corpus in `knowledge/*.md`
  (served to the LLM as the `search_knowledge` / `get_document` MCP tools). Budget burn-rate gauges,
  anomaly badges, and savings analytics turn abstract "50/30/20" rules into visible, personal feedback.
- **SDG 8 — Decent Work & Economic Growth:** The tool builds habits of tracking income (part-time work,
  allowances), planning monthly cashflow, and simulating loans and savings interest — foundational
  financial capability for young Malaysians entering the workforce.
- **SDG 1 — No Poverty (supporting):** Explicit PTPTN loan tracking, budget alerts before overspend, and
  loan-approval workflows help students avoid debt traps and predatory borrowing.

## Quick Start

### Option A — Docker Compose

Docker Compose injects `.env` as environment variables.

```bash
cp -n .env.example .env      # then set ILMU_API_KEY=sk-... in .env (required for AI chat)
docker compose up --build -d
# open http://127.0.0.1:8080
```

### Option B — Bare JDK 21 (lecturer / self-launch, no Docker)

Requires **JDK 21** and, for live AI chat + MCP tools, **Node.js 22+** with the Pi coding agent CLI
installed globally (Docker Compose already bundles both):

```bash
npm install -g @earendil-works/pi-coding-agent
pi --version   # verify `pi` is on PATH
```

Java loads `config.txt` directly from the working directory (**Java never reads `.env`**; environment
variables take precedence when both are set).

These commands work identically on **Windows (PowerShell or Command Prompt), macOS, and Linux**:

```text
# 0. Copy config.txt.example -> config.txt and set ILMU_API_KEY=... (required for AI chat)
#    PowerShell / macOS / Linux: cp config.txt.example config.txt
#    Windows Command Prompt:     copy config.txt.example config.txt

# 1. Compile
javac -encoding UTF-8 -Xlint:all --source-path src/main/java -d out src/main/java/my/um/fop/Main.java

# 2. Launch the Web GUI (default) at http://127.0.0.1:8080
java -cp out my.um.fop.Main

# 3. Or launch the Scanner CLI text menu (shares the same HTTP server & ledger)
java -cp out my.um.fop.Main --bank-menu
```

The `--bank-menu` mode offers a Customer menu and a Bank officer menu (loan approve/reject, monthly
interest). The officer token comes from `FOP_OFFICER_TOKEN` (environment or `config.txt`); when unset, a
random token is generated and printed at startup. The web GUI's officer actions use the same token.

### Install on a phone (PWA)

The web GUI is an installable app: `manifest.webmanifest` (standalone display, Campus Ledger icons)
and `sw.js`, a service worker that caches only the static shell (HTML, CSS, JS, icons, fonts) and never
`/api/*`, so balances always come from the running Java server. Browsers offer *Install app* / *Add to
Home screen* only in a secure context: `https://`, `localhost` or `127.0.0.1`. In the Android emulator,
`http://10.0.2.2:8080` shows the phone layout but cannot install; map the port instead and open
`http://localhost:8080` in the emulator's Chrome:

```bash
adb reverse tcp:8080 tcp:8080
```

### Configuration keys

| Variable | Where | Default | Purpose |
|---|---|---|---|
| `ILMU_API_KEY` | `.env` (Docker) or `config.txt` (bare JDK); env vars win | *(blank)* | Key for `https://api.ilmu.ai/v1`. Required for AI chat. |
| `ILMU_MODEL` | same | `ilmu/ilmu-glm-5.3` | Model passed to `pi --model`. |
| `PI_CODING_AGENT_DIR` | same | `pi-config` | Pi agent directory (`models.json`, `mcp.json`, `settings.json`). |
| `FOP_DATA_DIR` | same | `data` | Pipe-delimited persistence directory. |
| `FOP_KNOWLEDGE_DIR` | same | `knowledge` | RAG corpus directory. |
| `FOP_BIND_ADDRESS` | same | `127.0.0.1` | HTTP listener address. |
| `FOP_OFFICER_TOKEN` | same | *(random, printed at startup)* | Bank officer token for loan/interest endpoints. |

## AI Behavior — Fail-Fast, No Fallback

There is **no** offline AI fallback. If `ILMU_API_KEY` is missing/blank, the `pi` CLI is unavailable, the
ILMU API returns an auth/quota error (e.g. HTTP 429 `billing.token_quota_exhausted`, 402), or the
subprocess times out, the backend throws **`AIServiceException`** (HTTP 503/502). The HTTP API returns a
structured error and the web GUI shows a prominent error banner/panel — every other feature (accounts,
transactions, budgets, analytics, CLI) keeps working normally.

- The `knowledge/*.md` corpus is **not** an answer engine — it is exposed to the LLM only via the MCP
  tools `search_knowledge` and `get_document`, which are thin bridges to the Java `KnowledgeRagService`.
- Every AI reply shown to the user is appended to **`data/ai_log.txt`** as
  `TIMESTAMP|MODEL|PROMPT|REPLY` (see `PiHarnessService.appendAiLog`).

## Architecture & Persistence

```text
src/main/java/my/um/fop/   Main.java · model/ · repository/ (T[] + int count) · service/
                           exception/ (custom exceptions) · ai/PiHarnessService.java
                           http/ (FinanceHandler, AiChatHandler, KnowledgeHandler, ...)
src/main/resources/web/    Web GUI (index.html, styles.css, app.js)
pi-config/                 Pi agent dir: models.json, mcp.json, settings.json
mcp/                       Thin JSON-RPC stdio→HTTP adapters (bank, analyzer, rag) — no business logic
knowledge/                 Malaysian finance RAG corpus (*.md)
data/                      Pipe-delimited persistence (*.txt)
```

All records are parsed/saved in Java with 2-arg `line.split("\\|", -1)` and atomic
`.tmp` → `renameTo` writes under a lock. Startup/reload reconstructs records without re-applying
transaction effects (balances are stored post-transaction).

| File | Format (columns) | Example line |
|---|---|---|
| `data/accounts.txt` (5) | `ACCOUNT_TYPE\|ID\|NAME\|BALANCE_MYR\|EXTRA_FIELD` | `SAVINGS\|ACC-001\|Maybank Student Savings\|1250.00\|20.00` |
| `data/transactions.txt` (9) | `TX_TYPE\|ID\|ACCOUNT_ID\|CATEGORY\|AMOUNT_MYR\|DATE_ISO\|DESCRIPTION\|FLAGGED\|EXTRA_FIELD` | `EXPENSE\|TX-101\|ACC-001\|Food & Dining\|12.50\|2026-03-15\|Nasi Kandar Pelita\|false\|DuitNow QR` |
| `data/budgets.txt` (6) | `BUDGET\|ID\|CATEGORY\|MONTHLY_LIMIT_MYR\|ALERT_THRESHOLD_PCT\|MONTH_YYYY_MM` | `BUDGET\|BDG-01\|Food & Dining\|450.00\|80\|2026-03` |
| `data/bills.txt` (8) | `BILL\|ID\|NAME\|MONTHLY\|AMOUNT_MYR\|DUE_DATE\|SCHEDULED_DAY\|LAST_MONTH` | `BILL\|B-01\|Internet\|true\|69.00\|2026-12-15\|15\|` |
| `data/payments.txt` (6) | `PAYMENT\|ID\|BILL_ID\|OCCURRENCE_MONTH\|TRANSACTION_ID\|AMOUNT_MYR` | `PAYMENT\|TX-102\|B-01\|2026-12\|TX-102\|69.00` |
| `data/loans.txt` (10) | `LOAN\|ID\|ACCOUNT_ID\|LOAN_TYPE\|PRINCIPAL_MYR\|ANNUAL_RATE_PCT\|TERM_MONTHS\|OUTSTANDING_MYR\|START_DATE\|STATUS` | `LOAN\|L001\|A001\|STUDY\|3000.00\|1.00\|24\|2850.00\|2026-12-03\|ACTIVE` |
| `data/payees.txt` (6) | `PAYEE\|ID\|NAME\|PROXY_TYPE\|PROXY_VALUE\|BANK_NAME` | `PAYEE\|P001\|Ali bin Abu\|MOBILE\|0123456789\|Maybank` |
| `data/savedbills.txt` (5) | `SAVEDBILL\|ID\|BILLER\|ACCOUNT_NO\|NICKNAME` | `SAVEDBILL\|SB-01\|TNB\|220012345678\|Home` |
| `data/links.txt` (7) | `LINK\|ACCOUNT_ID\|PROVIDER\|REMOTE_REF\|LINKED_AT\|LAST_SYNCED\|STATUS` | `LINK\|TNG-EW\|TNG\|tng-main\|2026-12-08T09:15:02Z\|2026-12-08T09:15:02Z\|CONNECTED` |
| `data/assistant.txt` | Assistant/persona feed records (survives restarts; see `AssistantService`) | — |
| `data/ai_log.txt` | `TIMESTAMP\|MODEL\|PROMPT\|REPLY` audit log, one line per AI reply | — |
| `data/reports/` | Generated monthly statements (`statement_<key>_<YYYY-MM>.txt`) | — |
| `knowledge/*.md` | Line 1 header: `SOURCE\|TITLE\|URL\|UPDATED_DATE` (BNM, DuitNow/FPX, EPF/PTPTN, LHDN, PIDM/ASNB, budgeting) | — |

## HTTP API Summary

Custom exceptions return `{ "error": "<SimpleName>", "message": "...", "timestamp": "<ISO-8601>" }`.

| Method & Path | Purpose |
|---|---|
| `GET /` | Web GUI (assets from `src/main/resources/web/`). |
| `GET /api/health` | Service health: model, agent dir, `fallbackPolicy`, `apiKeyConfigured`. |
| `POST /api/ai/chat` (`{"prompt":"..."}`) · `GET /api/ai/chat?prompt=...` · `POST /api/ai/chat/stream` | Pi agent chat (SSE variant available); `AIServiceException` on any AI failure. |
| `GET /api/knowledge/search?query=&limit=&sourceFilter=` · `GET /api/knowledge/document?filename=&section=` | Java keyword-overlap RAG over `knowledge/*.md` (backing the MCP tools). |
| `GET/POST /api/accounts`, `GET/DELETE /api/accounts/{id}` | Account CRUD (`DuplicateAccountException` on duplicate ID). |
| `POST /api/accounts/{id}/deposit` · `/withdraw` · `GET /api/accounts/{id}/statement?month=YYYY-MM` | Deposit/withdraw; monthly statement written to `data/reports/`. |
| `GET/POST /api/transactions` (`type`,`accountId`,`category`,`amount`,`date`, optional `allowOverBudget`) · `GET/DELETE /api/transactions/{id}` | Polymorphic expense/income/transfer application & reversal; `BudgetLimitExceededException` unless overridden. |
| `POST /api/transactions/sync-duitnow` | Import mock DuitNow/TNG feed (deduplicated). |
| `GET/POST /api/budgets`, `PUT/DELETE /api/budgets/{id}` | Category budgets (limit + alert threshold). |
| `GET /api/analytics/summary` | Category spending, monthly cashflow, budget burn rates, account distribution, flagged anomalies, and the safe-to-spend estimate after reserves and bills. |
| `GET/POST /api/bills`, `PUT/DELETE /api/bills/{id}` | Schedule one-time or monthly bills. Use `scheduledBillId` and `scheduledDueDate` on `POST /api/payments/bill` to link a payment. |
| `GET/POST /api/payees`, `DELETE /api/payees/{id}` · `POST /api/payments/bill` · `POST /api/payments/duitnow` | Payee directory, bill payment, DuitNow transfer. |
| `GET/POST /api/saved-bills`, `DELETE /api/saved-bills/{id}` · `GET /api/payments/billers` | The user's saved billers and account numbers. Pass `savedBillId` on `POST /api/payments/bill` to pay one. The billers list gives each biller's label, group, input kind (account or mobile number) and logo. |
| `GET /api/providers` · `POST /api/providers/{code}/link` · `POST /api/providers/{code}/sync` · `POST /api/providers/sync` · `DELETE /api/providers/{code}` | Read-only mock connections to Maybank, CIMB, Public Bank, RHB, Hong Leong, AmBank, TNG eWallet, Boost, ShopeePay, GXBank, Boost Bank, AEON Bank and Ryt Bank. Linking adds the provider's accounts and imports its transaction feed; sync imports entries not yet in the ledger; `DELETE` disconnects and keeps the accounts and history as manual. No real bank is contacted. |
| `GET/POST /api/loans`, `GET /api/loans/{id}`, `POST /api/loans/{id}/pay` | PTPTN-style loan apply/check/repay. |
| `POST /api/loans/{id}/approve` · `/reject` · `POST /api/interest` | Officer actions — require `Authorization: Bearer <FOP_OFFICER_TOKEN>`. |
| `GET /api/system/persistence-status` · `POST /api/system/reload` | Record counts, timestamps, `lastSaveError`; reload validates files (`CorruptedDataFileException` → HTTP 422). |
| `GET /api/assistant/*` · `/api/system/personas` | Assistant feed/settings and persona demo controls. |

Money fields are decimal strings; dates are `YYYY-MM-DD`; budget months are `YYYY-MM`. The MCP servers in
`mcp/` (bank, analyzer, RAG) hold no business logic — every tool forwards to these Java endpoints
(`FOP_API_BASE_URL`, default `http://127.0.0.1:8080`).

## Verification Gates

```bash
# Secret-leak audit (must return no matches)
! rg -n 'sk-[A-Za-z0-9]{16,}' src/ mcp/ pi-config/ knowledge/ README.md docker-compose.yml .env.example

# Zero-collections / JDK-trap audit — see AGENTS.md §8.1 (string/comment-stripped, must return 0 violations)
```

Manual gates: every multi-element holder uses `Type[]` + `int count` with manual resize/left-shift loops;
persistence round-trips across restart (`docker compose restart`) without double-applying balances;
AI chat fails fast with `AIServiceException` when `ILMU_API_KEY` is unset.
