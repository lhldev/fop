# AGENTS.md

## 1. Project Overview

**fop — Self-Hosted Malaysian Fintech & Personal Finance Harness** is a **Track 8 (Fintech & Personal Finance — Student Budget & Expense Tracker)** system for the Universiti Malaya **WIX1002 Fundamentals of Programming (FOP)** project (`FOP_Project_Report_Template.pdf`).

`docker-compose.yml` is the single source of compilation, audit, test, and runtime truth (`WORKDIR /app`), while zero-dependency relative defaults ensure the `.zip` archive also compiles and runs directly on a bare host JDK 21:

- **Java Backend (Authoritative System of Record):** Pure Java (`com.sun.net.httpserver.HttpServer`, zero external JARs) owning all domain classes, abstract inheritance hierarchies, business rules, custom exceptions, plain-array (`T[]` + `int count`) storage, analytics aggregations, JSON serialization (`my.um.fop.util.Json`), and pipe-delimited `.txt` persistence (`data/*.txt`).
- **Web GUI (`src/main/resources/web/`):** Static HTML/CSS/Vanilla JS served by the Java `HttpServer` and communicating strictly with the Java backend over HTTP/JSON. Navigation: Overview, Transfer and History tabs, a More menu (Accounts, Budgets, Insights, Loans, Officer, Demos) and a floating Assistant window. The two parts below were the original two tabs:
  1. **Assistant window — AI Financial Harness (`ilmu-glm-5.3` + MCP Studio):** Conversational and action console where the Pi agent queries Malaysian finance documents (`knowledge/` via the `malaysian-finance-rag` MCP tools) and calls MCP tools to both query and mutate accounts, transactions, DuitNow/FPX feeds, and budgets. Fail-fast: harness failures render a prominent `#ai-error-panel` while the rest of the app keeps working.
  2. **Ledger pages — Interactive Financial Visualizer & Ledger Dashboard:** Zero-dependency SVG/Canvas charts, budget burn-rate gauges, anomaly badges, and polymorphic CRUD/filter/sort controls powered by `GET /api/analytics/summary` and auto-refreshed after AI MCP mutations.
- **Wrapped Pi Agent Runtime — Fail-Fast (NO AI Fallback):**
  - Wraps `@earendil-works/pi-coding-agent` (`pi --print --no-session`) configured via `pi-config/models.json` (`ilmu-glm-5.3`, built by YTL AI Labs in partnership with Z.ai on sovereign Malaysian infrastructure and adopted first at Universiti Malaya via the ILMUcode program) and `pi-config/mcp.json` (`"exposure": "direct"`).
  - `PiHarnessService` is **fail-fast with no AI fallback**: a missing/blank `ILMU_API_KEY` throws `AIServiceException` (HTTP `503`), and any Pi process failure (CLI absent, non-zero exit, timeout, API error) throws `AIServiceException` (HTTP `502`). `AiChatHandler` catches it and returns structured exception JSON, which the GUI renders as a prominent error panel in the Assistant window while the rest of the app continues working.

---

## 2. Repository Layout & Architecture Boundary

```text
fop/
├── AGENTS.md                        # Authoritative engineering & FOP rubric specification
├── CLAUDE.md                        # Agent entry pointer to AGENTS.md
├── README.md                        # Run instructions (Docker Compose + 2-line bare-JDK fallback) & .txt format table
├── Dockerfile                       # Unified runtime image (JDK 21 + Node 22 + @earendil-works/pi-coding-agent)
├── docker-compose.yml               # Builds Dockerfile and runs the unified stack
├── .env.example                     # Template for ILMU_API_KEY, ILMU_MODEL (committed)
├── .env                             # Local secrets (gitignored — NEVER commit)
├── config.txt.example               # Bare-JDK/lecturer config template (committed; copy to config.txt)
├── config.txt                       # KEY=VALUE config read directly by Java (gitignored — NEVER commit)
├── pi-config/                       # Pi agent directory (PI_CODING_AGENT_DIR, default: pi-config)
│   ├── models.json                  # Declares ilmu provider (https://api.ilmu.ai/v1 -> ilmu-glm-5.3)
│   ├── mcp.json                     # Declares stdio MCP servers with "exposure": "direct"
│   └── settings.json                # Default model (ilmu/ilmu-glm-5.3) & agent settings
├── data/                            # Pipe-delimited .txt persistence directory (bind-mounted ./data:/app/data)
│   ├── accounts.txt
│   ├── transactions.txt
│   ├── budgets.txt
│   ├── loans.txt                    # LOAN records (Loan model)
│   ├── payees.txt                   # PAYEE records (Payee model, DuitNow transfer targets)
│   ├── bills.txt                    # One-time and monthly bill schedules
│   ├── payments.txt                 # Ledger expenses allocated to scheduled bill occurrences
│   ├── savedbills.txt               # SAVEDBILL records: the user's own billers and account numbers
│   ├── links.txt                    # LINK records: accounts imported from a connected bank or e-wallet (mock connectors)
│   ├── assistant.txt                # Assistant alert feed (ALERT|ID|CREATED_AT|KIND|TITLE|BODY|TRANSACTION_ID|DATA|READ|DISMISSED)
│   ├── ai_log.txt                   # AI reply audit log: TIMESTAMP|MODEL|PROMPT|REPLY
│   ├── personas/                    # Per-persona data directories (e.g. shopee-seller) for demo data switching
│   └── reports/                     # Generated monthly statement reports (statement_<account>_<period>.txt)
├── knowledge/                       # Curated Malaysian finance RAG corpus (SOURCE|TITLE|URL|UPDATED_DATE header)
│   ├── bnm_consumer_protection.md
│   ├── duitnow_fpx_ewallet.md
│   ├── epf_kwsp_ptptn_student.md
│   ├── lhdn_tax_reliefs.md
│   ├── pidm_asnb_savings.md
│   └── student_budgeting_rules.md
├── src/
│   ├── main/
│   │   ├── java/my/um/fop/
│   │   │   ├── Main.java            # Entry point: loads data/*.txt, starts multi-threaded HttpServer; --bank-menu runs the Scanner CLI menu
│   │   │   ├── cli/                 # Scanner text menus: BankMenu, CustomerMenu, OfficerMenu (--bank-menu, shares one LedgerService with the server)
│   │   │   ├── model/               # Domain classes + abstract inheritance hierarchies
│   │   │   ├── repository/          # Plain-array (T[] + int count) + synchronized .txt file I/O repositories
│   │   │   ├── service/             # Business rules, polymorphic transaction application, analytics & validation
│   │   │   ├── exception/           # Custom exception classes with When-Thrown / Where-Caught Javadoc (incl. AIServiceException)
│   │   │   ├── ai/                  # PiHarnessService (fail-fast ProcessBuilder wrapper, logs replies to data/ai_log.txt)
│   │   │   ├── http/                # HttpServer controllers & static GUI file handler
│   │   │   └── util/                # Zero-dependency JSON parser/serializer, ConfigService (config.txt/.env tiers) & string helpers
│   │   └── resources/web/           # Web GUI frontend assets (index.html, styles.css, app.js)
│   └── test/
│       └── java/my/um/fop/          # Plain-array, exception, persistence & API tests (TestRunner.java)
├── mcp/                             # MCP stdio servers (bank-server.js, analyzer-server.js, rag-server.js + shared finance-bridge.js adapter)
└── docs/
    ├── uml/                         # UML class diagram image(s) for Report Section 2.1
    └── screenshots/                 # Captioned screenshots for Report Section 4
```

- **Relative Default Paths (Docker & Bare-JDK Parity):** Set `working_dir: /app` in `docker-compose.yml` and resolve paths via environment variables with relative defaults (`FOP_DATA_DIR` $\rightarrow$ `"data"`, `FOP_KNOWLEDGE_DIR` $\rightarrow$ `"knowledge"`, `PI_CODING_AGENT_DIR` $\rightarrow$ `"pi-config"`, static web assets $\rightarrow$ `"src/main/resources/web"` on disk with `ClassLoader.getResourceAsStream("web/...")` fallback). Never hardcode `/app/...` inside Java or `mcp/*.js`.
- **Configuration Tiers (`ConfigService`):** `my.um.fop.util.ConfigService` resolves every setting as **environment variable $\rightarrow$ `config.txt` (KEY=VALUE, cwd, overridable via `FOP_CONFIG_FILE`) $\rightarrow$ supplied default**. Java never reads `.env` directly (Docker Compose injects `.env` as environment variables); `config.txt` exists for bare-JDK/lecturer self-launch. Environment variables take precedence over `config.txt`.

---

## 3. Non-Negotiable FOP Academic Constraints (Java Backend)

Every `.java` file is graded against **Part A** of `FOP_Project_Report_Template.pdf` and verified by the §8 Pre-Completion Gates (run locally or in CI/CD).

### 3.1 Java Backend Owns All Core Logic — 100% of the Brain Lives in Java (Part A §2)
- **Single Authoritative Brain (Java):** 100% of the domain classes, business rules, balance/budget calculations, anomaly detection, savings recommendations, RAG retrieval/scoring, filtering, sorting, in-memory state (`T[]` + `int count`), custom exception handling, and `.txt`/`knowledge/*.md` file I/O **must be written in Java**.
- **Thin Protocol-Bridge Rule for `mcp/*.js` & Web GUI:**
  - The Node.js scripts in `mcp/` (`bank-server.js`, `analyzer-server.js`, `rag-server.js`) exist **strictly as thin JSON-RPC stdio-to-HTTP protocol adapters** required by `@earendil-works/pi-coding-agent` to expose MCP tools (`mcp__<server>__<tool>`) to the LLM.
  - **Anti-Pattern Prohibition:** Never implement business logic, financial/anomaly math, BM25/RAG scoring algorithms, array sorting/filtering, or direct `data/*.txt` file reads/writes inside `mcp/*.js` or `src/main/resources/web/app.js`. Putting core algorithms in JS splits the state from the running JVM and forfeits WIX1002 FOP Java grading credit.
  - **End-to-End Data Flow:**
    ```text
    [Web GUI / API Client] ──HTTP/JSON──► [Java HttpServer (Multi-Threaded)]
                                                   │
                  ┌────────────────────────────────┼────────────────────────────────┐
                  ▼ (In-Process Java Calls)        ▼ (Spawns Pi Subprocess)         ▼ (Fail-Fast Errors)
    [Java Services & T[] Repos]         [pi CLI -> node mcp/*.js]        [AIServiceException 503/502]
    - LedgerService (Accounts/Tx/Loans) │                     - No AI fallback: missing key or
    - AnalyticsService (Budgets/Anomalies)│ HTTP Callbacks        harness failure surfaces a real error
    - KnowledgeRagService (RAG Corpus)  ◄──────────┘ (/api/accounts,       instead of an offline engine
                                                      /api/budgets,
                                                      /api/analytics/summary,
                                                      /api/knowledge/*)
    ```
  - Every MCP tool call from `pi` must forward its arguments over HTTP to the Java `HttpServer`, which executes the logic in Java using plain arrays (`T[]` + `int count`), mutates the single in-memory state, atomically persists `data/*.txt`, and returns the JSON result (or structured custom exception JSON) back through the MCP adapter to the LLM.

### 3.2 Zero Java Collections (`java.util.*` Collection Ban — Part A §4)
- **Strictly Forbidden in `.java` Code (Enforced by §8.1 Audit):**
  - Any class/interface from the Java Collections Framework, legacy collections, or concurrent collections (`List`, `ArrayList`, `LinkedList`, `Map`, `HashMap`, `TreeMap`, `LinkedHashMap`, `Set`, `HashSet`, `TreeSet`, `Queue`, `Deque`, `ArrayDeque`, `PriorityQueue`, `Vector`, `Stack`, `Hashtable`, `Properties`, `Enumeration`, `Dictionary`, `BitSet`, `Collections`, `Collection`, `Iterator`, `ListIterator`, `Spliterator`, `Iterable`, `Comparator`, `Optional`, `ConcurrentHashMap`, `CopyOnWriteArrayList`, etc.).
  - Streams, collection factories, and array-copy shortcuts: `java.util.stream.*`, `java.util.function.*`, `java.util.Arrays` (`Arrays.copyOf`, `Arrays.sort`, `Arrays.asList`, `Arrays.stream`, etc.), `System.arraycopy`, `List.of`, `Set.of`, `Map.of`, `.stream()`, `.toList()`, `.forEach()`, `.iterator()`.
  - Type inference `var` (banned everywhere in `.java` files because `var` can silently infer a collection return type without importing it).
  - External JSON libraries (`Gson`, `Jackson`, `org.json`).
- **Explicitly Permitted `java.util.*` & JDK Types:**
  - `java.util.Scanner`, `java.util.UUID`, `java.util.Locale`, `java.util.Objects`, `java.util.concurrent.{TimeUnit,Executor,Executors,ExecutorService}`, `java.util.regex.{Pattern,Matcher}`, `java.math.{BigDecimal,RoundingMode}`, `java.time.*`, `java.io.*`, `java.nio.charset.StandardCharsets`.
- **Plain Arrays + Separate Integer Counter (`T[]` + `int count`):**
  - **Insert & Manual Resize:** When `count == array.length`, allocate `new T[array.length == 0 ? 4 : array.length * 2]` and copy elements using an explicit index-based `for (int i = 0; i < count; i++)` loop.
  - **Delete & Manual Left-Shift:** Locate target index `idx`, shift remaining elements left via `for (int i = idx; i < count - 1; i++) { array[i] = array[i + 1]; }`, decrement `count--`, and set `array[count] = null`.
  - **Filter & Sort:** Return exact-sized `T[]` arrays using manual loops, and sort in Java using explicit manual insertion sort or bubble sort on `T[]`.

#### Known JDK & Parsing Traps (Mandatory Safe Idioms)

| Trap | Why It Breaks FOP Rules or Corrupts Data | Mandatory Safe Idiom |
|---|---|---|
| `Files.readAllLines` / `Files.lines` / `String.lines()` | Returns `List<String>` or `Stream<String>` (*audit-enforced*) | Read with `BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))` or `text.split("\\r?\\n", -1)` |
| `line.split("|")` or 1-arg `line.split("\\|")` | `"|"` splits every char; 1-arg `split("\\|")` drops trailing empty columns (`"A\|B\|\|"` $\rightarrow$ length 2) | Always call 2-arg `line.split("\\|", -1)` to preserve empty trailing columns |
| `new BigDecimal(double)` / 1-arg `bd.divide(other)` | `double` constructor corrupts precision (*audit-enforced*); 1-arg `divide` throws `ArithmeticException` on `1/3` | Construct via `new BigDecimal(str.trim())` and divide via `a.divide(b, 2, RoundingMode.HALF_UP)` |
| `HttpExchange.getRequestHeaders().get("X")` / `.keySet()` / `.entrySet()` | `Headers` implements `Map<String, List<String>>` (*audit-enforced*) | Only call `exchange.getRequestHeaders().getFirst("Header")` and `exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8")`. (`MyEnum.values()` on an `enum` returns `MyEnum[]` and is permitted) |
| `sendResponseHeaders(status, 0)` on empty responses | `0` enables chunked encoding; mismatched length hangs clients | Return a JSON confirmation body with explicit `bytes.length`, or pass `-1` for `204` and close `getResponseBody()` |
| `new FileReader(f)` / `new PrintWriter(f)` (1-arg) | Uses OS default charset (*audit-enforced*) | Always wrap `FileInputStream` / `FileOutputStream` with `StandardCharsets.UTF_8` |

### 3.3 Inheritance, Polymorphism & Dual-Account Transfers (Part A §4, Report Sections 2.1–2.3)
- Define and actively use **two abstract hierarchies** operated through parent-type arrays (`Account[]`, `Transaction[]`):
  1. `abstract class Account` $\rightarrow$ `SavingsAccount`, `StudentEWalletAccount`, `StablecoinAccount` (overriding minimum-balance rules, fee policies, `getRecordType()`, `toFileRecord()`).
  2. `abstract class Transaction` $\rightarrow$ `ExpenseTransaction`, `IncomeTransaction`, `TransferTransaction` (overriding `calculateFee()`, `validateTransaction()`, `getRecordType()`, `toFileRecord()`, `getCategorySummary()`).
- **Polymorphic Dual-Account Contract (`TransferTransaction` Atomicity):**
  - Define `public abstract void applyToAccount(Account primaryAccount, Account secondaryAccount) throws InsufficientBalanceException, InvalidTransactionAmountException` and `public abstract void reverseFromAccount(Account primaryAccount, Account secondaryAccount) throws InsufficientBalanceException` on `Transaction`:
    - `ExpenseTransaction`: debits `amount.add(calculateFee())` from `primaryAccount` (`secondaryAccount` is `null`).
    - `IncomeTransaction`: credits `amount.subtract(calculateFee())` to `primaryAccount` (`secondaryAccount` is `null`).
    - `TransferTransaction`: validates `secondaryAccount != null && !primaryAccount.getId().equals(secondaryAccount.getId())`, checks `primaryAccount` minimum balance for `amount.add(calculateFee())`, debits `primaryAccount`, and credits `amount` to `secondaryAccount` without `instanceof` branching in the service layer.

### 3.4 Custom Exceptions & Deterministic Trigger Rules (Part A §4, Report Section 3.3)
Place all custom exceptions in `my.um.fop.exception` with class-level Javadoc documenting **(1) exact class/method/condition when thrown** and **(2) exact HTTP controller boundary where caught and resulting status/banner**:
- `InvalidTransactionAmountException` (HTTP `400`): amount $\le 0$, NaN/unparseable number, or exceeds per-transaction cap.
- `AIServiceException` (HTTP `503` for unconfigured key, `502` for harness/API failures): thrown by `PiHarnessService` when `ILMU_API_KEY` is missing/blank, the `pi` CLI is unavailable, the process times out or exits non-zero, or the live API errors. Caught by `AiChatHandler` (JSON error body, and a terminal error frame on the SSE stream path) and rendered as the prominent `#ai-error-panel` in the Assistant window — there is **no AI fallback**.
- `InsufficientBalanceException` (HTTP `422`): expense, transfer, or transaction reversal would drop an account below its polymorphic minimum balance.
- `BudgetLimitExceededException` (HTTP `422`):
  - **On `POST/PUT /api/budgets`:** thrown when `monthlyLimit <= 0` or `alertThresholdPct` is outside `1..100`.
  - **On `POST /api/transactions`:** thrown by default when an `ExpenseTransaction` pushes monthly spend for `(CATEGORY, YYYY-MM)` above `MONTHLY_LIMIT_MYR`, **unless** the request JSON sets `"allowOverBudget": true` (mapped to a *"Force Override Budget Limit"* checkbox in the GUI). This lets the viva demonstrate `BudgetLimitExceededException` live when unchecked, while allowing `>100%` red burn-rate gauges when checked or loaded from seed data.
- `DuplicateAccountException` (HTTP `409`) / `EntityNotFoundException` (HTTP `404`): duplicate ID on creation or missing account/transaction/budget ID on lookup/transfer/delete.
- `CorruptedDataFileException` (HTTP `422`): malformed `.txt` line (wrong column count from `line.split("\\|", -1)`, unknown record type, or unparseable `BigDecimal`/date), surfaced at startup and on `POST /api/system/reload`.

### 3.5 Plain-Text (`.txt`) Persistence, Concurrency & Subprocess Rules (Part A §4, Report Sections 2.4 & 3.4)
- **Pipe-Delimited File Formats (`data/`):**
  - `data/accounts.txt` (5 cols): `ACCOUNT_TYPE|ID|NAME|BALANCE_MYR|EXTRA_FIELD`
  - `data/transactions.txt` (9 cols): `TX_TYPE|ID|ACCOUNT_ID|CATEGORY|AMOUNT_MYR|DATE_ISO|DESCRIPTION|FLAGGED|EXTRA_FIELD` *(`EXTRA_FIELD` = target account ID for `TransferTransaction`, or merchant/source note)*
  - `data/budgets.txt` (6 cols): `BUDGET|ID|CATEGORY|MONTHLY_LIMIT_MYR|ALERT_THRESHOLD_PCT|MONTH_YYYY_MM`
  - `data/loans.txt` (10 cols): `LOAN|ID|ACCOUNT_ID|LOAN_TYPE|PRINCIPAL_MYR|INTEREST_RATE_PCT|TERM_MONTHS|TOTAL_PAYABLE_MYR|START_DATE|STATUS`
  - `data/payees.txt` (6 cols): `PAYEE|ID|NAME|PAYEE_TYPE|ACCOUNT_NUMBER|BANK`
  - `data/bills.txt` (8 cols): `BILL|ID|NAME|MONTHLY|AMOUNT_MYR|DUE_DATE|SCHEDULED_DAY|LAST_MONTH`. Preserve the empty final column for an open-ended schedule.
  - `data/payments.txt` (6 cols): `PAYMENT|ID|BILL_ID|OCCURRENCE_MONTH|TRANSACTION_ID|AMOUNT_MYR`.
  - `data/savedbills.txt` (5 cols): `SAVEDBILL|ID|BILLER|ACCOUNT_NO|NICKNAME`. `BILLER` is a `BillerDirectory` code. `ACCOUNT_NO` is stored as digits after that biller's rule: a fixed-length account number, or a normalized mobile number for the telcos. An empty last column means no nickname. The `.finance-savedbills` marker tells the loader the file must exist.
  - `data/links.txt` (7 cols): `LINK|ACCOUNT_ID|PROVIDER|REMOTE_REF|LINKED_AT|LAST_SYNCED|STATUS`. `PROVIDER` is a `ConnectorDirectory` code (MAYBANK, CIMB, PBB, RHB, HLB, AMBANK, TNG, BOOST, SHOPEEPAY, GXBANK, BOOSTBANK, AEON, RYT). The default `data/` seeds A002 linked to TNG. An empty `LAST_SYNCED` means never synced. `STATUS` is CONNECTED or DISCONNECTED; a disconnected row keeps its account and history as manual. The `.finance-links` marker tells the loader the file must exist.
  - `data/assistant.txt` (10 cols): `ALERT|ID|CREATED_AT|KIND|TITLE|BODY|TRANSACTION_ID|DATA|READ|DISMISSED`
  - `data/ai_log.txt` (4 cols, append-only): `TIMESTAMP|MODEL|PROMPT|REPLY` — one audit line per successful AI reply (`PiHarnessService.appendAiLog`). Monthly statements are written to `data/reports/`.
- **Startup & Reload Rule (No Balance Double-Counting):** Loading `data/transactions.txt` at startup or via `POST /api/system/reload` **only reconstructs `Transaction[]`** and never re-invokes `applyToAccount()`, because `data/accounts.txt` already stores post-transaction balances.
- **Synchronized Atomic Save & Docker Directory Mount:**
  - `docker-compose.yml` **must bind-mount `./data:/app/data` as a directory** (never individual `.txt` files, which fail `rename(2)` with `EBUSY`).
  - Under a `synchronized` lock, write UTF-8 lines to `<file>.txt.tmp` in `FOP_DATA_DIR`, flush/close, and replace `<file>.txt` via `tmpFile.renameTo(targetFile)` with a stream-copy + delete fallback. If both fail, record the error in `lastSaveError` (surfaced by `GET /api/system/persistence-status`) and throw an exception rather than failing silently.
- **Multi-Threaded `HttpServer` Executor (Mandatory for MCP Callbacks):**
  - Configure `HttpServer` with `server.setExecutor(r -> new Thread(r).start())` (or `Executors.newFixedThreadPool(8)`). **Never use the default `null` executor**, which runs all handlers on a single thread and self-deadlocks when Pi's MCP servers call `/api/...` while `POST /api/ai/chat` is waiting on Pi.
- **Non-Blocking `ProcessBuilder` Pipe Draining (`PiHarnessService`):**
  - Configure `pb.redirectErrorStream(true)` to merge stderr into stdout, and drain `process.getInputStream()` to EOF on a dedicated reader thread (into a bounded `StringBuilder`) started **before** calling `process.waitFor(timeoutSeconds, TimeUnit.SECONDS)`. On timeout, call `process.destroyForcibly()` and throw `AIServiceException` (HTTP `502`). Never call no-arg `waitFor()`.

---

## 4. AI, RAG & MCP Architecture (`@earendil-works/pi-coding-agent` + `ilmu-glm-5.3`)

### 4.1 Wrapped Pi CLI Invocation & `pi-config/` Agent Directory
Instead of custom LLM HTTP clients or MCP protocol loops, `PiHarnessService` invokes the Pi CLI inside the unified runtime container.

> **Why `pi-config/` (`PI_CODING_AGENT_DIR`) Instead of Project `.pi/`:**
> In `@earendil-works/pi-coding-agent` v1.7.0, `models.json` is loaded **only** from the agent directory (`PI_CODING_AGENT_DIR` / `--agent-dir`), never from `<cwd>/.pi/models.json`. Additionally, project `.pi/mcp.json` is gated by interactive trust prompts and skipped in `--print` mode, whereas agent-dir `mcp.json` loads unconditionally.

1. **ProcessBuilder Argument Array (No Shell Interpolation):**
   Resolve `agentDir` (`System.getenv("PI_CODING_AGENT_DIR")`, default `"pi-config"`) and `model` (`System.getenv("ILMU_MODEL")`, default `"ilmu/ilmu-glm-5.3"`) in Java and pass discrete arguments using `--` and a leading space before `prompt` (so prompts starting with `-` or `@` are never parsed as flags or `@file` attachments):
   ```java
   new ProcessBuilder("pi", "--print", "--no-session", "--agent-dir", agentDir, "--model", model, "--", " " + prompt)
   ```
2. **Model Routing (`pi-config/models.json`):**
   ```json
   {
     "$schema": "https://pi.dev/schemas/models.schema.json",
     "providers": {
       "ilmu": {
         "baseUrl": "https://api.ilmu.ai/v1",
         "api": "openai-completions",
         "apiKey": "${ILMU_API_KEY}",
         "models": [
           { "id": "ilmu-glm-5.3" },
           { "id": "ilmu-glm-5.3-flash" }
         ]
       }
     }
   }
   ```
3. **Direct MCP Tool Exposure (`pi-config/mcp.json`):**
   Pi defaults MCP servers to `codemode` exposure unless `"exposure": "direct"` is set. Every server in `pi-config/mcp.json` **must set `"exposure": "direct"`** and use relative script paths (`mcp/...`) so tools (`mcp__<server>__<tool>`) are registered directly for `ilmu-glm-5.3`:
   ```json
   {
     "mcpServers": {
       "malaysian-bank": {
         "command": "node",
         "args": ["mcp/bank-server.js"],
         "exposure": "direct",
         "description": "Manage Java ledger accounts, transactions, transfers and mock DuitNow feed imports"
       },
       "financial-analyzer": {
         "command": "node",
         "args": ["mcp/analyzer-server.js"],
         "exposure": "direct",
         "description": "Request Java financial calculations and manage monthly category budgets"
       },
       "malaysian-finance-rag": {
         "command": "node",
         "args": ["mcp/rag-server.js"],
         "exposure": "direct",
         "description": "RAG retrieval over knowledge/*.md (BNM, DuitNow, EPF, LHDN, PIDM, ASNB, PTPTN)"
       }
     }
   }
   ```

| MCP Server | Direct Tools (`mcp__<server>__<tool>`) | Backing Java HTTP API (100% Java Brain) |
|---|---|---|
| `malaysian-bank` | `list_accounts`, `create_account`, `delete_account`, `list_transactions`, `create_transaction`, `transfer_funds`, `sync_duitnow_feed`, `list_providers`, `sync_provider`, `sync_all_providers` | `GET/POST/DELETE /api/accounts`, `GET/POST/DELETE /api/transactions`, `GET /api/providers`, `POST /api/providers/{code}/sync`, `POST /api/providers/sync` (connecting and disconnecting stay with the user in the app) |
| `financial-analyzer` | `get_analytics_summary`, `list_budgets`, `upsert_budget`, `delete_budget` | `GET /api/analytics/summary`, `GET/POST/PUT/DELETE /api/budgets` |
| `malaysian-finance-rag` | `search_knowledge`, `get_document` | `GET /api/knowledge/search`, `GET /api/knowledge/document` (backed by Java `KnowledgeRagService` over `knowledge/*.md`) |

### 4.2 Malaysian Financial RAG Corpus (`KnowledgeRagService`)
- **Knowledge Corpus (`knowledge/*.md`):** Line 1 of each file uses `SOURCE|TITLE|URL|UPDATED_DATE`, covering BNM consumer protection & NSRC 997 scam alerts, DuitNow QR/FPX/e-wallets, EPF (KWSP i-Saraan) & PTPTN repayment rules, LHDN student/lifestyle tax reliefs, PIDM RM 250,000 protection & ASNB, and the Malaysian student 50/30/20 budgeting framework.
- **Java Keyword RAG Engine (`KnowledgeRagService`):** Tokenizes the user query into `String[]`, scores `knowledge/*.md` chunks by keyword overlap, and returns top passages with `SOURCE|TITLE` citations. It serves the LLM **exclusively via the `malaysian-finance-rag` MCP tools** (`search_knowledge`, `get_document` over `/api/knowledge/*`); its former offline chat fallback methods were removed.
- **Fail-Fast Chat Contract:** `POST /api/ai/chat` either succeeds via the live Pi harness or returns `AIServiceException` JSON — there is no deterministic offline chat mode, and no `"mode"` live/offline badge is emitted.

### 4.3 Environment Variables, `config.txt` & Secret Hygiene
- Settings are resolved by `my.um.fop.util.ConfigService` (env $\rightarrow$ `config.txt` $\rightarrow$ default; environment variables take precedence over `config.txt`). Java never reads `.env` directly — Docker Compose injects it as environment variables; `config.txt` (copy from `config.txt.example`) lets bare-JDK lecturers self-launch without Docker.
- `.env.example`, `docker-compose.yml` (`environment:` block), and `config.txt.example` must explicitly wire:
  - `ILMU_API_KEY=${ILMU_API_KEY:-}` (blank in `.env.example`; never commit `.env`/`config.txt` or hardcode `sk-...`; when unset or on runtime/quota errors, `PiHarnessService` throws `AIServiceException` — no fallback)
  - `ILMU_MODEL=${ILMU_MODEL:-ilmu/ilmu-glm-5.3}`
  - `PI_CODING_AGENT_DIR=${PI_CODING_AGENT_DIR:-pi-config}`

---

## 5. HTTP API & Web GUI Contract

### 5.1 HTTP/JSON Endpoints (Report Section 3.5)
Everything can be accessed from `127.0.0.1:8080`, and `HttpServer` returns UTF-8 JSON (`Content-Type: application/json; charset=utf-8`). Caught custom exceptions return `{ "error": "<ExceptionSimpleName>", "message": "...", "timestamp": "<ISO-8601>" }`.

| Method & Path | Purpose & Java Backend Behavior |
|---|---|
| `GET /api/accounts`, `POST /api/accounts`, `DELETE /api/accounts/{id}` | List, create (`DuplicateAccountException` on duplicate ID), or left-shift delete polymorphic `Account` records and persist `accounts.txt`. |
| `GET /api/transactions?accountId=&category=&type=&q=&sortBy=date\|amount&order=asc\|desc` | Filter and sort `Transaction[]` in Java using manual plain-array loops and manual insertion/bubble sort. |
| `POST /api/transactions`, `DELETE /api/transactions/{id}` | Validate and apply/reverse polymorphic transactions (`applyToAccount` / `reverseFromAccount`), enforce `BudgetLimitExceededException` unless `"allowOverBudget": true`, and persist `accounts.txt` + `transactions.txt`. |
| `GET /api/budgets`, `POST /api/budgets`, `PUT /api/budgets/{id}`, `DELETE /api/budgets/{id}` | List, create, update, or left-shift delete category budgets (`BudgetLimitExceededException` on invalid limit/threshold) and persist `budgets.txt`. |
| `GET /api/analytics/summary` | Compute category spending breakdown, monthly income vs. expense cashflow, budget burn-rate gauges, polymorphic account distribution, and flagged anomalies ($>2\times$ category average) using plain-array `BigDecimal` math. |
| `POST /api/ai/chat` | Run Pi CLI (`ilmu-glm-5.3` + MCP tools) fail-fast; on any harness failure return `AIServiceException` JSON (`503`/`502`) — no offline fallback. Success returns the answer, citations, and tool actions; each reply is appended to `data/ai_log.txt`. |
| `GET /api/system/persistence-status` | Return `data/*.txt` paths, record counts, last load/save timestamps, and `lastSaveError`. |
| `POST /api/system/reload` | Re-read `data/*.txt` on demand; surface `CorruptedDataFileException` as HTTP `422` for live GUI demonstration. |

### 5.2 Web GUI Requirements (Part A §3 & Report Section 4)
1. **Assistant window — AI Financial Harness (`ilmu-glm-5.3` + MCP Studio):** Prompt console, quick-action chips (*"Sync DuitNow/TNG feed via MCP"*, *"Audit my food budget & flag anomalies"*, *"How do PTPTN & LHDN lifestyle reliefs work?"*), cited `knowledge/*.md` sources, and automatic refresh of the ledger pages after MCP mutations. User-facing UI text does **not** mention "RAG" (it calls the feature **AI Financial Assistant / Knowledge**). `AIServiceException` failures render in the prominent `#ai-error-panel` instead of a fake answer.
2. **Ledger pages (Overview, History, Accounts, Budgets, Insights) — Interactive Financial Visualizer & Ledger Dashboard:**
   - Zero-dependency SVG/Canvas charts from `GET /api/analytics/summary`: **Category Spending Breakdown**, **Monthly Income vs. Expense Cashflow**, **Budget Burn-Rate & Threshold Gauges** (changing color at `ALERT_THRESHOLD_PCT` and `>100%`), and **Polymorphic Account Distribution**.
   - CRUD forms for accounts, budgets, payees and bills; transactions come from deposits, withdrawals, transfers and payments (including the *"Force Override Budget Limit"* checkbox for `allowOverBudget`), **Flagged Unusual Expense Badges**, and server-backed filter/sort controls.
3. **Persistent Top Banners:**
   - **Custom Exception Error Banner:** Displays the exact exception class name, HTTP status, and message on any error or corrupted file reload.
   - **Persistence Status (`#persistence-bar`, a sidebar chip):** Shows live `.txt` record counts, timestamps, and reload trigger from `/api/system/persistence-status` and `/api/system/reload`.

---

## 6. Alignment with `FOP_Project_Report_Template.pdf` & Viva

| Report Section | Required Template Content | Repository Source of Truth |
|---|---|---|
| **Cover Page** | Project Title, Track 8, Group Name/No., Lecturer, Backend (`Java`), Frontend tool, Submission Date (`DD/MM/YYYY`), Video Link, 4-member table | `README.md` metadata header *(cite ILMU-GLM-5.3 as built by YTL AI Labs in partnership with Z.ai, adopted first at UM via ILMUcode)* |
| **1. Introduction** | **1.1** Project Overview (1 paragraph); **1.2** Objectives (3–5 bullets); **1.3** Scope and User Roles (+ main business rules) | `README.md` §1 & `service/` Javadoc |
| **2. System Design** | **2.1** Class Diagram (UML image); **2.2** Class Descriptions table; **2.3** Inheritance and Polymorphism; **2.4** Data Files table (`File Name \| Format \| Example Line`) | `docs/uml/`, `model/`, `README.md` & `data/*.txt` |
| **3. Implementation Details** | **3.1** Use of Arrays (No Collections) + add/remove/resize snippet; **3.2** Key Methods and Business Rules; **3.3** Custom Exception Handling table; **3.4** File Input and Output; **3.5** Frontend and Connection to the Backend; **3.6** AI Feature (what it does, how program uses it, example I/O) | `repository/*Repository.java`, `service/*Service.java`, `exception/*.java`, `http/*Handler.java`, `ai/PiHarnessService.java` |
| **4. Screenshots of Output** | Captioned figures (`Figure 1: ...`): Main screen, every main feature, custom exception error banners, generated `.txt` files, data reloaded after restart | `docs/screenshots/` |
| **5. Requirements Checklist** | 8-row checklist (`Done?` + `Evidence`): Java backend, GUI connected, Plain arrays w/ counters, Inheritance & polymorphism, Custom exceptions, File I/O save/reload, AI feature, All planned features working | Verified by §8 Pre-Completion Gates |
| **6–9. Closing** | **6.** Challenges Faced; **7.** Conclusion; **8.** Individual Contribution; **9.** References (APA style) | Project docs & commit history |

- **Three Mandatory Deliverables (Part A §§5–6):** (1) `GroupNo_TrackNo_ProjectName.zip` (e.g., `G05_T8_BudgetTracker.zip`) containing all sources, `Dockerfile`, `docker-compose.yml`, `pi-config/`, `mcp/`, `data/*.txt`, `knowledge/*.md`, and `README.md`; (2) completed report (`.docx`/`.pdf`); (3) 5–7 minute video presentation covering all 7 bullets in Part A §6.

---

## 7. Build, Run & Verification Commands

### Primary Workflow: Docker Compose (Single Source of Runtime Truth)
`Dockerfile` and `docker-compose.yml` bundle JDK 21, Node 22, and `@earendil-works/pi-coding-agent`, mount `.:/app`, compile `src/main/java` with `javac`, and start the backend (while `TestRunner` and §8 static audits run locally or in CI/CD):

```bash
cp -n .env.example .env              # Set ILMU_API_KEY=sk-... (blank/missing key = AI chat fails fast with AIServiceException)
docker compose up --build -d         # Builds and starts the unified stack
docker compose logs -f               # Inspect runtime logs
docker compose restart               # Verify data/*.txt persistence round-trip across JVM restart
```

### Bare-JDK Grader Fallback (Zero-Docker `.zip` Execution)
For markers running the extracted `.zip` directly on JDK 21 without Docker (Java loads `config.txt` directly from the working directory — see `config.txt.example`; without `ILMU_API_KEY`, AI chat fails fast with `AIServiceException` while all non-AI features work):

```bash
mkdir -p out out-test && javac -encoding UTF-8 -Xlint:all -d out $(find src/main/java -name "*.java")
javac -encoding UTF-8 -cp out -d out-test $(find src/test/java -name "*.java") && java -Dfile.encoding=UTF-8 -ea -cp out:out-test:src/main/resources my.um.fop.TestRunner
java -Dfile.encoding=UTF-8 -cp out:src/main/resources my.um.fop.Main
```

---

## 8. Pre-Completion Verification Checklist for Agents

Run all 5 gates locally (or in CI/CD) before completing any backend or full-stack task:

1. **Non-Vacuous Zero-Collections & Trap Audit (String/Comment-Stripped — Must Return 0 Violations):**
   Strips text blocks, string/char literals, and comments in a single lexer pass (preventing both `"http://..."` comment-stripping bypasses and false positives on English words in UI strings), and rejects non-allowlisted `java.util.*` imports, collections/streams/iterators, `var`, `System.arraycopy`, `java.util.Arrays`, `Headers` collection methods, `new BigDecimal(double)`, and default-charset `FileReader`/`FileWriter`/`PrintWriter`:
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
2. **Secret Leak Audit (Must Return 0 Matches):**
   ```bash
   ! rg -n 'sk-[A-Za-z0-9]{16,}' src/ mcp/ pi-config/ knowledge/ README.md AGENTS.md docker-compose.yml .env.example config.txt.example 2>/dev/null
   ```
3. **Manual Array + Counter Audit:** Confirm every multi-element holder in `src/main/java` uses `Type[]` + `int count` with manual `* 2` resize loops, manual left-shift deletion, and 2-arg `line.split("\\|", -1)`.
4. **Persistence & Restart Round-Trip Gate:** Verify `docker compose up --build -d` succeeds, mutations persist to `./data/*.txt`, and state survives `docker compose restart` without double-applying transaction balances.
5. **Fail-Fast AI & MCP Callback Gate:** Verify `POST /api/ai/chat` throws `AIServiceException` (HTTP `503` unconfigured key / `502` harness failure — no offline fallback) when `ILMU_API_KEY` is unset or Pi fails, with the GUI `#ai-error-panel` rendering the error while non-AI features keep working, and succeeds in live mode (`ILMU_MODEL=ilmu/ilmu-glm-5.3`) with MCP callbacks completing without deadlocking `HttpServer`.
