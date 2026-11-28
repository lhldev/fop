# AGENTS.md

## 1. Project Overview

**fop — Self-Hosted Malaysian Fintech & Personal Finance Harness** is a **Track 8 (Fintech & Personal Finance — Student Budget & Expense Tracker)** system built for the Universiti Malaya **WIX1002 Fundamentals of Programming (FOP)** project.

It pairs a strict, rubric-compliant **Java backend** and **Graphical User Interface (GUI)** with a **Retrieval-Augmented Generation (RAG) & MCP financial harness** powered by **`ilmu-glm-5.3`** (YTL AI Labs' sovereign Malaysian LLM, developed in partnership with Universiti Malaya):

- **Java Backend (Core System of Record):** Owns all domain entities, inheritance hierarchies, business rules, custom validation exceptions, plain-array (`T[]` + `int count`) data structures, and `.txt` file persistence.
- **GUI Frontend:** Web-based interface (static HTML/CSS/Vanilla JS served directly by the Java HTTP server, or React if opted in) communicating strictly with the Java backend over HTTP/JSON.
- **AI, RAG & MCP Harness (Wrapped Pi Agent Runtime + `docker-compose` + Java Fallback):**
  - **Wrapped Pi Agent Harness (Zero Custom LLM/MCP/Tool-Loop Code):** Instead of writing our own MCP protocol client, tool-call orchestration loop, or LLM SDK logic, the system **wraps the `@earendil-works/pi-coding-agent` harness** (invoked via `pi --print` / `pi --mode json` / `pi --mode rpc` or a thin SDK bridge container). Pi natively handles model routing, multi-turn tool calling, `.pi/mcp.json` server lifecycle, and `codemode` / `tool_search`.
  - **Primary LLM (`ilmu-glm-5.3` via `.pi/models.json`):** Configured declaratively in `.pi/models.json` under an `ilmu` provider (`"api": "openai-completions"`, `"baseUrl": "https://api.ilmu.ai/v1"`, `"apiKey": "${ILMU_API_KEY}"`, `"models": [{ "id": "ilmu-glm-5.3" }]`) using provided `ilmu-glm-5.3` credits. No fine-tuned model is used.
  - **Malaysian Financial Knowledge RAG (`knowledge/` + Pi MCP/Tools):** Curated local corpus of Malaysian finance documents (BNM, DuitNow/FPX, EPF/KWSP, LHDN student/lifestyle tax reliefs, PIDM, ASNB, PTPTN, and student budgeting rules) retrieved via a lightweight RAG MCP server or Pi's native file/search tools over `knowledge/` and synthesized by `ilmu-glm-5.3`.
  - **Mock Malaysian Bank & Financial Analyzer MCP Servers (`.pi/mcp.json`):** Registered in `.pi/mcp.json` (`stdio` or `streamable-http`); Pi discovers and calls their tools automatically while all state reads/writes go strictly through documented Java backend endpoints.
  - **Grader-Safe Deterministic Fallback:** When `pi` or `ILMU_API_KEY` is unavailable on a marker's machine, the Java backend seamlessly falls back to its built-in deterministic rule & keyword engine over `data/*.txt` and `knowledge/*.md`.

---

## 2. Repository Layout & Architecture Boundary

```text
fop/
├── AGENTS.md                        # Authoritative engineering & FOP rubric spec
├── CLAUDE.md                        # Agent entry pointer to AGENTS.md
├── README.md                        # Short run instructions + .txt format table (ships in .zip)
├── .env.example                     # Template for ILMU_API_KEY and runtime config (committed)
├── .env                             # Local secrets (gitignored — NEVER commit)
├── .pi/                             # Pi agent harness config (zero custom LLM/MCP client code)
│   ├── models.json                  # Declares ilmu-glm-5.3 provider (https://api.ilmu.ai/v1)
│   ├── mcp.json                     # Declares Mock Bank, Financial Analyzer & RAG MCP servers
│   └── settings.json                # Default model (ilmu/ilmu-glm-5.3) & tool exposure
├── docker-compose.yml               # Self-hosted Pi agent harness + MCP servers stack
├── data/                            # Plain-text (.txt) persistence files (shipped with sample data)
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
│   │   │   ├── Main.java            # Entry point: loads data/*.txt, starts HTTP server
│   │   │   ├── model/               # Domain classes + abstract inheritance hierarchies
│   │   │   ├── repository/          # Plain-array (T[] + int count) + .txt file I/O repositories
│   │   │   ├── service/             # Business rules, budget/expense calculations, validation
│   │   │   ├── exception/           # Custom checked/unchecked exception classes
│   │   │   ├── ai/                  # Thin wrapper invoking Pi harness (CLI/RPC/HTTP) + offline fallback
│   │   │   └── http/                # Java HttpServer controllers & static GUI file handler
│   │   └── resources/web/           # GUI frontend assets (index.html, styles.css, app.js)
│   └── test/
│       └── java/my/um/fop/          # Plain-array, exception, persistence & API tests
├── mcp/                             # MCP servers (Mock Malaysian Bank, Financial Analyzer, RAG)
└── docs/
    ├── uml/                         # UML class diagram image(s) for Report Section 2.1
    └── screenshots/                 # Captioned screenshots for Report Section 4
```

---

## 3. Non-Negotiable FOP Academic Constraints (Java Backend)

Every line of `.java` code is graded against **Part A (Project Submission Guidelines)** of `FOP_Project_Report_Template.pdf`. Violating any constraint below is a build-breaking defect.

### 3.1 Java Backend Owns All Core Logic (Part A §2)
- All domain classes, business rules, calculations, validation, in-memory storage, exception handling, and `.txt` file I/O **must be written in Java**.
- Neither the GUI frontend nor the AI/MCP containers may bypass the Java backend to validate rules, compute authoritative balances, or read/write `data/*.txt` directly.
- The frontend <-> Java backend HTTP/JSON connection **must be explained clearly in both Report Section 3.5 and the viva video**.

### 3.2 Zero Java Collections (`java.util.*` Collection Ban — Part A §4)
- **STRICTLY FORBIDDEN** in any `.java` file:
  - `ArrayList`, `LinkedList`, `List`, `HashMap`, `TreeMap`, `LinkedHashMap`, `Map`, `HashSet`, `TreeSet`, `Set`, `Queue`, `Deque`, `ArrayDeque`, `Vector`, `Stack`, `Collections`, `Collection`, `Iterator`, `Iterable`, `Comparator`, `Optional`.
  - Wildcard imports `import java.util.*;` or `import java.util.stream.*;`.
  - Factory & stream methods: `List.of()`, `Set.of()`, `Map.of()`, `Map.entry()`, `Arrays.asList()`, `Arrays.stream()`, `.stream()`, `.toList()`, `Collectors.*`.
  - Array helper shortcuts that replace manual FOP loop evidence: `Arrays.copyOf()`, `Arrays.copyOfRange()`, `Arrays.sort()`, `Arrays.fill()`.
  - Type inference `var` (banned in `.java` files because `var` can silently infer a `List` or `Map` return type from a JDK method without importing `java.util.List`).
- **Explicitly Permitted Non-Collection JDK Utilities:**
  - `java.util.Scanner`, `java.util.UUID`, `java.util.Locale`, `java.util.Objects`, `java.util.regex.Pattern`, `java.util.regex.Matcher`, `java.math.BigDecimal`, `java.math.RoundingMode`, `java.time.*`, `java.io.*`, `java.nio.charset.StandardCharsets`.
- **Plain Arrays + Separate Integer Counter Only:**
  ```java
  private Transaction[] transactions;
  private int transactionCount;
  ```
- **Manual Index-Based Array Operations Required (Report Section 3.1 Evidence):**
  - **Insert & Manual Resize:** When `count == array.length`, allocate `new T[array.length == 0 ? 4 : array.length * 2]` and copy elements using an explicit index-based `for` loop.
  - **Delete & Manual Shift:** Locate the target index `idx`, shift remaining elements left with `for (int i = idx; i < count - 1; i++) { array[i] = array[i + 1]; }`, decrement `count--`, and clear `array[count] = null`.
  - **Search, Filter & Sort:** Use two-pass or resize-loop patterns returning an exact-sized plain array `T[]`, and sort with an explicit manual algorithm (e.g., insertion sort or bubble sort on `T[]`).

#### Known JDK & Library Collection Traps (And Mandatory Safe Idioms)

| Sneaky Trap | Why It Violates FOP Rules | Mandatory Safe Idiom |
|---|---|---|
| `Files.readAllLines(path)` | Returns `java.util.List<String>` | Use `BufferedReader` with `InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8)` and a `while ((line = reader.readLine()) != null)` loop |
| `String.lines()` / `Files.lines()` | Returns `java.util.stream.Stream<String>` | Use `text.split("\\r?\\n")` (returns `String[]`) or `BufferedReader.readLine()` |
| `HttpExchange.getRequestHeaders().get("X")` | `Headers` implements `Map<String, List<String>>`; `.get()` returns `List<String>` | **Only** call `exchange.getRequestHeaders().getFirst("Header-Name")` (returns `String`) and `exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8")`. Never call `.get()`, `.keySet()`, `.entrySet()`, or `.values()` on `Headers` |
| Gson `TypeToken<List<T>>` / Jackson `TypeReference<List<T>>` | Materializes `List<T>` or `Map<K,V>` | Always bind directly to plain arrays (`gson.fromJson(body, Transaction[].class)`) or custom POJOs with plain array fields (`T[]`) |
| `JsonObject.entrySet()` / `keySet()` | Returns `Set<Map.Entry<...>>` | Access known keys directly (`obj.get("field")`) or iterate `JsonArray` by index (`for (int i = 0; i < arr.size(); i++)`) |
| `new PrintWriter(file)` / `new FileReader(file)` | Uses OS default charset (corrupts RM/`—`/BM text on Windows) | Always pass `StandardCharsets.UTF_8` explicitly |

### 3.3 Inheritance & Polymorphism (Part A §4, Report Sections 2.1–2.3)
- Define and actively use **at least one `abstract` parent class** with **multiple concrete subclasses** (e.g., `abstract class Transaction` extended by `ExpenseTransaction`, `IncomeTransaction`, and `TransferTransaction`; and/or `abstract class Account` extended by `SavingsAccount`, `StudentEWalletAccount`, and `StablecoinAccount`).
- Subclasses **must override polymorphic methods** (e.g., `applyToAccount(Account acc)`, `calculateFee()`, `validateTransaction()`, `getRecordType()`, `toFileRecord()`, `getCategorySummary()`) with genuinely different domain behavior.
- Service and repository layers must operate on parent-type arrays (`Transaction[]`, `Account[]`) and invoke overridden methods polymorphically so Report Section 2.3 has concrete code evidence.

### 3.4 Custom Exceptions (Part A §4, Report Section 3.3)
- Place all custom exceptions in `my.um.fop.exception` extending `Exception` (or `RuntimeException` where documented), including at minimum:
  - `InvalidTransactionAmountException` (thrown when amount $\le 0$, NaN, or exceeds per-transaction cap)
  - `InsufficientBalanceException` (thrown when an expense/transfer would drop an account below its minimum balance)
  - `BudgetLimitExceededException` (thrown or surfaced when an expense breaches a strict category budget rule or invalid budget limit is set)
  - `DuplicateAccountException` / `EntityNotFoundException` (thrown on duplicate IDs or missing account/transaction/budget lookups)
  - `CorruptedDataFileException` (thrown when a `.txt` persistence line has missing delimiters, unknown record type, or unparseable fields)
- Every custom exception class **must include class-level Javadoc** stating:
  1. **When it is thrown** (exact class, method, and business condition).
  2. **Where it is caught/handled** (exact controller/service boundary and resulting HTTP status + GUI error banner message).

### 3.5 Plain-Text (`.txt`) File Persistence & Startup Reload (Part A §4, Report Sections 2.4 & 3.4)
- Save all persistent state in human-readable, pipe-delimited (`.txt`) files under `data/`:
  - `data/accounts.txt` — e.g., `ACCOUNT_TYPE|ID|NAME|BALANCE_MYR|EXTRA_FIELD`
  - `data/transactions.txt` — e.g., `TX_TYPE|ID|ACCOUNT_ID|CATEGORY|AMOUNT_MYR|DATE_ISO|DESCRIPTION|FLAGGED`
  - `data/budgets.txt` — e.g., `BUDGET|ID|CATEGORY|MONTHLY_LIMIT_MYR|ALERT_THRESHOLD_PCT|MONTH_YYYY_MM`
- **Startup Reload:** On startup, the Java backend reads `data/*.txt` via UTF-8 `BufferedReader` and reconstructs all in-memory plain arrays (`T[]` + `int count`).
- **Immediate Mutation Sync:** Every create, update, or delete operation must atomically persist the updated array back to the `.txt` file (write to `data/<file>.tmp` with UTF-8, flush/close, and replace `data/<file>.txt`) under a `synchronized` repository lock so concurrent HTTP requests never corrupt lines.
- **No Databases:** Do not use SQLite, H2, PostgreSQL, or binary `ObjectOutputStream`.

---

## 4. AI, RAG & MCP Architecture (Wrapping the Pi Agent Harness + `ilmu-glm-5.3`)

### 4.1 Core Principle: Wrap Pi Agent Instead of Writing Custom MCP / Tool-Call Logic
Do **not** implement custom OpenAI HTTP clients, tool-call loops, or MCP client protocols from scratch. Instead, **wrap the Pi coding agent harness (`@earendil-works/pi-coding-agent`)** so Pi handles all LLM communication, tool schemas, multi-step tool calling, and MCP server connections out of the box:

1. **How the Java Backend Invokes Pi:**
   - The Java backend (`my.um.fop.ai.PiHarnessService`) wraps Pi via either:
     - **CLI Subprocess (`ProcessBuilder`):** `pi --print --no-session --model ilmu/ilmu-glm-5.3 "<prompt>"` (or `--mode json` / `--mode rpc` for streaming events), **or**
     - **Docker Sidecar Bridge (`docker-compose.yml`):** A tiny Node/Bun service wrapping the Pi SDK (`createAgentSession()` with `createMcpExtension()`), which the Java backend calls over local HTTP.
2. **Declarative Model Routing (`.pi/models.json` $\rightarrow$ `ilmu-glm-5.3`):**
   Configure `ilmu-glm-5.3` directly in `.pi/models.json` using Pi's native OpenAI-compatible provider support and `${ILMU_API_KEY}` interpolation:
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
3. **Declarative MCP Discovery & Tool Execution (`.pi/mcp.json`):**
   Register the MCP servers in `.pi/mcp.json` (`stdio` or `streamable-http`). Pi automatically spawns/connects to them, exposes their tools (`mcp__<server>__<tool>`), and executes tool calls when `ilmu-glm-5.3` requests them:
   ```json
   {
     "mcpServers": {
       "malaysian-bank": {
         "command": "node",
         "args": ["mcp/bank-server.js"],
         "description": "Mock Malaysian Bank & DuitNow/FPX feed querying the Java backend API"
       },
       "financial-analyzer": {
         "command": "node",
         "args": ["mcp/analyzer-server.js"],
         "description": "Spending anomaly detector and student budget analyzer"
       },
       "malaysian-finance-rag": {
         "command": "node",
         "args": ["mcp/rag-server.js"],
         "description": "RAG retrieval over knowledge/ (BNM, DuitNow, EPF, LHDN, PIDM, ASNB, PTPTN)"
       }
     }
   }
   ```

### 4.2 Malaysian Financial Knowledge RAG Pipeline
1. **Knowledge Corpus (`knowledge/`):** Committed plain-text/Markdown files with a deterministic metadata header on line 1 (`SOURCE|TITLE|URL|UPDATED_DATE`) covering:
   - **Student Budgeting & Expense Rules:** 50/30/20 rule adapted for Malaysian university students, PTPTN disbursement budgeting, campus food/transport benchmarks.
   - **BNM & Payments Malaysia:** DuitNow QR, FPX, e-wallet safety, scam red flags (Macau scam, mule accounts, NSRC 997).
   - **EPF (KWSP) & ASNB:** i-Saraan student voluntary contributions, Akaun Fleksibel / Sejahtera / Persaraan, ASB/ASM basics.
   - **LHDN & PIDM:** Lifestyle/education/medical tax reliefs, PIDM RM 250,000 protection limit.
2. **Retrieval & Tool Loop (Delegated to Pi):**
   - **Live Mode (Wrapped Pi Harness + `ilmu-glm-5.3`):** When a user requests financial advice, anomaly checks, or Malaysian finance Q&A, Java invokes the Pi harness. Pi uses its MCP tools (`malaysian-finance-rag`, `financial-analyzer`, `malaysian-bank`) and/or built-in file search over `knowledge/*.md` to retrieve relevant Malaysian financial rules and user transaction summaries from the Java backend, and `ilmu-glm-5.3` synthesizes actionable **savings tips**, **unusual expense explanations**, and **cited Q&A**.
   - **Offline / Grader Fallback (when `pi` / Docker is not installed on the marker's PC, `ILMU_API_KEY` is unset, `ILMU_MODE=offline`, or credits return HTTP `402`/`429`):** `PiHarnessService` automatically falls back to a built-in pure-Java deterministic engine:
     1. **Deterministic Anomaly & Savings Engine (in Java):** Flags any expense exceeding $2\times$ the category average or breaching budget threshold %, and computes concrete RM savings targets per category using plain-array math.
     2. **Local Keyword RAG (in Java):** Scores `knowledge/*.md` chunks by keyword overlap using plain `String[]` token arrays and returns the top matching Malaysian financial guidance with source citations.
3. **Visible Mode Indicator:** The GUI and API response must explicitly state `"mode": "Pi Harness + ILMU-GLM-5.3 RAG (Live)"` or `"mode": "Deterministic RAG Fallback (Offline)"` so markers and viva viewers can verify both modes.

### 4.3 Secrets & Security Hygiene
- **Never hardcode `ILMU_API_KEY`** in `.java`, `.js`, `.pi/models.json`, `.yml`, or report screenshots—always use `${ILMU_API_KEY}` in `.pi/models.json` and load from `.env` / environment.
- Keep `.env` in `.gitignore` and commit a safe `.env.example` with blank/placeholder keys.

---

## 5. HTTP API & GUI Requirements

### 5.1 HTTP/JSON Contract (Report Section 3.5)
- All endpoints return UTF-8 JSON (`Content-Type: application/json; charset=utf-8`).
- Standard error envelope whenever a custom exception is caught:
  ```json
  {
    "error": "InsufficientBalanceException",
    "message": "SavingsAccount ACC-01 balance (RM 25.00) is insufficient for expense of RM 40.00 (minimum balance RM 10.00).",
    "timestamp": "2025-05-01T12:00:00Z"
  }
  ```
- Recommended endpoints:
  - `GET /api/accounts`, `POST /api/accounts`, `DELETE /api/accounts/{id}`
  - `GET /api/transactions`, `POST /api/transactions`, `DELETE /api/transactions/{id}`
  - `GET /api/budgets`, `POST /api/budgets`, `PUT /api/budgets/{id}`
  - `POST /api/ai/advice` (triggers savings tips, unusual expense flagging, and RAG query via `ilmu-glm-5.3` or offline fallback)
  - `GET /api/system/persistence-status` (returns `.txt` file paths, record counts, and last reload/save timestamps for GUI proof)

### 5.2 GUI Requirements (Part A §3 & Report Section 4)
- A working **GUI is mandatory** (console-only programs are rejected; well-designed GUIs earn higher hackathon marks, while feature correctness is paramount).
- The GUI must visually demonstrate and allow screenshotting:
  1. **Main dashboard & all planned features** (accounts, polymorphic transactions, category budgets, filtering/sorting).
  2. **Custom exception error banners** for every custom exception class when invalid input is submitted.
  3. **AI Financial Advisor & Anomaly Detector** (`ilmu-glm-5.3` RAG advice with citations + unusual expense badges + visible Live/Fallback status).
  4. **Persistence across restarts** (status indicator + reload verification after backend restart).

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
  1. **Source Code Archive:** `GroupNo_TrackNo_ProjectName.zip` (e.g., `G05_T8_BudgetTracker.zip`) containing all Java backend sources, frontend files, sample `data/*.txt` files, `knowledge/*.md` RAG files, and short run instructions in `README.md`.
  2. **Project Report:** Completed `FOP_Project_Report_Template` exported as `.docx` or `.pdf`.
  3. **Video Presentation (5–7 minutes, MP4 or unlisted YouTube/Google Drive link with open access):**
     - **Introduction:** Group members, Track 8, project name, and purpose.
     - **Code Explanation:** Main Java classes, inheritance hierarchy, how plain arrays + `int` counters replace `ArrayList`, custom exceptions, and `.txt` file I/O.
     - **Implementation:** Key methods, business rules, `ilmu-glm-5.3` RAG AI feature, and how the GUI frontend connects to the Java backend.
     - **Live Demonstration:** Run the program and demonstrate the GUI and every main feature.
     - **Results:** Show the generated `data/*.txt` files and prove data reloads after restarting the Java process.
     - **Error Handling:** Enter invalid inputs live and show each custom exception being thrown, caught, and displayed in the GUI.
     - **Individual Contribution:** Each team member must present their own part.

---

## 7. Build, Run & Verification Commands

Use standard JDK tools (JDK 17+ or 21) so markers can compile and run from a fresh `.zip` extraction without external setup:

```bash
# 1. Compile all Java sources (zero external collection dependencies)
mkdir -p out
javac -encoding UTF-8 -d out $(find src/main/java -name "*.java")

# 2. Run the Java Backend + Static Web GUI (serves GUI + HTTP JSON API, e.g. on http://localhost:8080)
java -Dfile.encoding=UTF-8 -cp out:src/main/resources my.um.fop.Main

# 3. Compile and run verification/unit tests
mkdir -p out-test
javac -encoding UTF-8 -cp out -d out-test $(find src/test/java -name "*.java")
java -Dfile.encoding=UTF-8 -ea -cp out:out-test my.um.fop.TestRunner

# 4. (Optional) Launch self-hosted Pi Agent + MCP + RAG sidecars with ILMU-GLM-5.3
cp -n .env.example .env   # Fill in ILMU_API_KEY=sk-...
docker compose up --build -d
```
*(If Maven or Gradle is added later, keep the zero-setup `javac`/`java` commands working or bundle the wrapper so markers can run with one command).*

---

## 8. Pre-Completion Verification Checklist for Agents

Before considering any Java backend or full-stack change complete, run **all** of the following checks:

1. **Non-Vacuous Zero-Collections & Trap Audit (Must Return 0 Matches Across Existing `.java` Files):**
   ```bash
   test -n "$(find src -name '*.java' 2>/dev/null)" && \
   ! rg -n --type java \
     'java\.util\.\*|java\.util\.stream|java\.util\.(ArrayList|LinkedList|List|Map|HashMap|TreeMap|LinkedHashMap|HashSet|TreeSet|Set|Queue|Deque|ArrayDeque|Vector|Stack|Collections|Collection|Iterator|Iterable|Comparator|Optional)|\b(ArrayList|LinkedList|HashMap|TreeMap|LinkedHashMap|HashSet|TreeSet|ArrayDeque|Vector|Stack)\b|\b(List|Map|Set|Queue|Deque|Collection|Iterator|Iterable|Comparator|Stream|Optional)\s*<|\bvar\s+[A-Za-z0-9_]+\s*=|List\.of\(|Set\.of\(|Map\.of\(|Map\.entry\(|\.toList\(|\.stream\(|Collectors\.|Arrays\.(asList|copyOf|copyOfRange|sort|fill|stream)|Files\.(readAllLines|lines|newDirectoryStream)|\.lines\(\)|TypeToken|TypeReference|entrySet\(|keySet\(|values\(\)|getRequestHeaders\(\)\.(get|values|entrySet|keySet|size)\b' \
     src/
   ```
2. **Secret Leak Audit (Must Return 0 Matches):**
   ```bash
   ! rg -n 'sk-[A-Za-z0-9]{16,}' src/ mcp/ knowledge/ README.md AGENTS.md docker-compose.yml 2>/dev/null
   ```
3. **Array + Counter Audit:** Confirm every multi-element holder in `src/main/java` uses `Type[]` + `int count` with explicit manual resize (`* 2` loop) and manual left-shift deletion.
4. **Persistence Round-Trip Check:** Verify mutations write UTF-8 pipe-delimited records to `data/*.txt` and accurately reconstruct state across a full JVM restart.
5. **AI Live & Offline Fallback Check:** Verify `/api/ai/advice` succeeds both when `ILMU_MODE=offline` (no key / grader machine) and when configured with `ILMU_CHAT_MODEL=ilmu-glm-5.3`.
