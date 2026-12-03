# Proactive Assistant — Judging Walkthrough

Every step below uses **isolated fixture data** (a temporary `demo-data/` directory) and a
**controllable test date**, so results are reproducible on any machine with JDK 21+.

## 1. Start the demo backend

```bash
mkdir -p demo-data
printf 'STUDENT_EWALLET|w1|Demo Student|500.00|\n' > demo-data/accounts.txt
printf 'BUDGET|b1|Food|200.00|80|2026-11\n' > demo-data/budgets.txt
printf 'EXPENSE|seed1|w1|Food|147.50|2026-11-20|Groceries|false|\n' > demo-data/transactions.txt
touch demo-data/loans.txt demo-data/payees.txt

FOP_DATA_DIR=demo-data java -Dfop.demo=true -Dfop.port=8091 -cp out:src/main/resources my.um.fop.Main
# Windows: -cp "out;src/main/resources"
```

Pin the test date so the month has **five days left** (26–30 Nov 2026):

```bash
curl -X PUT http://127.0.0.1:8091/api/assistant/today \
     -H "Content-Type: application/json" -d '{"date":"2026-11-26"}'
```

Open `http://127.0.0.1:8091/` in a browser. You are on the **Ledger** tab; the Assistant
tab shows no badge. Seeding history creates no alerts.

## 2. The acceptance scenario (RM12.50 Nasi lemak)

In the GUI: set the month to November 2026, click **Add expense**, enter 12.50,
"Nasi lemak", category Food, date 2026-11-26, save.

Exactly **one** unread alert appears:

- a compact notice near the saved transaction: `🔔 80% of Food budget used` with
  **Open** / **Dismiss** buttons (you stay on the Ledger tab, keyboard focus returns
  to the Add-expense button);
- the Assistant tab button shows an unread badge: `1`;
- the message body reads:
  *"You've used RM160.00 of your RM200.00 Food budget. You have RM40.00 left for 5 days,
  or RM8.00 per day including today."*

Equivalent API check:

```bash
curl -X POST http://127.0.0.1:8091/api/transactions -H "Content-Type: application/json" \
  -d '{"type":"EXPENSE","id":"demo-nasi","accountId":"w1","category":"Food",
       "amount":"12.50","date":"2026-11-26","description":"Nasi lemak"}'
curl http://127.0.0.1:8091/api/assistant/feed
```

## 3. What-if preview (RM15.00 dinner, ledger unchanged)

On the 80% alert, click **"What if I spend more?"**, enter 15.00, press Preview:

> *Preview — no transaction recorded. Spending RM15.00 would leave RM25.00 in your Food
> budget, or RM5.00 per day for the same 5 days including today.*

Verify no transaction was created:

```bash
curl "http://127.0.0.1:8091/api/transactions?month=2026-11"   # still 2 entries
cat demo-data/accounts.txt                                    # balance unchanged
```

## 4. Over-budget rejection and explicit override

Try to save a RM45.00 "Big dinner" (uncheck *Force override budget limit*):

- The receipt dialog shows `BudgetLimitExceededException · HTTP 422`, focus returns to
  the amount field, and **no alert is created** (GET the feed: unread count unchanged).

Tick *Force override budget limit* and save. Now exactly one new alert:

> *Over Food budget used — You've spent RM205.00 of your RM200.00 Food budget —
> RM5.00 over budget.* (no daily allowance is offered once over 100%)

## 5. Unusually large expense

```bash
curl -X POST .../api/transactions -d '{... "category":"Books","amount":"10.00", ...}'  # x4
curl -X POST .../api/transactions -d '{... "category":"Books","amount":"30.00", ...}'
```

The anomaly alert explains the exact comparison Java made:
*"RM30.00 on Textbook stands out. Your Books entries average RM14.00 (5 entries
including this one), so this is more than double the average."*
A budget-threshold flag alone is never described as an unusually large purchase.

## 6. Weekly & monthly reviews + dedup across restart

Enable reviews (Assistant tab → **Reviews** → tick both → Save), or:

```bash
curl -X PUT .../api/assistant/settings -H "Content-Type: application/json" \
     -d '{"weeklyReview":true,"monthlyReview":true}'
```

On the next visit (GET the feed), at most one review per kind for the latest completed
Monday–Sunday week and calendar month, computed from actual ledger records
(`Spending: RM… (up/down RM…, N% more/less)` — RM-only comparisons when the previous
period had no spending). Restart the JVM and refresh: the review never reappears
(delivery state is persisted in `demo-data/assistant.txt`).

## 7. Automated acceptance suite

```bash
javac -encoding UTF-8 -d out $(find src/main/java -name "*.java")
javac -encoding UTF-8 -cp out -d out-test $(find src/test/java -name "*.java")
java -Dfile.encoding=UTF-8 -ea -cp "out;out-test;src/main/resources" my.um.fop.TestRunner
```

Prints `Assistant acceptance tests OK` covering: the acceptance demo, an ordinary
purchase below threshold, a second purchase above the same threshold, over-budget
rejection then explicit override, an unusually large expense, the final day of a month,
review deduplication across restart + reload, and legacy directories without
`assistant.txt`.

## 8. Offline/live behaviour

Opening the app, polling the feed and recording purchases **never call the live model**
— alerts, reviews and previews are computed deterministically in Java (the demo runs with
`ILMU_API_KEY=` and the offline mode badge stays accurate). The existing Pi/ILMU chat
path remains available for optional conversational follow-up from the Ask-a-question box.
