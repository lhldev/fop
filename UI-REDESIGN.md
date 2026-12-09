# Campus Ledger × Receipt Book
> Superseded: this is the early-December brief. The shipped GUI uses Overview, Transfer and History tabs, a More menu and a floating Assistant window (see AGENTS.md §1 and DESIGN.md).

Final UI/UX brief for the Malaysian Student Budget & Expense Tracker.

## Campus Ledger home

Open Ledger on the current month. Put the month heading and **Add expense** on one line. Below them, give recent transactions the widest column. Align dates on the left and RM amounts on the right. Beside the ledger, show the month’s category budgets with spending, limit and alert threshold. A student should be able to find yesterday’s lunch and see how much of the Food budget it used.

Keep the two tabs **Assistant** and **Ledger**. On first visit select Ledger, then remember the student’s tab for the session. Place the monthly cashflow, category spending and account distribution charts under **Spending details**. Keep account, budget and transaction controls reachable from their respective sections. On a phone, lead with the month, primary action and recent entries. Let students expand each entry for its account and category.

Use warm white paper, near-black ink, fine horizontal rules and deep green for actions. Set the month in a restrained serif and controls in Source Sans 3 with a system fallback. Use tabular digits so decimal points line up. Keep colour paired with words for budget alerts and unusual expenses.

## Receipt Book expense form

**Add expense** opens a compact receipt beside the ledger on desktop and a full-width sheet on mobile. Focus the RM amount first. Follow it with **What was it for?**, **Category**, **Paid from** and **Date**. Default the date to today and select the account automatically when there is only one. Keep **Save expense** and **Cancel** visible. Closing returns focus to the control that opened the receipt.

On save, retain the receipt while Java validates the entry and disable repeat submissions. After confirmation, close the receipt and refresh the transactions, accounts, budgets and persistence status from Java. Briefly highlight the saved row if it matches the active filters. If filters hide it, confirm the save and offer **View transaction**.

If the expense exceeds a budget, preserve every field. Show the exact exception class, HTTP status and message in the top banner, with the explanation beside the amount. Keep **Force override budget limit** unchecked until the student chooses it and saves again. For an insufficient balance, direct the student to the amount and account fields.

## Assistant and system status

Start the Assistant tab with the question field. Offer specific questions such as “How does PTPTN repayment work?” Place citations alongside the answer and show tool activity when the backend supplies it. Keep the live/offline indicator visible. Offer local knowledge questions in offline mode and label simulated feed imports clearly.

Keep file record counts, save and load times, and **Reload files** in a compact status bar. If there are no accounts, lead with **Add your first account**. If an account has no expenses, show **Record your first expense**. A failed analytics request shows **Spending unavailable** with **Retry**. Display RM0.00 when Java returns a zero.

## Judging demo

Use a clearly labelled demo ledger with RM100.00 in a student wallet and a Food budget of RM50.00 for the current month. Start with no Food expenses. Open **Add expense**, enter RM12.50 for *Nasi lemak*, choose Food and the wallet, and save. The ledger should show one lunch entry, the wallet RM87.50 and the budget RM12.50 of RM50.00 (25%). Reload the files and show the same figures. These amounts belong to the demo fixture.

## Acceptance criteria

- At desktop width, the month, primary action and recent transactions appear before the secondary charts. At 390px, a student can record lunch and read the amount without horizontal scrolling.
- Keyboard users can switch tabs, complete the receipt, read validation errors and return to the ledger. Saved-row feedback respects reduced-motion preferences.
- Java owns financial calculations, filtering, sorting and persistence. The vanilla HTML, CSS and JavaScript interface renders the returned values.
- The walkthrough covers a successful save, budget rejection and explicit override, persistence reload, and an offline question with a citation. All four required chart types and existing ledger operations remain reachable.
