# Campus Ledger redesign prompt

Copy the brief below into an implementation session with the repository and the three reference images.

---

Redesign **Campus Ledger**, the Malaysian student finance app in this repository. Use the design-taste-frontend skill. A student opening the app after lunch should see this month’s spending, know where to record the meal, and see whether Food is approaching its limit. Build that journey first. Apply the same system to every existing workspace, form, chart and interaction.

Read AGENTS.md and inspect the current HTML, CSS, JavaScript and UI tests before editing. Preserve ongoing changes. The existing UI-REDESIGN.md documents the receipt workflow and demo. This brief updates its visual direction.

## Translate the three references

| Reference | Take this design decision into the app |
|---|---|
| 1 · Dashboard and assistant | Give the month one broad, softly tinted surface. Set the selected tab and primary action in solid ink. Use the reference’s spacious conversation panel for the Assistant tab, with suggestions directly above the composer. |
| 2 · Selected row and detail | Use a slender teal outline and an explicit selected state to connect a transaction to its details. Keep the date, description and amount visible while the student inspects the account, category, flags and available actions. On a phone, expand details beneath the row. |
| 3 · Search, filters and progress | Put search beside the list it searches. Group filters in one toolbar. Give each budget a category label, spend and limit in RM, a thin progress bar with a threshold tick, and a textual state such as “Over budget”. |

## First screen

Keep the two named destinations **Ledger** and **Assistant**. Default to Ledger on first visit and restore the current session’s choice. Place the supplied Campus Ledger mark and wordmark at the left edge, the two text-labelled tabs next, and theme controls at the far right.

Start Ledger with the selected month, its month picker, one large figure labelled **Spent this month**, and **Add expense**. Use the selected month’s expense total from Java. Below, align **Recent transactions** and **Monthly budgets** on the same baseline in two columns, roughly two-thirds and one-third. Right-align RM amounts with tabular digits. Keep enough of the newest entry visible at desktop and phone sizes that the student can connect the summary to an actual purchase.

## Where each task lives

| Student intent | Home and interaction |
|---|---|
| Record lunch | **Add expense** opens the receipt with amount focused. Preserve the date, category, account and description on validation failure. Require an explicit budget override. Confirm only after the server saves, refresh the affected views and return focus. |
| Find or correct an entry | **Recent transactions** owns server-backed search, filters, sort and existing transaction actions. Show unusual expenses with text. Keep destructive actions in entry detail. |
| Understand spending | **Spending details** contains category spending, monthly income versus expense and account distribution. Name the unit and period on each chart and expose values to keyboard and screen-reader users. Monthly budgets supplies the fourth visualization. |
| Manage money | Put account and budget management beside their lists. Give **Banking** a task selector for deposit/withdrawal, bill payments, payees, DuitNow transfers, loans, officer tools and statements. Display the selected task’s form with a matching heading and submit label. |
| Ask for help | **Assistant** opens on the conversation and labelled composer. Offer the feed sync, budget audit and PTPTN/LHDN questions. Preserve streaming, notices, unread state and existing controls. Group citations, savings tips, flags and tool activity with the answer they support. Keep the exact backend live/offline mode visible. Refresh Ledger after confirmed mutations. |
| Check saved data | Keep a compact persistent file-status strip with counts, save/load times and **Reload files**. On error show the exact exception class, status and message in the existing banner. Keep a failed fetch distinguishable from a genuine zero. |

## Visual system and identity

Use a mist-grey workspace (#F4F6F5), white surfaces, ink headings (#142624), slate body text (#495954) and pale grey rules. Reserve a pale aqua-to-citron wash for the month summary. Use dark teal text for healthy states, amber for attention and deep red for errors, always paired with words. Give the dark theme equivalent contrast and hierarchy. Use a geometric sans such as DM Sans with an offline system fallback. Start at 36–44 px for the main amount, 20–24 px for section titles and 15–16 px for rows and controls.

Use the original mark in src/main/resources/web/campus-ledger.svg for the header and favicon. Its mint and citron pages form an open ledger, with two entry lines on the raised page. Keep the Campus Ledger wordmark beside it at normal header sizes. Concentrate colour in this mark, the month summary and meaningful data states. Use 20 px corners on major panels, fine rules between rows, consistent 24 px desktop gutters and 16 px phone gutters. Reserve pills for short controls and states.

## Implementation and acceptance

Work in the existing static web assets with vanilla HTML, CSS and JavaScript. Java owns amounts, budget states, filtering, sorting, RAG and persistence. Use the live HTTP responses and retain the bare-JDK offline path. Keep existing keyboard navigation, visible labels, focus return, error announcements and reduced-motion support. Use subtle hover and press feedback on actionable elements.

- At 1440 and 1024 px, the month, primary action, recent entries and budget status should be identifiable at a glance. At 820, 768, 390 and 320 px, inspect both tabs, an open receipt and transaction details. Stack columns when text would crowd, keep controls at least 44 px tall on touch screens and check for horizontal overflow.
- Run the existing web tests. In an isolated demo ledger, save the RM12.50 lunch from the existing walkthrough, inspect its details, trigger a budget rejection, explicitly override it, and reload. Verify the server-backed balances and budget state after each step.
- Exercise each banking task, a cited offline answer, Assistant notices, file reload and both themes. Review screenshots of actual data, empty, loading and failure states. Run the skill’s visual checks and report what was tested and any open findings.
