# AGENTS.md

## Project Overview

**fop — Self-Hosted Fintech Harness** is a Track 8 (**Fintech & Personal Finance**) system built for the Universiti Malaya **WIX1002 Fundamentals of Programming (FOP)** project.

It pairs a strict, rubric-compliant **Java backend** and **Graphical User Interface (GUI)** with a locally hosted **AI & MCP financial harness** orchestrated via Docker Compose:
- **Java Backend (Core System of Record):** Owns all domain entities, business rules, custom validation exceptions, plain-array data structures, and `.txt` file persistence.
- **GUI Frontend:** Web-based interface (lightweight HTML/CSS/Vanilla JS by default, or React if chosen by the team) communicating strictly with the Java backend over HTTP/JSON.
- **AI & MCP Harness (`docker-compose`):** Self-hosted **Pi agent** runtime (with an optional fine-tuned Malaysian finance model) connected via **Model Context Protocol (MCP)** to:
  - A **Mock Malaysian Bank MCP server** (accounts, MYR/stablecoin ledger simulation, transaction feeds).
  - A **Financial Analyzer MCP server** (spending anomaly detection, savings insights, and Malaysian personal finance analysis).

---

## Non-Negotiable FOP Academic Constraints (Java Backend)

Every line of Java code in this repository is graded against the FOP Project Submission Guidelines. Violating any rule below is a build-breaking defect.

### 1. Java Backend Owns All Core Logic
- All domain models, business rules, calculations, validation, data storage, exception handling, and file I/O **must be written in Java**.
- Neither the frontend nor the AI/MCP sidecars may bypass the Java backend to mutate state or persist financial records directly.

### 2. Zero Java Collections (`java.util.*` Collection Ban)
- **STRICTLY FORBIDDEN** in project `.java` files: `ArrayList`, `LinkedList`, `List`, `HashMap`, `TreeMap`, `Map`, `HashSet`, `Set`, `Queue`, `Deque`, `Vector`, `Stack`, `Collections`, wildcard `import java.util.*;`, `Arrays.asList`, and Java Stream `Collectors` that materialize collections. (Non-collection utilities such as `java.util.Scanner` or `java.util.UUID` are allowed when imported explicitly).
- **Plain Arrays + Integer Counter Only:** Store all multi-element data using fixed/resizable plain Java arrays paired with an explicit `int` counter tracking the number of active elements:
  ```java
  private Transaction[] transactions;
  private int transactionCount;
  ```
- **Manual Array Operations Required:**
  - **Insert / Resize:** Check `if (count == array.length)` and manually allocate `new T[array.length * 2]` and copy elements with a `for` loop.
  - **Delete / Shift:** Locate the target index, shift subsequent elements left via a `for` loop (`array[i] = array[i + 1]`), decrement `count`, and null out `array[count] = null`.
  - **Search / Filter / Sort:** Implement using explicit index-based loops returning plain arrays `T[]` sized to the matched count.
- **External Libraries & JSON Binding:** Build tools (Maven/Gradle) and lightweight HTTP/JSON libraries are permitted **only** if project `.java` code never imports or references `java.util` collection types. Always serialize/deserialize multi-element payloads directly into plain arrays (`Transaction[]`), never `List<Transaction>` or `Map<K, V>`.

### 3. Inheritance & Polymorphism
- The Java backend must define and actively use **at least one inheritance hierarchy** (e.g., an `abstract` parent class such as `Account`, `Transaction`, or `FinancialInstrument` with concrete subclasses like `SavingsAccount` / `StablecoinWallet` or `ExpenseTransaction` / `TransferTransaction`).
- Subclasses **must override polymorphic methods** (e.g., `calculateFee()`, `validateLimits()`, `formatRecord()`, `applyToBalance()`) with distinct, domain-meaningful behavior invoked polymorphically through parent references.

### 4. Custom Exceptions
- Define domain-specific checked or unchecked custom exception classes extending `Exception` or `RuntimeException` (e.g., `InsufficientBalanceException`, `InvalidTransactionAmountException`, `DuplicateAccountException`, `BudgetLimitExceededException`, `CorruptedDataFileException`).
- Every invalid user input or business-rule violation must explicitly `throw` a custom exception in the domain/service layer and `catch` it cleanly in the controller/API boundary to return a clear, user-visible error message to the GUI.

### 5. Plain-Text (`.txt`) File Persistence & Startup Reload
- All persistent application state **must be saved to human-readable `.txt` files** (e.g., `data/accounts.txt`, `data/transactions.txt`, `data/budgets.txt`) using deterministic delimiter-separated records (such as `TYPE|ID|FIELD1|FIELD2`).
- **Startup Reload:** When the Java backend starts (or restarts), it must automatically read the `.txt` files and reconstruct the in-memory plain arrays and counters (`T[]` + `int count`).
- **State Mutation Sync:** Create, update, and delete operations must persist updated state back to the `.txt` files so restarting the application never loses committed data.
- Do not replace `.txt` persistence with SQLite, PostgreSQL, or binary serialization.

---

## Frontend, AI & MCP Harness Guidelines

### Graphical User Interface (GUI)
- A working **GUI is mandatory** (console-only programs are rejected).
- Keep the frontend decoupled via clean HTTP endpoints served by the Java backend.
- Prefer a zero-friction web UI (static HTML/CSS/Vanilla JS served directly by the Java HTTP server so the project runs from a single `.zip` with minimal setup) unless the team explicitly opts into a React build.
- The GUI must visually demonstrate:
  1. All user roles, screens, and business rules.
  2. Custom exception error banners/dialogs when invalid input is entered.
  3. The AI financial feature in action (savings tips, flagging unusual expenses, or MCP bank/analyzer insights).
  4. Data persistence across backend restarts.

### Local AI & MCP Stack (`docker-compose`)
- Keep all AI and MCP infrastructure self-hosted and reproducible via `docker-compose.yml`.
- **Java <-> AI/MCP Boundary:** The Java backend remains the authoritative source of truth. The AI feature (Pi agent / optional Malaysian finance model / MCP servers for mock Malaysian bank and financial analyzer) either:
  - Is called by the Java backend to analyze transactions/budgets and suggest savings tips or flag unusual expenses, **or**
  - Queries/acts through documented Java backend endpoints without bypassing Java business rules or `.txt` storage.
- **Graceful Fallback:** Because markers will test the submitted `.zip` file directly on their machine, the Java backend + GUI must remain runnable and demonstrable even if optional heavy local LLM containers are offline (e.g., via deterministic fallback ).

---

## Codebase Conventions & Report Traceability

The FOP report and 5–7 minute viva video require direct evidence from the codebase. Keep code easy to inspect and explain:

1. **Data File Headers & Format Documentation:** Document the exact line format and an example line for every `.txt` file in code comments and `README.md` (matching Report Section 2.4).
2. **Clear Array + Counter Idioms:** Keep `add*`, `remove*`, `find*`, and `resize*` methods clean and self-contained so snippets can be pasted directly into Report Section 3.1.
3. **Explicit Exception Table Mapping:** Keep all custom exceptions in an `exception` package with clear Javadoc stating *when it is thrown* and *where it is caught* (matching Report Section 3.3).
4. **Packaging for Submission (`GroupNo_TrackNo_ProjectName.zip`):** Ensure the repo can be packaged as a single `.zip` containing Java sources, frontend assets, sample `.txt` data files, and concise run instructions.

---

## Pre-Completion Verification Checklist for Agents

Before considering any Java backend change complete, run these checks:

1. **Zero-Collections Audit:**
   ```bash
   rg -n "java\.util\.\*|java\.util\.(ArrayList|LinkedList|List|HashMap|TreeMap|Map|HashSet|Set|Queue|Deque|Vector|Stack|Collections)|\b(ArrayList|LinkedList|HashMap|TreeMap|HashSet)\b|Arrays\.asList|Collectors\." src/
   ```
   *(Must return **0 matches**; use `grep -rnE` if `rg` is unavailable).*
2. **Array + Counter Check:** Confirm every multi-record holder uses `Type[]` + `int count` with bounds checking and manual resize/shift logic.
3. **Persistence Round-Trip Check:** Verify data writes to `.txt` files and reloads accurately on process restart.
4. **Build & Test:** Compile and run all Java checks/tests cleanly before reporting completion.
