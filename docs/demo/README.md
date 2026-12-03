# Campus Ledger judging walkthrough

Run `powershell -ExecutionPolicy Bypass -File docs/demo/Start-Demo.ps1` from the project root, then open http://127.0.0.1:8090. The labelled **Demo student wallet** and Food budget live in `build/campus-demo/data`. Each launch resets those three demo files; your normal `data/` directory is untouched. Keep the server running during the walkthrough.

1. Select Ledger. The current month has no Food expenses. Open **Add expense** and enter **12.50**, **Nasi lemak**, **Food**, and the demo wallet. Today is preselected. Save.
2. Read the lunch row, wallet **RM87.50**, and budget **RM12.50 of RM50.00**, **25%**. Select **Reload files**: the figures remain the same.
3. Record another Food expense of **40.00**. Saving shows **BudgetLimitExceededException**, **HTTP 422**, while retaining all fields. Choose **Force override budget limit**, then save again. Food spending becomes **RM52.50**, **105%**, with a written **Over budget** alert.
4. Enter an expense greater than the remaining wallet balance. The receipt keeps the fields and directs attention to the amount and account. Cancel and verify focus returns to the opening control.
5. With no ILMU key configured, open Assistant and ask **How does PTPTN repayment work?** Check the offline badge and the source citation next to the answer. Simulated DuitNow imports are explicitly labelled.
6. Expand **Spending details** for category spending, monthly cashflow and account distribution. Budgets appear beside the ledger; account and budget controls remain below.
7. At a 390px viewport, record an expense, expand its account and category, and read its amount without horizontal page scrolling. Use Tab, arrow keys between tabs, and Escape to close the receipt. Saved-row feedback also works with reduced motion.

To verify a JVM restart without resetting the demo, stop it with Ctrl+C and run the normal Java launch with `FOP_DATA_DIR=build/campus-demo/data` and the compiled classes from `build/campus-demo/classes`. Relaunching Start-Demo.ps1 intentionally starts a fresh fixture.

Optional browser regression check: install Playwright in your development environment (it is not an app dependency), then run `node src/test/web/ui.test.cjs`. `FOP_PLAYWRIGHT_MODULE` can point to an existing `playwright` or `playwright-core` package; `FOP_BROWSER_PATH` can identify a Chromium executable. Compile current Java sources to `out/` first, or set `FOP_TEST_CLASSES`. The check uses temporary isolated records.
