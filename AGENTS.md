# AGENTS.md

## 1. Project Overview

**fop — Self-Hosted Malaysian Fintech & Personal Finance Harness** is a **Track 8 (Fintech & Personal Finance — Student Budget & Expense Tracker)** system built for the Universiti Malaya **WIX1002 Fundamentals of Programming (FOP)** project.

It pairs a strict, rubric-compliant **Java backend** and **Graphical User Interface (GUI)** with a **Retrieval-Augmented Generation (RAG) & MCP financial harness** powered by **`ilmu-glm-5.3`** (YTL AI Labs' sovereign Malaysian LLM; *note: verify any institutional partnership phrasing against official citations before including in the final report cover/intro*). **`docker-compose.yml` (`docker compose`) is the single source of compilation, verification, test, and runtime truth**—we compile, audit, test, and run the entire stack exclusively through Docker Compose:

- **Java Backend (Core System of Record):** Owns all domain entities, inheritance hierarchies, business rules, custom validation exceptions, plain-array (`T[]` + `int count`) data structures, analytics/visualization aggregations, zero-dependency JSON serialization/parsing, and `.txt` file persistence. Compiled and verified inside the multi-stage `Dockerfile` (`eclipse-temurin:21-jdk`).
- **Two-Tab GUI Frontend (AI Harness + Interactive Financial Visualizer):** Web-based interface (static HTML/CSS/Vanilla JS in `src/main/resources/web/` served directly by the Java `HttpServer`) communicating strictly with the Java backend over HTTP/JSON, organized into two primary views:
  1. **Tab 1 — AI Financial Harness (`ilmu-glm-5.3` + RAG + MCP Console):** Conversational & action studio where the Pi agent queries Malaysian financial knowledge (`knowledge/`) and calls MCP tools to **both query and mutate** accounts, DuitNow/FPX feeds, transactions, and budgets.
  2. **Tab 2 — Interactive Financial Visualizer & Ledger Dashboard:** Visual analytics and CRUD dashboard featuring zero-dependency SVG/Canvas charts (**Category Spending Breakdown**, **Monthly Income vs. Expense Cashflow**, **Budget Burn-Rate Gauges**, **Polymorphic Account Distribution**, and **Flagged Anomaly Badges**) powered by `GET /api/analytics/summary`, automatically refreshing whenever the AI Harness mutates state via MCP.
- **AI, RAG & MCP Harness (Wrapped Pi Agent Runtime in `docker-compose` + Java Fallback):**
  - **Wrapped Pi Agent Harness (Zero Custom LLM/MCP/Tool-Loop Code):** Instead of writing custom MCP protocol clients, tool-call orchestration loops, or LLM SDK logic, the runtime container **wraps the `@earendil-works/pi-coding-agent` CLI** (`pi --print --no-session --agent-dir /app/pi-config --model ilmu/ilmu-glm-5.3`). Pi natively handles model routing, multi-turn tool calling, `pi-config/mcp.json` server lifecycle, and `codemode` / `tool_search`.
  - **Primary LLM (`ilmu-glm-5.3` via `pi-config/models.json`):** Configured declaratively in the agent directory `pi-config/models.json` (`PI_CODING_AGENT_DIR=/app/pi-config`) under an `ilmu` provider (`"api": "openai-completions"`, `"baseUrl": "https://api.ilmu.ai/v1"`, `"apiKey": "${ILMU_API_KEY}"`, `"models": [{ "id": "ilmu-glm-5.3" }, { "id": "ilmu-glm-5.3-flash" }]`). No fine-tuned model is used.
  - **Malaysian Financial Knowledge RAG (`knowledge/` + Pi MCP/Tools):** Curated local corpus of Malaysian finance documents (BNM, DuitNow/FPX, EPF/KWSP, LHDN student/lifestyle tax reliefs, PIDM, ASNB, PTPTN, and student budgeting rules) retrieved via the RAG MCP server or Pi's native file/search tools over `knowledge/` and synthesized by `ilmu-glm-5.3`.
  - **Bidirectional Mock Malaysian Bank & Financial Analyzer MCP Servers (`pi-config/mcp.json`):** Registered in `pi-config/mcp.json` (`stdio` child processes spawned by Pi inside the unified runtime container); Pi discovers and calls their tools automatically to **both query analytics and mutate financial state** while routing all reads, calculations, and mutations strictly through documented Java backend endpoints (`FOP_BACKEND_URL=http://127.0.0.1:8080`).
  - **API-Resilient Deterministic Fallback:** When `ILMU_API_KEY` is unset, `ILMU_MODE=offline` is set for deterministic testing/comparison, or the live API returns HTTP `429` (`x-ilmu-error-code: billing.token_quota_exhausted`), `402`, `5xx`, or times out, the Java backend seamlessly falls back to its built-in deterministic plain-array rule & keyword RAG engine over `data/*.txt` and `knowledge/*.md`.

---

## 2. Repository Layout & Architecture Boundary

```text
fop/
├── AGENTS.md                        # Authoritative engineering & FOP rubric spec
├── CLAUDE.md                        # Agent entry pointer to AGENTS.md
├── README.md                        # Run instructions (docker compose up --build) + .txt format table
├── Dockerfile                       # Multi-stage build: Stage 1 (audit + javac + tests), Stage 2 (JRE 21 + Node 22 + Pi)
├── docker-compose.yml               # Single source of truth: builds, audits, tests, and runs the full stack
├── .env.example                     # Template for ILMU_API_KEY, ILMU_MODEL, ILMU_MODE (committed)
├── .env                             # Local secrets (gitignored — NEVER commit)
├── pi-config/                       # Pi agent directory (mounted at /app/pi-config via PI_CODING_AGENT_DIR)
│   ├── models.json                  # Declares ilmu-glm-5.3 provider (https://api.ilmu.ai/v1)
│   ├── mcp.json                     # Declares Mock Bank, Financial Analyzer & RAG MCP stdio servers
│   └── settings.json                # Default model (ilmu/ilmu-glm-5.3) & tool exposure
├── data/                            # Plain-text (.txt) persistence directory (bind-mounted as ./data:/app/data)
│   ├── accounts.txt
│   ├── transactions.txt
│   └── budgets.txt
├── knowledge/                       # Curated Malaysian finance RAG corpus (.md / .txt chunks)
│   ├── bnm_consumer_protection.md
│   ├── duitnow_fpx_ewallet.md
│   ├── epf_kwsp_ptptn_student.md
│   ├── lhdn_tax_reliefs.md
│   ├── pidm_asnb_savings.md
│   └── student_budgeting_rules.md
├── src/
│   ├── main/
│   │   ├── java/my/um/fop/
│   │   │   ├── Main.java            # Entry point: loads data/*.txt, starts HTTP server on 0.0.0.0:8080
│   │   │   ├── model/               # Domain classes + abstract inheritance hierarchies
│   │   │   ├── repository/          # Plain-array (T[] + int count) + .txt file I/O repositories
│   │   │   ├── service/             # Business rules, budget/expense calculations, validation
│   │   │   ├── exception/           # Custom checked/unchecked exception classes
│   │   │   ├── ai/                  # Thin wrapper invoking Pi CLI via ProcessBuilder + deterministic fallback
│   │   │   ├── http/                # Java HttpServer controllers & static GUI file handler
│   │   │   └── util/                # Pure-Java zero-dependency JSON parser/serializer & string helpers
│   │   └── resources/web/           # GUI frontend assets (index.html, styles.css, app.js)
│   └── test/
│       └── java/my/um/fop/          # Plain-array, exception, persistence & API tests (TestRunner.java)
├── mcp/                             # MCP stdio servers (bank-server.js, analyzer-server.js, rag-server.js)
└── docs/
    ├── uml/                         # UML class diagram image(s) for Report Section 2.1
    └── screenshots/                 # Captioned screenshots for Report Section 4
```

> **Why `pi-config/` (Agent Directory) Instead of Project `.pi/`:**
> In `@earendil-works/pi-coding-agent`, `models.json` is loaded **only** from the agent directory (`PI_CODING_AGENT_DIR` or `--agent-dir`, via `getModelsPath()`), never from a project-local `.pi/models.json`. Furthermore, project-scoped `.pi/mcp.json` and `.pi/settings.json` are gated by interactive project trust prompts that cannot be shown in `--print` mode, whereas agent-dir `mcp.json` and `settings.json` load unconditionally. Mounting `./pi-config:/app/pi-config:ro` as `PI_CODING_AGENT_DIR=/app/pi-config` guarantees both `models.json` and `mcp.json` load deterministically in headless container runs.

---

## 3. Non-Negotiable FOP Academic Constraints (Java Backend)

Every line of `.java` code is graded against **Part A (Project Submission Guidelines)** of `FOP_Project_Report_Template.pdf`. Violating any constraint below is a build-breaking defect enforced during `docker compose build`.

### 3.1 Java Backend Owns All Core Logic (Part A §2)
- All domain classes, business rules, calculations, validation, filtering/sorting, in-memory storage, exception handling, and `.txt` file I/O **must be written in Java**.
- Neither the GUI frontend nor the AI/MCP servers may bypass the Java backend to validate rules, filter/sort authoritative records, compute authoritative balances, or read/write `data/*.txt` directly.
- The frontend <-> Java backend HTTP/JSON connection **must be explained clearly in both Report Section 3.5 and the viva video**.

### 3.2 Zero Java Collections (`java.util.*` Collection Ban — Part A §4)
- **STRICTLY FORBIDDEN** in any `.java` file:
  - Standard, legacy & concurrent collections: `ArrayList`, `LinkedList`, `List`, `HashMap`, `TreeMap`, `LinkedHashMap`, `IdentityHashMap`, `WeakHashMap`, `EnumMap`, `SortedMap`, `NavigableMap`, `Map`, `HashSet`, `TreeSet`, `LinkedHashSet`, `EnumSet`, `SortedSet`, `NavigableSet`, `Set`, `Queue`, `Deque`, `ArrayDeque`, `PriorityQueue`, `Vector`, `Stack`, `Hashtable`, `Properties`, `Enumeration`, `Dictionary`, `BitSet`, `Collections`, `Collection`, `Iterator`, `ListIterator`, `Spliterator`, `Iterable` (`java.lang.Iterable`), `Comparator`, `Optional`, and any collection class in `java.util.concurrent.*` (`ConcurrentHashMap`, `CopyOnWriteArrayList`, `BlockingQueue`, etc.).
  - Wildcard or static imports: `import java.util.*;`, `import java.util.stream.*;`, `import java.util.function.*;`, `import static java.util.Arrays.*;`.
  - Factory, stream & iteration methods: `List.of()`, `List.copyOf()`, `Set.of()`, `Set.copyOf()`, `Map.of()`, `Map.ofEntries()`, `Map.copyOf()`, `Map.entry()`, `Arrays.asList()`, `Arrays.stream()`, `.stream()`, `.parallelStream()`, `.toList()`, `.iterator()`, `.listIterator()`, `.spliterator()`, `.forEach()`, `Collectors.*`, `Stream.*`, `IntStream`, `LongStream`, `DoubleStream`, `StreamSupport`.
  - Array helper shortcuts that replace manual FOP loop evidence: `java.util.Arrays` (`Arrays.copyOf()`, `Arrays.copyOfRange()`, `Arrays.sort()`, `Arrays.fill()`, `Arrays.equals()`, `Arrays.toString()`), `System.arraycopy()`.
  - Type inference `var` (banned anywhere in `.java` files, including local declarations `var x = ...` and enhanced for-loops `for (var x : arr)`, because `var` can silently infer a `List` or `Map` return type without importing `java.util.List`).
  - External JSON libraries (`Gson`, `Jackson`, `org.json`): banned because they require external JARs and internally materialize `List`/`Map`/`LinkedTreeMap`.
- **Explicitly Permitted Non-Collection JDK Utilities (Allowlist for `java.util.*`):**
  - `java.util.Scanner`, `java.util.UUID`, `java.util.Locale`, `java.util.Objects`, `java.util.concurrent.TimeUnit` (solely for `Process.waitFor(timeout, TimeUnit.SECONDS)`), `java.util.regex.Pattern`, `java.util.regex.Matcher`, `java.math.BigDecimal`, `java.math.RoundingMode`, `java.time.*`, `java.io.*`, `java.nio.charset.StandardCharsets`.
- **Comment & Javadoc Hygiene Rule:**
  - When writing Javadoc or inline comments in `.java` files, **do not write literal forbidden class names** (write *"plain array instead of Java collections"* rather than mentioning `ArrayList` or `List` by name), and our automated audit strips comments before scanning tokens.
- **Plain Arrays + Separate Integer Counter Only:**
  ```java
  private Transaction[] transactions;
  private int transactionCount;
  ```
- **Manual Index-Based Array Operations Required (Report Section 3.1 Evidence):**
  - **Insert & Manual Resize:** When `count == array.length`, allocate `new T[array.length == 0 ? 4 : array.length * 2]` and copy elements using an explicit index-based `for (int i = 0; i < count; i++)` loop (never `System.arraycopy` or `Arrays.copyOf`).
  - **Delete & Manual Shift:** Locate the target index `idx`, shift remaining elements left with `for (int i = idx; i < count - 1; i++) { array[i] = array[i + 1]; }`, decrement `count--`, and clear `array[count] = null`.
  - **Search, Filter & Sort:** Use two-pass or resize-loop patterns returning an exact-sized plain array `T[]`, and sort with an explicit manual algorithm (e.g., insertion sort or bubble sort on `T[]`) executed in the Java service/repository layer.

#### Known JDK & Parsing Traps (And Mandatory Safe Idioms)

| Sneaky Trap | Why It Breaks FOP Rules or Corrupts Data | Mandatory Safe Idiom |
|---|---|---|
| `Files.readAllLines(path)` / `Files.lines(path)` | Returns `java.util.List<String>` / `Stream<String>` | Use `BufferedReader` with `new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8)` and a `while ((line = reader.readLine()) != null)` loop |
| `String.lines()` | Returns `java.util.stream.Stream<String>` | Use `text.split("\\r?\\n", -1)` (returns `String[]`) or `BufferedReader.readLine()` |
| `line.split("|")` or `line.split("\\|")` (1-arg) | `split("|")` splits every character (`\|` is regex OR); 1-arg `split("\\|")` strips trailing empty fields (`"A\|B\|\|".split("\\|")` yields length 2, not 4!), corrupting optional trailing columns | **Always** call `line.split("\\|", -1)` with a negative limit so trailing empty fields are preserved |
| `new BigDecimal(double)` / `bd.divide(other)` (1-arg) | `double` constructor introduces binary floating-point inaccuracy (`0.10000000000000000555...`); 1-arg `divide` throws `ArithmeticException` on non-terminating decimals (e.g., `1/3` category averages) | Always construct with `new BigDecimal(stringValue.trim())` and divide with `a.divide(b, 2, RoundingMode.HALF_UP)` |
| `HttpExchange.getRequestHeaders().get("X")` or `getResponseHeaders().get("X")` | `Headers` implements `Map<String, List<String>>`; `.get()`, `.values()`, `.keySet()`, `.entrySet()` return `List` or `Set` | **Only** call `exchange.getRequestHeaders().getFirst("Header-Name")` (returns `String`) and `exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8")`. Note: `MyEnum.values()` on a Java `enum` returns `MyEnum[]` (a plain array) and is **permitted** |
| Empty HTTP responses (e.g., `204` or empty `200` on `DELETE`) | Passing `0` to `sendResponseHeaders(status, 0)` means chunked encoding; if stream isn't closed properly or length mismatches, client hangs | Return a small JSON confirmation body with explicit `byte[].length`, or pass `-1` (`sendResponseHeaders(204, -1)`) for no-body responses and always close `exchange.getResponseBody()` |
| External JSON libs (`Gson` / `Jackson`) | Require external JARs, materialize `List`/`Map` internally, and fail on `abstract class Transaction` | Use hand-rolled zero-dependency `my.um.fop.util.Json` built with `String`, `StringBuilder`, and plain `String[]` arrays (escape `\\`, `\"`, `\n`, `\r`, `\t`) |
| `new PrintWriter(file)` / `new FileReader(file)` | Uses OS default charset | Always pass `StandardCharsets.UTF_8` explicitly via `InputStreamReader` / `OutputStreamWriter` |

### 3.3 Inheritance & Polymorphism (Part A §4, Report Sections 2.1–2.3)
- Define and actively use **at least one `abstract` parent class** with **multiple concrete subclasses** (e.g., `abstract class Transaction` extended by `ExpenseTransaction`, `IncomeTransaction`, and `TransferTransaction`; and `abstract class Account` extended by `SavingsAccount`, `StudentEWalletAccount`, and `StablecoinAccount`).
- Subclasses **must override polymorphic methods** (e.g., `applyToAccount(Account acc)`, `calculateFee()`, `validateTransaction()`, `getRecordType()`, `toFileRecord()`, `getCategorySummary()`) with genuinely different domain behavior.
- Service and repository layers must operate on parent-type arrays (`Transaction[]`, `Account[]`) and invoke overridden methods polymorphically so Report Section 2.3 has concrete code evidence.

### 3.4 Custom Exceptions (Part A §4, Report Section 3.3)
- Place all custom exceptions in `my.um.fop.exception` extending `Exception` (or `RuntimeException` where documented), including at minimum:
  - `InvalidTransactionAmountException` (thrown when amount $\le 0$, NaN, or exceeds per-transaction cap)
  - `InsufficientBalanceException` (thrown when an expense/transfer would drop an account below its minimum balance)
  - `BudgetLimitExceededException` (thrown or surfaced when an expense breaches a strict category budget rule or invalid budget limit is set)
  - `DuplicateAccountException` / `EntityNotFoundException` (thrown on duplicate IDs or missing account/transaction/budget lookups)
  - `CorruptedDataFileException` (thrown when a `.txt` persistence line has missing delimiters, wrong column count via `split("\\|", -1)`, unknown record type, or unparseable fields; surfaced both at startup and via `POST /api/system/reload` so it can be caught at the HTTP controller boundary and displayed in the GUI error banner)
- Every custom exception class **must include class-level Javadoc** stating:
  1. **When it is thrown** (exact class, method, and business condition).
  2. **Where it is caught/handled** (exact controller/service boundary and resulting HTTP status + GUI error banner message).

### 3.5 Plain-Text (`.txt`) File Persistence, Docker Volume Rules & Startup Reload (Part A §4, Report Sections 2.4 & 3.4)
- Save all persistent state in human-readable, pipe-delimited (`.txt`) files under `data/`:
  - `data/accounts.txt` — 5 columns: `ACCOUNT_TYPE|ID|NAME|BALANCE_MYR|EXTRA_FIELD`
  - `data/transactions.txt` — 9 columns: `TX_TYPE|ID|ACCOUNT_ID|CATEGORY|AMOUNT_MYR|DATE_ISO|DESCRIPTION|FLAGGED|EXTRA_FIELD` *(where `EXTRA_FIELD` stores target account ID for `TransferTransaction` or merchant/source metadata for `ExpenseTransaction`/`IncomeTransaction`)*
  - `data/budgets.txt` — 6 columns: `BUDGET|ID|CATEGORY|MONTHLY_LIMIT_MYR|ALERT_THRESHOLD_PCT|MONTH_YYYY_MM`
- **Startup & On-Demand Reload:** On startup (and when `POST /api/system/reload` is called), the Java backend reads `data/*.txt` via UTF-8 `BufferedReader`, splits each non-empty line with `line.split("\\|", -1)`, validates column counts and types (throwing `CorruptedDataFileException` on malformed lines), and reconstructs all in-memory plain arrays (`T[]` + `int count`).
- **Immediate Mutation Sync & Docker Directory Mount Rule:**
  - `docker-compose.yml` **must bind-mount `./data:/app/data` as a directory** (never bind-mount individual `.txt` files, because per-file bind mounts attach to host file inodes and fail POSIX `rename(2)` with `EBUSY` — see `moby/moby#6011`).
  - Every create, update, or delete operation must persist the updated array under a `synchronized` repository lock: write UTF-8 lines to `new File(dataDir, "<file>.txt.tmp")` in the same `/app/data` directory, flush and close the `OutputStreamWriter`, and replace `new File(dataDir, "<file>.txt")` via `tmpFile.renameTo(targetFile)` (with a stream copy + delete fallback if `renameTo` returns `false`).
- **Concurrency & Non-Blocking AI Boundary:** Keep `HttpServer` with its default (`null`) executor or simple `Thread`-per-request dispatch, guard all repository reads/writes with `synchronized`, and bound any `PiHarnessService` subprocess with `process.waitFor(timeoutSeconds, TimeUnit.SECONDS)` + `process.destroyForcibly()` so an unresponsive external LLM call never hangs the server.
- **No Databases:** Do not use SQLite, H2, PostgreSQL, or binary `ObjectOutputStream`.

---

## 4. AI, RAG & MCP Architecture (Wrapping the Pi Agent Harness + `ilmu-glm-5.3` in Docker Compose)

### 4.1 Core Principle: Unified Container Wrapping Pi Agent (`@earendil-works/pi-coding-agent`)
Do **not** implement custom OpenAI HTTP clients, tool-call loops, or MCP client protocols from scratch. Instead, the runtime container (`Dockerfile` Stage 2: `eclipse-temurin:21` + Node 22 + `@earendil-works/pi-coding-agent`) **wraps the Pi coding agent CLI**:

1. **Canonical Invocation (`my.um.fop.ai.PiHarnessService`):**
   - `PiHarnessService` invokes Pi inside the container via `ProcessBuilder`:
     ```bash
     pi --print --no-session --agent-dir /app/pi-config --model "${ILMU_MODEL:-ilmu/ilmu-glm-5.3}" "<prompt>"
     ```
   - `PI_CODING_AGENT_DIR=/app/pi-config` (or `--agent-dir /app/pi-config`) points Pi at the mounted `pi-config/` directory.
   - `PiHarnessService` bounds execution with `process.waitFor(timeoutSeconds, TimeUnit.SECONDS)` and falls back to the deterministic Java engine on non-zero exit, timeout, or when `ILMU_MODE=offline` / `ILMU_API_KEY` is blank.
2. **Declarative Model Routing (`pi-config/models.json` $\rightarrow$ `ilmu-glm-5.3`):**
   Configure `ilmu-glm-5.3` in `pi-config/models.json` using Pi's native OpenAI-compatible provider support and `${ILMU_API_KEY}` environment interpolation:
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
3. **Declarative MCP Discovery & Bidirectional Tool Execution (`pi-config/mcp.json`):**
   Register the MCP servers in `pi-config/mcp.json` (`stdio`). Because `pi-config/` is loaded as the agent directory, Pi loads these MCP servers unconditionally without interactive project-trust prompts, spawns them as child processes in the same container, exposes their tools (`mcp__<server>__<tool>`), and executes tool calls when `ilmu-glm-5.3` requests them. The MCP servers **both query and mutate state** by calling the Java backend via `FOP_BACKEND_URL` (default `http://127.0.0.1:8080`):
   ```json
   {
     "mcpServers": {
       "malaysian-bank": {
         "command": "node",
         "args": ["/app/mcp/bank-server.js"],
         "description": "Mock Malaysian Bank & DuitNow/FPX feed querying and mutating accounts/transactions via Java backend API"
       },
       "financial-analyzer": {
         "command": "node",
         "args": ["/app/mcp/analyzer-server.js"],
         "description": "Spending anomaly detector, visualizer analytics query, and budget mutator via Java backend API"
       },
       "malaysian-finance-rag": {
         "command": "node",
         "args": ["/app/mcp/rag-server.js"],
         "description": "RAG retrieval over /app/knowledge/ (BNM, DuitNow, EPF, LHDN, PIDM, ASNB, PTPTN)"
       }
     }
   }
   ```

   #### Bidirectional MCP Tool Contract & Visualizer Data Flow
   Because `stdio` MCP servers are ephemeral per `pi --print` invocation and FOP Part A §2 requires Java to own all core calculations and `.txt` persistence, the MCP servers act as the Pi agent's **read/write tool bridge** into the Java backend, while `GET /api/analytics/summary` feeds **both** the `financial-analyzer` MCP server and the GUI's **Interactive Visualizer Tab**:

   | MCP Server | Exposed MCP Tools (`mcp__<server>__<tool>`) | Backing Java Endpoint / Source |
   |---|---|---|
   | `malaysian-bank` | `list_accounts`, `create_account`, `delete_account`, `list_transactions`, `create_transaction`, `transfer_funds`, `sync_duitnow_feed` *(simulates importing Maybank2u / TNG eWallet / DuitNow QR statement rows)* | `GET/POST/DELETE /api/accounts`, `GET/POST/DELETE /api/transactions` |
   | `financial-analyzer` | `get_analytics_summary` *(fetches category breakdown, cashflow, budget gauges, anomalies)*, `list_budgets`, `upsert_budget`, `delete_budget` | `GET /api/analytics/summary`, `GET/POST/PUT/DELETE /api/budgets` |
   | `malaysian-finance-rag` | `search_knowledge`, `get_document` | `/app/knowledge/*.md` (`SOURCE\|TITLE\|URL\|UPDATED_DATE`) |

   ```text
   ┌─────────────────────────────────────────────────────────────────────────────┐
   │                    GUI Frontend (Two-Tab Interface)                         │
   │                                                                             │
   │  [Tab 1: AI Financial Harness]         [Tab 2: Interactive Visualizer]      │
   │  Chat & action studio (ilmu-glm-5.3)   SVG/Canvas Charts, Budget Gauges,    │
   │  POST /api/ai/advice                   Ledger, Anomalies (auto-refreshes)   │
   └──────────────┬──────────────────────────────────────────┬───────────────────┘
                  │                                          │
                  ▼                                          │ GET /api/analytics/summary
   ┌──────────────────────────────┐                          │ GET /api/accounts, etc.
   │ Pi Agent (ilmu-glm-5.3)      │                          │
   │ Calls MCP Tools (Read/Write):│                          │
   │ • malaysian-bank MCP         │                          │
   │ • financial-analyzer MCP     │                          │
   │ • malaysian-finance-rag MCP  │                          │
   └──────────────┬───────────────┘                          │
                  │ HTTP JSON calls to                       │
                  │ http://127.0.0.1:8080/api/...            │
                  ▼                                          ▼
   ┌─────────────────────────────────────────────────────────────────────────────┐
   │               Java Backend (Authoritative System of Record)                 │
   │  • Validates business rules & throws Custom Exceptions                      │
   │  • Mutates Plain Arrays (T[] + int count) & persists to data/*.txt          │
   │  • Computes GET /api/analytics/summary using plain-array BigDecimal math    │
   └─────────────────────────────────────────────────────────────────────────────┘
   ```

### 4.2 Malaysian Financial Knowledge RAG Pipeline
1. **Knowledge Corpus (`knowledge/`):** Committed plain-text/Markdown files with a deterministic metadata header on line 1 (`SOURCE|TITLE|URL|UPDATED_DATE`) covering:
   - **Student Budgeting & Expense Rules:** 50/30/20 rule adapted for Malaysian university students, PTPTN disbursement budgeting, campus food/transport benchmarks.
   - **BNM & Payments Malaysia:** DuitNow QR, FPX, e-wallet safety, scam red flags (Macau scam, mule accounts, NSRC 997).
   - **EPF (KWSP) & ASNB:** i-Saraan student voluntary contributions, Akaun Fleksibel / Sejahtera / Persaraan, ASB/ASM basics.
   - **LHDN & PIDM:** Lifestyle/education/medical tax reliefs, PIDM RM 250,000 protection limit.
2. **Retrieval & Tool Loop:**
   - **Live Mode (Wrapped Pi Harness + `ilmu-glm-5.3`):** When a user requests financial advice, anomaly checks, or Malaysian finance Q&A, Java invokes the Pi CLI. Pi uses its MCP tools (`malaysian-finance-rag`, `financial-analyzer`, `malaysian-bank`) over `knowledge/*.md` and the Java HTTP API (`http://127.0.0.1:8080/api/...`), and `ilmu-glm-5.3` synthesizes actionable **savings tips**, **unusual expense explanations**, and **cited Q&A**.
   - **Deterministic Fallback Mode (when `ILMU_API_KEY` is unset, `ILMU_MODE=offline`, or the live API returns HTTP `429` `billing.token_quota_exhausted` / `402` / `5xx` / timeout):** `PiHarnessService` automatically falls back to its built-in pure-Java deterministic engine:
     1. **Deterministic Anomaly & Savings Engine (in Java):** Flags any expense exceeding $2\times$ the category average or breaching budget threshold %, and computes concrete RM savings targets per category using plain-array `BigDecimal` math.
     2. **Local Keyword RAG (in Java):** Scores `knowledge/*.md` chunks by keyword overlap using plain `String[]` token arrays and returns the top matching Malaysian financial guidance with source citations.
3. **Visible Mode Indicator:** The GUI and API response must explicitly state `"mode": "Pi Harness + ILMU-GLM-5.3 RAG (Live)"` or `"mode": "Deterministic RAG Fallback (Offline)"` so both modes can be demonstrated and verified.

### 4.3 Secrets, Environment Variables & Compose Wiring Hygiene
- **Standardized Environment Variables (`.env.example` & `docker-compose.yml`):**
  - `ILMU_API_KEY` — API key for `https://api.ilmu.ai/v1` (prefixed `sk-`; blank in `.env.example`)
  - `ILMU_MODEL` — defaults to `ilmu/ilmu-glm-5.3` (can be set to `ilmu/ilmu-glm-5.3-flash` for lower-cost development runs)
  - `ILMU_MODE` — `auto` (default: live if `ILMU_API_KEY` is set, fallback on error), `live`, or `offline`
  - `FOP_BACKEND_URL` — `http://127.0.0.1:8080`
- **Explicit Compose Container Injection:** In Docker Compose, `.env` only provides variable interpolation for `docker-compose.yml` itself and does **not** automatically inject variables into containers. `docker-compose.yml` **must explicitly pass** `environment:` (e.g., `ILMU_API_KEY=${ILMU_API_KEY:-}`, `ILMU_MODEL=${ILMU_MODEL:-ilmu/ilmu-glm-5.3}`, `ILMU_MODE=${ILMU_MODE:-auto}`, `PI_CODING_AGENT_DIR=/app/pi-config`) into the service container so Pi can interpolate `${ILMU_API_KEY}` from `pi-config/models.json`.
- **Never hardcode `ILMU_API_KEY`** in `.java`, `.js`, `pi-config/models.json`, `.yml`, or report screenshots. Keep `.env` in `.gitignore`.

---

## 5. HTTP API & GUI Requirements

### 5.1 HTTP/JSON Contract (Report Section 3.5)
- The Java `HttpServer` binds `0.0.0.0:8080` inside the container (exposed as `8080:8080` in `docker-compose.yml`).
- All endpoints return UTF-8 JSON (`Content-Type: application/json; charset=utf-8`) serialized via `my.um.fop.util.Json`.
- Standard error envelope whenever a custom exception is caught:
  ```json
  {
    "error": "InsufficientBalanceException",
    "message": "SavingsAccount ACC-01 balance (RM 25.00) is insufficient for expense of RM 40.00 (minimum balance RM 10.00).",
    "timestamp": "2025-05-01T12:00:00Z"
  }
  ```
- Required endpoints:
  - `GET /api/accounts`, `POST /api/accounts`, `DELETE /api/accounts/{id}`
  - `GET /api/transactions?accountId=&category=&type=&q=&sortBy=date|amount&order=asc|desc` *(filtering and sorting **must** execute in Java using manual plain-array loops and manual insertion/bubble sort)*, `POST /api/transactions`, `DELETE /api/transactions/{id}`
  - `GET /api/budgets`, `POST /api/budgets`, `PUT /api/budgets/{id}`, `DELETE /api/budgets/{id}` *(exercises manual left-shift array deletion on `BudgetRepository`)*
  - `GET /api/analytics/summary` *(computed in Java using plain-array `T[]` + `int count` loops and `BigDecimal` math; returns category spending breakdown, monthly income vs. expense cashflow series, budget utilization & burn-rate gauges, polymorphic account type distribution, and flagged anomaly list—shared by both `mcp__financial-analyzer__get_analytics_summary` and Tab 2 of the GUI)*
  - `POST /api/ai/advice` *(invokes the Pi harness or deterministic fallback to answer Malaysian finance RAG queries, trigger MCP bank/budget mutations, and return structured savings tips + anomaly explanations)*
  - `GET /api/system/persistence-status` *(returns `.txt` file paths, record counts, and last reload/save timestamps for GUI proof)*
  - `POST /api/system/reload` *(re-reads `data/*.txt` on demand; catches `CorruptedDataFileException` and returns HTTP `422` error JSON so corrupted-file handling can be demonstrated live in the GUI error banner)*

### 5.2 GUI Requirements: Two-Tab Architecture (Part A §3 & Report Section 4)
- A working **GUI is mandatory** (console-only programs are rejected; well-designed GUIs earn higher hackathon marks, while feature correctness is paramount).
- The web GUI (`src/main/resources/web/`) must implement a **Two-Tab Interface** plus persistent status/error banners that allow screenshotting every required deliverable:
  1. **Tab 1 — AI Financial Harness (`ilmu-glm-5.3` + RAG + MCP Studio):**
     - Interactive prompt console & quick-action chips (e.g., *"Sync DuitNow/TNG feed via MCP"*, *"Audit my food budget & flag anomalies"*, *"How do PTPTN & LHDN lifestyle reliefs work?"*).
     - Displays the live/fallback mode badge (`"Pi Harness + ILMU-GLM-5.3 RAG (Live)"` vs. `"Deterministic RAG Fallback (Offline)"`), MCP tool actions performed, cited Malaysian finance RAG sources (`knowledge/*.md`), and concrete RM savings recommendations.
     - Whenever an AI turn mutates state via MCP tools, the GUI automatically refreshes `GET /api/analytics/summary` and the ledger so switching to Tab 2 immediately reflects the new state.
  2. **Tab 2 — Interactive Financial Visualizer & Ledger Dashboard:**
     - **Visual Analytics Charts** (rendered with clean zero-dependency SVG/HTML5 Canvas from `GET /api/analytics/summary`):
       - **Category Spending Breakdown Chart** (donut/bar chart of MYR spent per category with % share).
       - **Monthly Income vs. Expense Cashflow Chart** (comparative bar/trend chart of income, expenses, fees, and net savings).
       - **Budget Burn-Rate & Threshold Gauges** (visual progress bars per category showing spent vs. `MONTHLY_LIMIT_MYR`, changing color when crossing `ALERT_THRESHOLD_PCT` or exceeding 100%).
       - **Polymorphic Account & Asset Distribution** (`SavingsAccount` vs. `StudentEWalletAccount` vs. `StablecoinAccount` balances and polymorphic fee/rule indicators).
     - **Interactive Ledger & CRUD Controls:** Create/delete polymorphic accounts and transactions, create/update/delete category budgets, inspect **Flagged Unusual Expense Badges** ($>2\times$ category average), and filter/sort transactions via Java backend query parameters.
  3. **Custom Exception Error Banners:** Visible top banner rendering the exact exception class (`InvalidTransactionAmountException`, `InsufficientBalanceException`, `BudgetLimitExceededException`, `DuplicateAccountException`, `EntityNotFoundException`, `CorruptedDataFileException`), HTTP status, and message whenever invalid input is submitted or `POST /api/system/reload` encounters a corrupted `.txt` line.
  4. **Persistence Across Restarts Bar:** Live indicator backed by `GET /api/system/persistence-status` and `POST /api/system/reload` showing `data/*.txt` paths, record counts, and verification after `docker compose restart`.

---

## 6. Alignment with `FOP_Project_Report_Template.pdf` (Sections 1–9 & Viva)

Keep code, comments, and documentation structured so every section of `FOP_Project_Report_Template.pdf` can be populated directly from the repository:

| Report Section | Required Template Content | Repository Source of Truth |
|---|---|---|
| **Cover Page** | Project Title, Track 8, Group Name/No., Lecturer, Backend (`Java`), Frontend tool, Submission Date (`DD/MM/YYYY`), Video Link, 4-member table (Name, Matric No., Role) | `README.md` metadata header |
| **1. Introduction** | **1.1** Project Overview (1 paragraph); **1.2** Objectives (3–5 bullets); **1.3** Scope, User Roles & main Business Rules | `README.md` §1 & `service/` Javadoc |
| **2. System Design** | **2.1** UML Class Diagram (image showing fields, methods, inheritance arrows); **2.2** Class Descriptions table (`Class Name \| Type \| Purpose`); **2.3** Inheritance & Polymorphism explanation; **2.4** Data Files table (`File Name \| Format \| Example Line`) | `docs/uml/`, `model/` hierarchy, `README.md` Data File table & `data/*.txt` |
| **3. Implementation** | **3.1** Use of Arrays (No Collections) + short add/remove/resize snippet; **3.2** Key Methods & Business Rules table; **3.3** Custom Exception Handling table (`Exception \| When Thrown \| Where Caught/Handled`); **3.4** File I/O load/save flow; **3.5** Frontend & Connection to Backend; **3.6** AI Feature (`ilmu-glm-5.3` + RAG, how program uses it, example input & output) | `repository/*Repository.java`, `service/*Service.java`, `exception/*.java`, `http/*Handler.java`, `ai/*` |
| **4. Screenshots** | Captioned screenshots (`Figure 1: ...`): Main screen, every main feature, custom-exception error messages, generated `.txt` output files, data reloaded after restart | `docs/screenshots/` |
| **5. Checklist** | 8-row Requirements Checklist (`Done? [Yes/No]` + `Evidence (Figure/section)`): Java backend, GUI connected, Plain arrays w/ counters, Inheritance & polymorphism, Custom exceptions thrown & caught, Data saved & reloaded from `.txt`, AI feature included, All planned features working | Verified by §8 Pre-Completion Checklist below |
| **6–9. Closing** | **6.** Challenges Faced table (`Challenge \| How It Was Solved`); **7.** Conclusion; **8.** Individual Contribution table (`Name \| Matric No. \| Tasks/Classes`); **9.** References (APA style) | Project docs & commit history |

### Submission Packaging & 5–7 Minute Video Viva Rules (Part A §5 & §6)
- **Three Mandatory Deliverables:**
  1. **Source Code Archive:** `GroupNo_TrackNo_ProjectName.zip` (e.g., `G05_T8_BudgetTracker.zip`) containing all Java backend sources, frontend files, `Dockerfile`, `docker-compose.yml`, `pi-config/`, `mcp/`, sample `data/*.txt` files, `knowledge/*.md` RAG files, and `README.md` run instructions (`docker compose up --build`).
  2. **Project Report:** Completed `FOP_Project_Report_Template` exported as `.docx` or `.pdf`.
  3. **Video Presentation (5–7 minutes, MP4 or unlisted YouTube/Google Drive link with open access):**
     - **Introduction:** Group members, Track 8, project name, and purpose.
     - **Code Explanation:** Main Java classes, inheritance hierarchy, how plain arrays + `int` counters replace Java collections, custom exceptions, and `.txt` file I/O.
     - **Implementation:** Key methods, business rules, `ilmu-glm-5.3` RAG AI feature, and how the GUI frontend connects to the Java backend.
     - **Live Demonstration:** Run the stack via `docker compose up --build` and demonstrate the GUI and every main feature.
     - **Results:** Show the generated `data/*.txt` files on the bind-mounted `./data/` directory and prove data reloads after `docker compose restart`.
     - **Error Handling:** Enter invalid inputs live and show each custom exception being thrown, caught, and displayed in the GUI.
     - **Individual Contribution:** Each team member must present their own part.

---

## 7. Build, Run & Verification Commands (`docker-compose` as Single Source of Truth)

We assume only our environment compiles and runs the project, and **`docker-compose.yml` + `Dockerfile` is the single source of compilation, audit, test, and runtime truth**. No manual host `javac` setup is required:

```bash
# 1. Configure environment (once)
cp -n .env.example .env   # Set ILMU_API_KEY=sk-... (or leave blank / ILMU_MODE=offline for fallback mode)

# 2. Build & verify (Stage 1 of Dockerfile runs Zero-Collections audit, javac compilation, and TestRunner)
docker compose build

# 3. Start the unified stack (Java Backend + Static Web GUI + Pi/MCP Harness on http://localhost:8080)
docker compose up --build -d

# 4. Inspect logs & verify persistence across full JVM container restarts
docker compose logs -f
docker compose restart
```

### What `Dockerfile` Stage 1 (`verify-and-compile`) Must Execute Internally
Inside `Dockerfile` (`FROM eclipse-temurin:21-jdk`), the build stage must execute these exact steps so **any rubric violation, compile error, or unit test failure aborts `docker compose build` immediately**:
```dockerfile
# 1. Run Zero-Collections & Secret Leak Audits (see §8.1 & §8.2)
# 2. Compile main Java sources with zero external JAR dependencies:
RUN mkdir -p /out && \
    javac -encoding UTF-8 -Xlint:all -d /out $(find src/main/java -name "*.java")
# 3. Compile and run unit & rubric verification tests with assertions enabled:
RUN mkdir -p /out-test && \
    javac -encoding UTF-8 -cp /out -d /out-test $(find src/test/java -name "*.java") && \
    java -Dfile.encoding=UTF-8 -ea -cp /out:/out-test:src/main/resources my.um.fop.TestRunner
```

---

## 8. Pre-Completion Verification Checklist for Agents

Before considering any Java backend or full-stack change complete, run **all** of the following checks (and ensure `Dockerfile` Stage 1 runs Checks 1–3 automatically during `docker compose build`):

1. **Non-Vacuous Zero-Collections & Trap Audit (Comment-Stripped + `java.util` Allowlist — Must Return 0 Violations Across `src/`):**
   Strips `/* ... */` and `// ...` comments first (so Javadoc never triggers false positives) and allows `MyEnum.values()` (which returns a plain array), while rejecting any non-allowlisted `java.util.*` import, collection/stream/iterator identifier, `var`, `System.arraycopy`, `java.util.Arrays`, or `Headers` collection accessor:
   ```bash
   test -n "$(find src -name '*.java' 2>/dev/null)" && \
   python3 -c '
   import pathlib, re, sys
   COMMENT_RE = re.compile(r"//[^\n]*|/\*.*?\*/", re.S)
   ALLOW_UTIL_RE = re.compile(
       r"import\s+(?:static\s+)?java\.util\.(?!(?:Scanner|UUID|Locale|Objects|concurrent\.TimeUnit|regex\.(?:Pattern|Matcher))\s*;)"
   )
   BANNED_RE = re.compile(
       r"\b(?:"
       r"ArrayList|LinkedList|Vector|Stack|HashSet|TreeSet|LinkedHashSet|EnumSet|SortedSet|NavigableSet|"
       r"HashMap|TreeMap|LinkedHashMap|IdentityHashMap|WeakHashMap|EnumMap|SortedMap|NavigableMap|"
       r"ArrayDeque|PriorityQueue|Hashtable|Properties|Enumeration|Dictionary|BitSet|"
       r"ConcurrentHashMap|CopyOnWriteArrayList|CopyOnWriteArraySet|BlockingQueue|BlockingDeque|"
       r"Collections|Collection|List|Map|Set|Queue|Deque|Iterator|ListIterator|Spliterator|Iterable|"
       r"Comparator|Optional|Stream|IntStream|LongStream|DoubleStream|StreamSupport|Collectors|"
       r"var|Gson|JsonObject|JsonArray|TypeToken|TypeReference"
       r")\b"
       r"|java\.util\.\*"
       r"|java\.util\.(?:stream|function|Arrays)\b"
       r"|\bArrays\s*\."
       r"|\bSystem\.arraycopy\s*\("
       r"|\.(?:stream|parallelStream|toList|iterator|listIterator|spliterator|forEach|lines|entrySet|keySet)\s*\("
       r"|\bFiles\.(?:readAllLines|lines|newDirectoryStream|list|walk|find)\s*\("
       r"|\bget(?:Request|Response)Headers\(\)\.(?:get\b|values\s*\(|entrySet\s*\(|keySet\s*\(|size\s*\(|put\s*\(|putAll\s*\()"
   )
   bad = []
   for p in sorted(pathlib.Path("src").rglob("*.java")):
       code = COMMENT_RE.sub(lambda m: "\n" * m.group(0).count("\n"), p.read_text(encoding="utf-8"))
       for idx, line in enumerate(code.splitlines(), 1):
           for rx in (ALLOW_UTIL_RE, BANNED_RE):
               m = rx.search(line)
               if m:
                   bad.append(f"{p}:{idx}: forbidden construct `{m.group(0)}` -> {line.strip()}")
   if bad:
       print("\n".join(bad), file=sys.stderr)
       sys.exit(1)
   '
   ```
2. **Secret Leak Audit (Must Return 0 Matches):**
   ```bash
   ! rg -n 'sk-[A-Za-z0-9]{16,}' src/ mcp/ pi-config/ knowledge/ README.md AGENTS.md Dockerfile docker-compose.yml .env.example 2>/dev/null
   ```
3. **Array + Counter Audit:** Confirm every multi-element holder in `src/main/java` uses `Type[]` + `int count` with explicit manual resize (`* 2` loop) and manual left-shift deletion.
4. **Docker Compose Build, Test & Persistence Round-Trip Check:** Verify `docker compose up --build -d` succeeds, mutations write UTF-8 pipe-delimited records to the directory-mounted `./data/*.txt`, and state accurately reconstructs across `docker compose restart`.
5. **Compose Environment & AI Live / Deterministic Fallback Check:** Verify `docker compose config` wires `ILMU_API_KEY`, `ILMU_MODEL`, `ILMU_MODE`, and `PI_CODING_AGENT_DIR=/app/pi-config` into the container, and `/api/ai/advice` succeeds both when `ILMU_MODE=offline` and when configured with `ILMU_MODEL=ilmu/ilmu-glm-5.3`.
