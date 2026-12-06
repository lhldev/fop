# fop — Self-Hosted Malaysian Fintech & Personal Finance Harness

**Universiti Malaya — WIX1002 Fundamentals of Programming (FOP)**
**Track 8:** Fintech & Personal Finance — *Student Budget & Expense Tracker*

| Field | Value |
|---|---|
| **Course & Track** | WIX1002 Fundamentals of Programming — Track 8 (Fintech & Personal Finance) |
| **Backend System of Record** | Pure Java 21 (`com.sun.net.httpserver.HttpServer`, zero external JARs, zero `java.util.*` collections) |
| **AI & Agent Runtime** | `@earendil-works/pi-coding-agent` (`pi-config/`) + `ilmu/ilmu-glm-5.3` + direct bank, analyzer and RAG MCP tools + `pi-web-access` |
| **Sovereign LLM** | **ILMU-GLM-5.3**, built by YTL AI Labs in partnership with Z.ai on sovereign Malaysian infrastructure and adopted first at Universiti Malaya via the ILMUcode program |
| **Offline Resilience** | Automatic fallback via `KnowledgeRagService` (pure-Java keyword RAG over `knowledge/*.md`; `mcp/rag-server.js` is a thin HTTP bridge) |

---

## 1. Architecture Overview

`fop` is a self-hosted Malaysian personal finance and RAG harness built around strict WIX1002 FOP academic constraints:

- **Pure Java 21 Backend (`src/main/java/my/um/fop/`):** Multi-threaded `com.sun.net.httpserver.HttpServer` with zero external JAR dependencies and zero Java Collections Framework classes. JSON serialization (`my.um.fop.util.Json`) uses plain arrays (`T[]` + `int count`) and manual string builders.
  - `my.um.fop.Main`: Starts the HTTP server with a shared financial ledger, knowledge retrieval, Pi chat, and health handlers.
  - `my.um.fop.service.KnowledgeRagService`: Java keyword-overlap RAG over `knowledge/*.md` (`searchKnowledge`, `getDocument`, `getFallbackAnswer`, `getFallbackCitations`). `mcp/rag-server.js` is only a thin HTTP bridge to this service.
  - `my.um.fop.http.AiChatHandler`: Serves `POST/GET /api/ai/chat`.
  - `my.um.fop.http.KnowledgeHandler`: Serves `GET /api/knowledge/search` and `GET /api/knowledge/document` (JSON results/citations, or `404`/`400` on a missing document or empty query).
  - `my.um.fop.http.HealthHandler`: Serves `GET /api/health`. `StaticWebHandler` serves the two-tab GUI at `/` and its CSS/JavaScript assets.
- **Wrapped Pi Agent Runtime (`my.um.fop.ai.PiHarnessService`):** Invokes `@earendil-works/pi-coding-agent` via `ProcessBuilder("pi", "--print", "--no-session", "--agent-dir", agentDir, "--model", model, "--", " " + prompt)` with non-blocking stdout/stderr stream draining and bounded timeouts.
- **Sovereign Malaysian Model & Agent Config (`pi-config/`):**
  - `pi-config/models.json`: Routes `ilmu/ilmu-glm-5.3` and `ilmu/ilmu-glm-5.3-flash` through `https://api.ilmu.ai/v1`.
  - `pi-config/mcp.json`: Registers the bank, financial analyzer, and RAG stdio servers with `"exposure": "direct"`.
  - `pi-config/settings.json` & `pi-config/web-search.json`: Configures `npm:pi-web-access@0.48.0` in retrieval-only mode (`PI_WEB_ACCESS_RETRIEVAL_ONLY=1`).
- **Automatic Java Fallback (`KnowledgeRagService`):** Whenever `ILMU_API_KEY` is unset, `pi` is absent on a bare-JDK host, or the live API encounters quota/rate-limit/timeout errors, `PiHarnessService` automatically delegates to `KnowledgeRagService`, which searches `knowledge/*.md` in pure Java (tokenized integer keyword overlap) and returns a cited answer plus `SOURCE|TITLE|URL` citations. Live and offline mode rank identically.

---

## 2. Quick Start — Option A (Docker Compose — Full Live AI + MCP Stack)

`Dockerfile` and `docker-compose.yml` bundle JDK 21, Node 22, and `@earendil-works/pi-coding-agent`, compile `src/main/java`, and start the backend. Leaving `ILMU_API_KEY` blank in `.env` works out of the box via automatic deterministic fallback.

```bash
cp -n .env.example .env              # Optional: set ILMU_API_KEY=sk-... in .env for live ILMU-GLM-5.3
docker compose up --build -d         # Build and start the unified stack
```

---

## 3. Quick Start — Option B (Bare JDK 21 — Zero-Docker)

For markers or developers running the extracted archive directly on a host with JDK 21 installed (automatically uses deterministic RAG fallback if `pi` or `ILMU_API_KEY` is not present):

```bash
mkdir -p out out-test && javac -encoding UTF-8 -Xlint:all -d out $(find src/main/java -name "*.java")
javac -encoding UTF-8 -cp out -d out-test $(find src/test/java -name "*.java") && java -Dfile.encoding=UTF-8 -ea -cp out:out-test:src/main/resources my.um.fop.TestRunner
java -Dfile.encoding=UTF-8 -cp out:src/main/resources my.um.fop.Main
```

---

### Text menu (Scanner)
Run the same build with `--bank-menu`. It starts the HTTP server and a console menu on the same
ledger, so the GUI and the menu always show the same data. Choose Customer or Bank officer; the
officer menu asks for the bank officer token. Set it with `FOP_OFFICER_TOKEN` (environment
variable or `.env`); when it is unset, a random token is generated and printed at startup. The web
GUI's Approve/Reject and interest buttons use the same token.
```bash
java -Dfile.encoding=UTF-8 -cp out:src/main/resources my.um.fop.Main --bank-menu
```

---

## 4. Automatic Deterministic Fallback (No Explicit Mode Flag)

Callers never need to pass a `mode` parameter. `PiHarnessService` attempts live execution (`"Pi Harness + ILMU-GLM-5.3 RAG (Live)"`) when `ILMU_API_KEY` is configured and automatically switches to `"Deterministic RAG Fallback (Offline)"` with a diagnostic `fallbackReason` on any of the following runtime triggers:

| Runtime Condition | Resulting `mode` | Populated `fallbackReason` |
|---|---|---|
| `ILMU_API_KEY` is unset or blank in environment / `.env` | `"Deterministic RAG Fallback (Offline)"` | `"ILMU_API_KEY is not set"` |
| `pi` CLI binary is not installed on bare-JDK host (`IOException`) | `"Deterministic RAG Fallback (Offline)"` | `"Pi CLI unavailable on host: ..."` |
| Live API quota, billing, auth, or rate-limit error (`HTTP 429` `billing.token_quota_exhausted`, `HTTP 402`, `authentication_error`, `incorrect api key`) | `"Deterministic RAG Fallback (Offline)"` | `"Live API error or quota exhausted (...)"` |
| Subprocess exceeds timeout (`>90s` default), exits non-zero, or returns empty stdout | `"Deterministic RAG Fallback (Offline)"` | `"Pi process timed out after 90s"` / `"Pi exited with code N"` / `"Pi returned empty output"` |

---

## 5. HTTP API & CLI Contract

### 5.1 HTTP Endpoints

| Method & Path | Description |
|---|---|
| `POST /api/ai/chat` | Handled by `AiChatHandler`. Accepts `{"prompt":"..."}` (or `{"query":"..."}`) and returns the AI chat response, mode badge, `SOURCE\|TITLE\|URL` citations (when offline), and `fallbackReason`. |
| `GET /api/ai/chat?prompt=...` | Query-string variant of `/api/ai/chat` for browser or `curl` inspection. |
| `GET /api/knowledge/search?query=...&limit=...&sourceFilter=...` | Handled by `KnowledgeHandler` $\rightarrow$ `KnowledgeRagService.searchKnowledge(...)`. Keyword-overlap search over `knowledge/*.md` returning `results` (filename, source, title, url, section, score, snippet) and `SOURCE\|TITLE\|URL` citations. |
| `GET /api/knowledge/document?filename=...&section=...` | Handled by `KnowledgeHandler` $\rightarrow$ `KnowledgeRagService.getDocument(...)`. Returns the document metadata + `sections` list, or one full section body when `section` matches; `404` for an unknown document/section. |
| `GET /` | Serves the two-tab web GUI, with `/app.js` and `/styles.css` served by Java from disk or classpath resources. |
| `GET /api/health` | Handled by `HealthHandler`. Returns service health, `agentDir`, `model`, `webAccessExtension`, `fallbackPolicy`, and `apiKeyConfigured`. |

**Example `GET /api/health` Response:**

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

### 8.1 Compile & Run Unit / Integration Tests (`TestRunner`)

```bash
mkdir -p out out-test && javac -encoding UTF-8 -Xlint:all -d out $(find src/main/java -name "*.java")
javac -encoding UTF-8 -cp out -d out-test $(find src/test/java -name "*.java") && java -Dfile.encoding=UTF-8 -ea -cp out:out-test:src/main/resources my.um.fop.TestRunner
```

### 8.2 String/Comment-Stripped Zero-Collections & JDK Trap Audit (Must Return 0 Violations)

Verifies that no `.java` file uses `java.util.*` collections/streams/iterators, `var`, `java.util.Arrays`, `System.arraycopy`, `Headers` collection methods, `new BigDecimal(double)`, or default-charset `FileReader`/`FileWriter`/`PrintWriter`:

```bash
test -n "$(find src -name '*.java' 2>/dev/null)" && \
python3 -c '
import pathlib, re, sys
STRIP_RE = re.compile(
    r"\"\"\"[\s\S]*?\"\"\"|\"(?:\\.|[^\"\\])*\"|\x27(?:\\.|[^\x27\\])*\x27|//[^\n]*|/\*[\s\S]*?\*/"
)
ALLOW_UTIL_RE = re.compile(
    r"import\s+(?:static\s+)?java\.util\.(?!(?:Scanner|UUID|Locale|Objects|concurrent\.(?:TimeUnit|Executor|Executors|ExecutorService)|regex\.(?:Pattern|Matcher))\s*;)"
)
BANNED_RE = re.compile(
    r"\b(?:"
    r"ArrayList|LinkedList|Vector|Stack|HashSet|TreeSet|LinkedHashSet|EnumSet|SortedSet|NavigableSet|"
    r"HashMap|TreeMap|LinkedHashMap|IdentityHashMap|WeakHashMap|EnumMap|SortedMap|NavigableMap|"
    r"ArrayDeque|PriorityQueue|Hashtable|Properties|Enumeration|Dictionary|BitSet|"
    r"ConcurrentHashMap|CopyOnWriteArrayList|CopyOnWriteArraySet|BlockingQueue|BlockingDeque|"
    r"Collections|Collection|List|Map|Set|Queue|Deque|Iterator|ListIterator|Spliterator|Iterable|"
    r"Comparator|Optional|Stream|IntStream|LongStream|DoubleStream|StreamSupport|Collectors|"
    r"var|Gson|JsonObject|JsonArray|TypeToken|TypeReference|FileReader|FileWriter"
    r")\b"
    r"|java\.util\.\*"
    r"|java\.util\.(?:stream|function|Arrays)\b"
    r"|\bArrays\s*\."
    r"|\bSystem\.arraycopy\s*\("
    r"|\.(?:stream|parallelStream|toList|iterator|listIterator|spliterator|forEach|lines|entrySet|keySet)\s*\("
    r"|\bFiles\.(?:readAllLines|lines|newDirectoryStream|list|walk|find)\s*\("
    r"|\bget(?:Request|Response)Headers\(\)\.(?:get\b|values\s*\(|entrySet\s*\(|keySet\s*\(|size\s*\(|put\s*\(|putAll\s*\()"
    r"|\bnew\s+BigDecimal\s*\(\s*\d"
    r"|\bnew\s+PrintWriter\s*\([^,\n)]+\)"
)
bad = []
for p in sorted(pathlib.Path("src").rglob("*.java")):
    code = STRIP_RE.sub(
        lambda m: ("\"\"" if m.group(0)[0] in "\"\x27" else "") + "\n" * m.group(0).count("\n"),
        p.read_text(encoding="utf-8")
    )
    for idx, line in enumerate(code.splitlines(), 1):
        for rx in (ALLOW_UTIL_RE, BANNED_RE):
            for m in rx.finditer(line):
                bad.append(f"{p}:{idx}: forbidden construct `{m.group(0)}` -> {line.strip()}")
if bad:
    print("\n".join(bad), file=sys.stderr)
    sys.exit(1)
'
```

### 8.3 Secret Leak Audit (Must Return 0 Matches)

```bash
! rg -n 'sk-[A-Za-z0-9]{16,}' src/ mcp/ pi-config/ knowledge/ README.md AGENTS.md docker-compose.yml .env.example 2>/dev/null
```
