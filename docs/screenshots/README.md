# Screenshots (Report Section 4)

Captured on 2026-12-03 from the running program (Campus Ledger GUI), started on a fresh copy of the
seed data in `data/` with `FOP_OFFICER_TOKEN=demo-officer` and no `ILMU_API_KEY`, so the Assistant
tab runs the deterministic offline fallback. Window size 1440x900.

| File | Caption |
|---|---|
| `01-ledger-tab.png` | Figure 1: Main screen, Ledger tab: month picker, recent transactions, this month's budgets, the offline mode badge and the file status bar. |
| `02-add-expense-receipt.png` | Figure 2: "Add expense" receipt dialog with amount, description, category, date, paying account and the budget override checkbox. |
| `03-visualizer-charts.png` | Figure 3: Spending details: net worth, income and expense cards, category breakdown, monthly income vs expense, and account distribution by type. |
| `04-accounts-and-budgets.png` | Figure 4: Accounts (three polymorphic account types) and Budgets tables with CRUD buttons. |
| `05-transactions-filter-sort.png` | Figure 5: Recent transactions with the server-side filter and sort controls open. |
| `06-banking-card.png` | Figure 6: Banking section: deposit/withdraw, bill payment, payees, DuitNow transfer, loans, bank officer and monthly statement. |
| `07-exception-banner.png` | Figure 7: Custom exception banner: withdrawing RM 500.00 from the RM 99.00 e-wallet raises `InsufficientBalanceException` (HTTP 422). |
| `08-loan-approved-by-officer.png` | Figure 8: Pending loan L002 approved with the bank officer token; status changes to ACTIVE with a start date. |
| `09-monthly-statement.png` | Figure 9: Monthly statement for A001, November 2026, with opening/closing balances and the saved report path. |
| `10-text-menu-customer.png` | Figure 10: Scanner text menu, customer role: list accounts and view loans. |
| `11-text-menu-officer.png` | Figure 11: Scanner text menu, bank officer role: token prompt (input hidden) and pending loans. |
| `12-data-txt-files.png` | Figure 12: Generated pipe-delimited `.txt` data files. |
| `13-statement-report-file.png` | Figure 13: Generated statement report file in `data/reports/`. |
| `14-assistant-tab.png` | Figure 14: Assistant tab answering "Audit my food budget and flag any anomalous expenses" offline, with cited `knowledge/*.md` sources. |
