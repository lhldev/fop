# fop — Malaysian Student Budget & Expense Tracker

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
- **Two-tab web GUI** (static HTML/CSS/JS in `src/main/resources/web/`) plus an optional `Scanner` text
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

```bash
cp -n config.txt.example config.txt   # then set ILMU_API_KEY=... in config.txt

# 1. Compile
mkdir -p out
javac -encoding UTF-8 -Xlint:all -d out $(find src/main/java -name "*.java")

# 2. Launch the Web GUI (default) at http://127.0.0.1:8080
java -Dfile.encoding=UTF-8 -cp out:src/main/resources my.um.fop.Main

# 3. Or launch the Scanner CLI text menu (shares the same HTTP server & ledger)
java -Dfile.encoding=UTF-8 -cp out:src/main/resources my.um.fop.Main --bank-menu
```

The `--bank-menu` mode offers a Customer menu and a Bank officer menu (loan approve/reject, monthly
interest). The officer token comes from `FOP_OFFICER_TOKEN` (environment or `config.txt`); when unset, a
random token is generated and printed at startup. The web GUI's officer actions use the same token.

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
src/main/resources/web/    Two-tab GUI (index.html, styles.css, app.js)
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
| `data/loans.txt` (10) | `LOAN\|ID\|ACCOUNT_ID\|LOAN_TYPE\|PRINCIPAL_MYR\|ANNUAL_RATE_PCT\|TERM_MONTHS\|OUTSTANDING_MYR\|START_DATE\|STATUS` | `LOAN\|L001\|A001\|STUDY\|3000.00\|1.00\|24\|2850.00\|2026-12-03\|ACTIVE` |
| `data/payees.txt` (6) | `PAYEE\|ID\|NAME\|PROXY_TYPE\|PROXY_VALUE\|BANK_NAME` | `PAYEE\|P001\|Ali bin Abu\|MOBILE\|0123456789\|Maybank` |
| `data/assistant.txt` | Assistant/persona feed records (survives restarts; see `AssistantService`) | — |
| `data/ai_log.txt` | `TIMESTAMP\|MODEL\|PROMPT\|REPLY` audit log, one line per AI reply | — |
| `data/reports/` | Generated monthly statements (`statement_<key>_<YYYY-MM>.txt`) | — |
| `knowledge/*.md` | Line 1 header: `SOURCE\|TITLE\|URL\|UPDATED_DATE` (BNM, DuitNow/FPX, EPF/PTPTN, LHDN, PIDM/ASNB, budgeting) | — |

## HTTP API Summary

Custom exceptions return `{ "error": "<SimpleName>", "message": "...", "timestamp": "<ISO-8601>" }`.

| Method & Path | Purpose |
|---|---|
| `GET /` | Two-tab web GUI (assets from `src/main/resources/web/`). |
| `GET /api/health` | Service health: model, agent dir, `fallbackPolicy`, `apiKeyConfigured`. |
| `POST /api/ai/chat` (`{"prompt":"..."}`) · `GET /api/ai/chat?prompt=...` · `POST /api/ai/chat/stream` | Pi agent chat (SSE variant available); `AIServiceException` on any AI failure. |
| `GET /api/knowledge/search?query=&limit=&sourceFilter=` · `GET /api/knowledge/document?filename=&section=` | Java keyword-overlap RAG over `knowledge/*.md` (backing the MCP tools). |
| `GET/POST /api/accounts`, `GET/DELETE /api/accounts/{id}` | Account CRUD (`DuplicateAccountException` on duplicate ID). |
| `POST /api/accounts/{id}/deposit` · `/withdraw` · `GET /api/accounts/{id}/statement?month=YYYY-MM` | Deposit/withdraw; monthly statement written to `data/reports/`. |
| `GET/POST /api/transactions` (`type`,`accountId`,`category`,`amount`,`date`, optional `allowOverBudget`) · `GET/DELETE /api/transactions/{id}` | Polymorphic expense/income/transfer application & reversal; `BudgetLimitExceededException` unless overridden. |
| `POST /api/transactions/sync-duitnow` | Import mock DuitNow/TNG feed (deduplicated). |
| `GET/POST /api/budgets`, `PUT/DELETE /api/budgets/{id}` | Category budgets (limit + alert threshold). |
| `GET /api/analytics/summary` | Category spending, monthly cashflow, budget burn rates, account distribution, flagged anomalies (>2× category average). |
| `GET/POST /api/payees`, `DELETE /api/payees/{id}` · `POST /api/payments/bill` · `POST /api/payments/duitnow` | Payee directory, bill payment, DuitNow transfer. |
| `GET/POST /api/loans`, `GET /api/loans/{id}`, `POST /api/loans/{id}/pay` | PTPTN-style loan apply/check/repay. |
| `POST /api/loans/{id}/approve` · `/reject` · `POST /api/interest` | Officer actions — require `Authorization: Bearer <FOP_OFFICER_TOKEN>`. |
| `GET /api/system/persistence-status` · `POST /api/system/reload` | Record counts, timestamps, `lastSaveError`; reload validates files (`CorruptedDataFileException` → HTTP 422). |
| `GET /api/assistant/*` · `/api/system/personas` | Assistant feed/settings and persona demo controls. |

Money fields are decimal strings; dates are `YYYY-MM-DD`; budget months are `YYYY-MM`. The MCP servers in
`mcp/` (bank, analyzer, RAG) hold no business logic — every tool forwards to these Java endpoints
(`FOP_API_BASE_URL`, default `http://127.0.0.1:8080`).

```json
{
  "status": "ok",
  "service": "fop-java-pi-backend",
  "agentDir": "pi-config",
  "model": "ilmu/ilmu-glm-5.3",
  "fallbackPolicy": "automatic",
  "apiKeyConfigured": false,
  "webAccessExtension": true
}
```

**Example `POST /api/ai/chat` Response (Offline Fallback):**

```json
{
  "mode": "Deterministic RAG Fallback (Offline)",
  "model": "ilmu/ilmu-glm-5.3",
  "agentDir": "pi-config",
  "webAccessEnabled": true,
  "answer": "Here is what the local knowledge base says:\n\n[PIDM-ASNB] PIDM RM 250,000 Deposit Insurance & ASNB Guide — Section: 1. PIDM Deposit Insurance System (DIS)\n...\n(Deterministic offline answer — keyword retrieval over knowledge/*.md)",
  "citations": [
    "PIDM-ASNB|PIDM RM 250,000 Deposit Insurance & ASNB Guide|https://www.pidm.gov.my/general/how-we-protect-you/dis"
  ],
  "fallbackReason": "ILMU_API_KEY is not set"
}
```

### 5.2 Direct MCP Tools (`mcp/rag-server.js` — Thin HTTP Bridge)

Registered under server `malaysian-finance-rag` in `pi-config/mcp.json` with `"exposure": "direct"`. `mcp/rag-server.js` holds **no** RAG logic: each tool is a thin JSON-RPC $\rightarrow$ HTTP adapter that forwards to the Java `KnowledgeRagService` endpoints over `FOP_API_BASE_URL` (default `http://127.0.0.1:8080`).

| MCP Tool (`mcp__malaysian-finance-rag__<tool>`) | Parameters | Purpose |
|---|---|---|
| `search_knowledge` | `query` (required), `limit` (default `5`, max `20`), `sourceFilter` (optional) | `GET /api/knowledge/search`. Integer keyword-overlap retrieval (heading 3, keywords 2, body 1, source 2, phrase bonus 5) executed in Java; returns `results` plus `SOURCE\|TITLE\|URL` citations. |
| `get_document` | `filename` (required, with or without `.md`), `section` (optional heading) | `GET /api/knowledge/document`. Returns full document metadata + section list, or one section's body, parsed from the `SOURCE\|TITLE\|URL\|UPDATED_DATE` header. |
| `hello_world` | *(none)* | `GET /api/health`. Connectivity check that echoes the Java backend status. |

All three tools return the Java backend's JSON verbatim (pretty-printed); a backend error or an unreachable backend is surfaced as an MCP tool result with `isError: true`.

---

### 5.3 Financial MCP tools

Pi discovers tools from `malaysian-bank` and `financial-analyzer`. Both call `FinanceHandler` in the running Java server. A browser can use the same endpoints directly. The ledger starts empty on a fresh installation. Create an account before recording a transaction.

| Tool | Java request | Arguments |
|---|---|---|
| `list_accounts` | GET /api/accounts | None |
| `create_account` | POST /api/accounts | `id`, `type` (SAVINGS, STUDENT_EWALLET, STABLECOIN), `name`, `balance`, optional `extraField` |
| `delete_account` | DELETE /api/accounts/{id} | `id` |
| `list_transactions` | GET /api/transactions | Optional query fields `accountId`, `category`, `type`, `q`, `sortBy`, `order` |
| `create_transaction` | POST /api/transactions | `type` (EXPENSE or INCOME), `accountId`, `category`, `amount`, `date`, optional `id`, `description`, `extraField`, `allowOverBudget` |
| `transfer_funds` | POST /api/transactions with `type=TRANSFER` | `accountId`, `targetAccountId`, `amount`, `date`, optional `id`, `description` |
| `sync_duitnow_feed` | POST /api/transactions/sync-duitnow | `accountId`. Java supplies the mock feed and deduplicates repeated imports. |
| `get_account`, `get_transaction`, `get_loan` | GET /api/accounts/{id}, /api/transactions/{id}, /api/loans/{id} | `id` |
| `deposit`, `withdraw` | POST /api/accounts/{id}/deposit or /withdraw | `accountId`, `amount`, optional `description` and `date` |
| `get_statement` | GET /api/accounts/{id}/statement | `accountId`, `month`. Returns the statement and its path under the data directory’s `reports/` folder. |
| `pay_bill` | POST /api/payments/bill | `accountId`, `biller`, `billAccountNo`, `amount`, optional `date` |
| `list_payees`, `add_payee`, `delete_payee` | GET/POST /api/payees or DELETE /api/payees/{id} | To add, supply `name`, `proxyType`, `proxyValue`, and optionally `id` and `bankName`. To delete, supply `id`. |
| `duitnow_transfer` | POST /api/payments/duitnow | `accountId`, `payeeId`, `amount`, optional `description` and `date` |
| `list_loans`, `apply_loan` | GET or POST /api/loans | To apply, supply `accountId`, `loanType`, `principal`, and `termMonths`. |
| `pay_loan` | POST /api/loans/{id}/pay | `id`, `amount`, optional `accountId` and `date` |
| `get_analytics_summary` | GET /api/analytics/summary | None |
| `list_budgets` | GET /api/budgets | None |
| `upsert_budget` | POST /api/budgets or PUT /api/budgets/{id} | `category`, `month`, `monthlyLimit`, integer `alertThresholdPct`. Omit `id` to create with a Java-generated ID, supply an existing `id` to update. |
| `delete_budget` | DELETE /api/budgets/{id} | `id` |

Money fields are decimal strings, dates use YYYY-MM-DD, and budget months use YYYY-MM. Successful calls return the Java JSON. Rejected calls preserve the HTTP status and Java error body. The adapters send each mutation once. Java owns balances, validation, persistence and calculations.

Run `node --test src/test/mcp/finance.test.js` from the repo root to exercise both servers over stdio with a local HTTP fixture. This test needs Node 22 or later. For integration with Java the default backend is `http://127.0.0.1:8080`. Set `FOP_API_BASE_URL` in the MCP process environment to use another backend origin.

**Verify the real backend.** Run `node --test src/test/mcp/finance-java.test.js` with Node 22+ and JDK 21+ on PATH. It compiles Java, exercises MCP and HTTP against temporary data, and restarts the JVM. For example, an expense of RM12.50 against a new RM100 e-wallet yields RM87.50 in `GET /api/accounts` and RM12.50 of category spending in `GET /api/analytics/summary`.

**Simulation rules.** Amounts use MYR with up to two decimal places. The per-transaction cap is RM1,000,000. Student wallets have a RM1,500 balance cap. Existing wallets above the cap can spend down their balance. Savings accounts may set a minimum reserve in `extraField` (default RM0). Stablecoin accounts pay a simulated flat RM1 on outgoing expenses and transfers. Other accounts have zero fees. Budget spending and cashflow use transaction face amounts. Fees affect balances, and transfers are excluded from income and expenses. Mock feed sync adds one RM25 allowance dated 2026-11-01 per account and recognizes it on subsequent imports. Statements show the opening and closing balance for the requested month (the closing balance is today's balance minus anything dated after that month), alongside `currentBalance`. The categories "Loan Disbursement", "Loan Repayment" and "Savings Interest" are reserved for bank operations, so `POST /api/transactions` rejects them (case-insensitive) with HTTP 400. For `POST /api/accounts/{id}/deposit` and `/withdraw`, the account in the URL is the one used; a different `accountId` in the body is rejected with HTTP 400.

**Loan decisions.** Officers use `POST /api/loans/{id}/approve` or `POST /api/loans/{id}/reject` with `Authorization: Bearer <token>`. Read the token from the server startup console or `docker compose logs fop`. It changes when the server restarts. Approval takes an empty JSON object with `Content-Type: application/json`. Applying for a loan is rejected with HTTP 400 when the principal would push the account past its maximum balance (for example the RM1500 student e-wallet cap). Loan repayments are never held to a category budget, while withdrawals, bill payments and DuitNow transfers can pass `"allowOverBudget": true` to override one. The MCP bank tools support applying for, checking and repaying loans. Officers also run `POST /api/interest` with the same bearer token and a JSON body such as `{"month":"2026-10"}`. It credits each SAVINGS account with one month of interest at 2.50% a year (balance x 2.50 / 1200, rounded to the cent) as a "Savings Interest" income dated the last day of that month. It uses the balance when the officer runs it, and running the same month twice credits nothing the second time. This is separate from the flat loan interest, which is still charged up front. There is no MCP tool for it.

**Summary response.** `categorySpending` gives each category and its total spent. `monthlyCashflow` gives each month, income and expense. `budgetBurnRates` includes the limit, spending, percentage, alert threshold and over-budget flag. `accountDistribution` groups account balances and counts by type. `flaggedAnomalies` includes expenses above twice their category average, expenses in a month at or above its budget alert threshold, and historical flags loaded from disk.

**Persistence and reversals.** Java saves UTF-8 snapshots in `FOP_DATA_DIR`. A commit marker allows startup to finish an interrupted multi-file save. Reloading the transaction history preserves the stored balances. `GET /api/system/persistence-status` returns record counts, paths, timestamps and errors. `POST /api/system/reload` validates the files and reports corrupt records with HTTP 422. `DELETE /api/transactions/{id}` reverses both sides of a transfer or the full effect of an ordinary income or expense. Loan disbursements and repayments are protected from deletion. Accounts with an open loan or transaction history are also protected from deletion.

Keep the data tables and format markers together when backing up the ledger. Older three-table snapshots and five-table bank snapshots (`.finance-v2`) still load. New saves add `goals.txt` and `.finance-goals`. Missing or unreadable tables required by a marker block edits. Restore the files and call `POST /api/system/reload` to resume. A fresh installation can start with an empty data directory.

## 6. Environment Variables

Resolved from OS environment variables, JVM system properties (`-DKEY=VALUE`), or `.env` in the working directory:

| Variable | Default | Purpose |
|---|---|---|
| `ILMU_API_KEY` | `""` *(blank)* | API key for `https://api.ilmu.ai/v1`. When blank or unset, `PiHarnessService` automatically uses the deterministic Java RAG fallback. |
| `ILMU_MODEL` | `ilmu/ilmu-glm-5.3` | Model identifier passed to `pi --model`. |
| `PI_CODING_AGENT_DIR` | `pi-config` | Agent configuration directory passed to `pi --agent-dir` (`models.json`, `mcp.json`, `settings.json`, `web-search.json`). |
| `FOP_KNOWLEDGE_DIR` | `knowledge` | Relative directory containing the pipe-header Malaysian finance `.md` corpus. |
| `FOP_DATA_DIR` | `data` | Relative directory for `accounts.txt`, `transactions.txt`, `budgets.txt`, `loans.txt`, `payees.txt`, and `goals.txt`. |
| `FOP_BIND_ADDRESS` | `127.0.0.1` | Java listener address. Compose uses `0.0.0.0` inside the container and publishes port 8080 on the host loopback. |

---

## 7. Pipe-Delimited File Formats (`knowledge/*.md` & `data/*.txt`)

All pipe-delimited headers and records are parsed in Java using 2-arg `line.split("\\|", -1)` to preserve empty trailing columns.

### 7.1 Malaysian Finance RAG Corpus (`knowledge/*.md`)

Line 1 of every file in `knowledge/` uses a 4-column pipe-delimited citation header (`SOURCE|TITLE|URL|UPDATED_DATE`):

| File Name | Header Format | Example Line 1 (`knowledge/pidm_asnb_savings.md`) |
|---|---|---|
| `knowledge/*.md` (`bnm_consumer_protection.md`, `duitnow_fpx_ewallet.md`, `epf_kwsp_ptptn_student.md`, `lhdn_tax_reliefs.md`, `pidm_asnb_savings.md`, `student_budgeting_rules.md`) | `SOURCE\|TITLE\|URL\|UPDATED_DATE` (4 cols) | `PIDM-ASNB\|PIDM RM 250,000 Deposit Insurance & ASNB (ASB/ASM) Unit Trust Savings Guide (Perlindungan Deposit & Dividen ASNB Baki Terendah Bulanan)\|https://www.pidm.gov.my/general/how-we-protect-you/dis\|2026-11-29` |

### 7.2 Persistence Data Files (`data/*.txt` — Report Section 2.4 Specification)

| File Name | Format (Columns) | Example Line |
|---|---|---|
| `data/accounts.txt` (5 cols) | `ACCOUNT_TYPE\|ID\|NAME\|BALANCE_MYR\|EXTRA_FIELD` | `SAVINGS\|ACC-001\|Maybank Student Savings\|1250.00\|20.00` |
| `data/transactions.txt` (9 cols) | `TX_TYPE\|ID\|ACCOUNT_ID\|CATEGORY\|AMOUNT_MYR\|DATE_ISO\|DESCRIPTION\|FLAGGED\|EXTRA_FIELD` | `EXPENSE\|TX-101\|ACC-001\|Food & Dining\|12.50\|2026-03-15\|Nasi Kandar Pelita\|false\|DuitNow QR` |
| `data/budgets.txt` (6 cols) | `BUDGET\|ID\|CATEGORY\|MONTHLY_LIMIT_MYR\|ALERT_THRESHOLD_PCT\|MONTH_YYYY_MM` | `BUDGET\|BDG-01\|Food & Dining\|450.00\|80\|2026-03` |
| `data/loans.txt` (10 cols) | `LOAN\|ID\|ACCOUNT_ID\|LOAN_TYPE\|PRINCIPAL_MYR\|ANNUAL_RATE_PCT\|TERM_MONTHS\|OUTSTANDING_MYR\|START_DATE\|STATUS` | `LOAN\|L001\|A001\|STUDY\|3000.00\|1.00\|24\|2850.00\|2026-12-03\|ACTIVE` |
| `data/payees.txt` (6 cols) | `PAYEE\|ID\|NAME\|PROXY_TYPE\|PROXY_VALUE\|BANK_NAME` | `PAYEE\|P001\|Ali bin Abu\|MOBILE\|0123456789\|Maybank` |
| `data/goals.txt` (7 cols) | `GOAL\|ID\|NAME\|TARGET_MYR\|SAVED_MYR\|ACCOUNT_ID\|DEADLINE_ISO` | `GOAL\|G001\|Laptop Fund\|1500.00\|200.00\|A001\|2027-06-01` |
| `data/reports/statement_<key>_<YYYY-MM>.txt` | Plain-text monthly statement written by `GET /api/accounts/{id}/statement?month=YYYY-MM` and by the text menu. `<key>` is the SHA-256 hex of the account ID. Lines: header, account, holder, month, one row per transaction (`Date Type Amount Description`), then Total in / Total out / Opening / Closing. | `2026-11-01  INCOME     450.00      Cafe part-time pay` |

Additional format rules: `LOAN_TYPE` is `PERSONAL` (6.50%), `STUDY` (1.00%) or `CAR` (3.20%), and the rate column must match the type. `STATUS` is `PENDING`, `ACTIVE`, `REJECTED` or `PAID`, with `START_DATE` left blank until approval. `PROXY_TYPE` is `MOBILE` (01 + 8-9 digits), `NRIC` (12 digits) or `ACCOUNT` (8-16 digits). Tabung contributions earmark funds inside a savings account and reduce its spendable balance. For tagged expenses, the ninth transaction column uses `RELIEF:TAG;NOTE` and legacy records keep their existing format. The `.finance-pending` marker identifies a save to finish on the next start.

---

## 8. Verification & FOP Compliance Gates

## Verification Gates

```bash
# Secret-leak audit (must return no matches)
! rg -n 'sk-[A-Za-z0-9]{16,}' src/ mcp/ pi-config/ knowledge/ README.md docker-compose.yml .env.example

# Zero-collections / JDK-trap audit — see AGENTS.md §8.1 (string/comment-stripped, must return 0 violations)
```

Manual gates: every multi-element holder uses `Type[]` + `int count` with manual resize/left-shift loops;
persistence round-trips across restart (`docker compose restart`) without double-applying balances;
AI chat fails fast with `AIServiceException` when `ILMU_API_KEY` is unset.
