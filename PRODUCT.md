# Product

<!-- impeccable:product-schema 1 -->

## Platform

web

## Users

Two audiences, weighted equally (confirmed 2026-12-07):

- A University of Malaya student who uses Campus Ledger day to day to record spending, watch budgets, move money between a savings account, an e-wallet and a USDT wallet, and ask the assistant about their own ledger.
- Graders and demo audiences watching the app run through simulated personas and Director Mode. They need to see each feature work end to end in a few minutes.

## Product Purpose

Campus Ledger is a simulated personal bank and ledger for a student. It records expenses, income and transfers across three account types, enforces budgets server-side, flags unusual spending, runs simulated banking (bill pay, DuitNow transfers, payees, loans with an officer approval step, monthly interest, statements) and answers questions through an AI assistant that reads the ledger through MCP tools and a cited knowledge base. Success is a student who can tell at a glance where their money is and how much room each budget has left, and a demo that shows every feature working without setup.

## Positioning

Every figure comes from the user's own ledger and a pure Java backend with no frameworks. The assistant answers from that same ledger through MCP tools and cites the knowledge files it used. Demo personas and Director Mode replay scripted events through the real ledger rules, so a demo shows real rejections (budget limits, reserves, caps) rather than canned screens.

## Operating Context

- Runs locally as one Java 21 process (`com.sun.net.httpserver`) on port 8080 serving the API and a single-page vanilla HTML/CSS/JS frontend from the same origin. No build step, no CDN.
- Data lives in pipe-delimited text files under `data/` (accounts, transactions, budgets, loans, payees, assistant state).
- The assistant uses a Pi agent on the ILMU GLM model with MCP servers for banking, analytics and RAG. There is no offline fallback: when the key is missing or the model fails, the server returns `AIServiceException` and the assistant window shows an error panel, while every other feature keeps working.
- Demos load one of four personas (Student, Shopee Seller, Freelancer, Investor) into a separate simulated ledger and can return to the user's own data.

## Capabilities and Constraints

- Account types: SAVINGS (keeps a minimum reserve, 2.5% p.a. monthly interest), STUDENT_EWALLET (balance cap RM 1,500), STABLECOIN USDT (RM 1 fee per send).
- Budgets per category per month with an alert threshold; an expense over budget is rejected (HTTP 422 BudgetLimitExceeded) unless the user overrides it.
- Loans: PERSONAL 6.5%, STUDY 1%, CAR 3.2%, flat rate; approval and rejection need a bank officer token.
- Transactions: server-side search, filter, sort and month selection; unusual-expense detection.
- Assistant: streamed answers with visible tool activity, cited sources, a notices inbox (budget, over budget, unusual, weekly and monthly reviews) with what-if previews.
- The GUI holds no business logic; all rules are enforced in the Java services (AGENTS.md).
- The course GUI checklist (AGENTS.md §5.2) must stay covered: four charts, threshold-coloured budget gauges, an override checkbox, anomaly badges, server-side filter and sort, an exception banner showing class, status and message, and a persistence bar.
- Currency is Malaysian ringgit (RM).

## Brand Commitments

- Product name: Campus Ledger.
- Assistant copy states that the ledger is simulated and the answers are not financial advice.

## Evidence on Hand

- Seed data in `data/*.txt` (three accounts totalling RM 6,229.56, budgets, two loans, two payees, transactions from October to December 2026).
- Persona templates in the Java DemoTemplateService and knowledge files in `knowledge/`.
- No real users, testimonials or bank partnerships exist; nothing may claim them.

## Product Principles

1. Show the user's own numbers first; explanation comes after the figure.
2. Rules live on the server; the interface reports what the server decided, including refusals, plainly.
3. Every feature must be demonstrable in under a minute through a persona.
4. Simulated money is labelled as simulated wherever advice could be mistaken for real.

## Accessibility & Inclusion

Every page and control must be reachable by keyboard, including all four main sections. The layout must work on a 390 px phone as well as desktop.
