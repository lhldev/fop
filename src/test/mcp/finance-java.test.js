"use strict";

const assert = require("node:assert/strict");
const { spawn, execFileSync } = require("node:child_process");
const { once } = require("node:events");
const fs = require("node:fs/promises");
const os = require("node:os");
const path = require("node:path");
const { createInterface } = require("node:readline");
const test = require("node:test");
const { client } = require("./client");

const root = path.resolve(__dirname, "../../..");
async function server(t, classes, directory, jvmOptions = []) {
  const child = spawn("java", [...jvmOptions, "-Dfop.port=0", "-cp", classes, "my.um.fop.Main"], {
    cwd: root, env: { ...process.env, FOP_DATA_DIR: directory }, stdio: ["ignore", "pipe", "inherit"],
  });
  const exit = once(child, "exit");
  const stop = async () => { child.kill(); await exit; };
  t.after(stop);
  let origin;
  let officerToken;
  for await (const line of createInterface({ input: child.stdout })) {
    const port = /Backend started on port (\d+)/.exec(line);
    if (port) origin = "http://127.0.0.1:" + port[1];
    const officer = /Bank officer token for this run: (\S+)/.exec(line);
    if (officer) officerToken = officer[1];
    if (origin && officerToken) return { origin, officerToken, stop };
  }
  throw new Error("Java did not start");
}

async function fixture() {
  const temp = await fs.mkdtemp(path.join(os.tmpdir(), "fop-finance-test-"));
  const classes = path.join(temp, "classes");
  await fs.mkdir(classes);
  execFileSync("javac", ["--release", "21", "-encoding", "UTF-8", "-Xlint:all", "-sourcepath", "src/main/java",
    "-d", classes, "src/main/java/my/um/fop/Main.java"], { cwd: root });
  return { temp, classes, data: path.join(temp, "data") };
}

function tools(t, name, origin) {
  const send = client(t, name, origin);
  return async (name, args = {}) => {
    const reply = await send("tools/call", { name, arguments: args });
    assert.ok(reply.result, JSON.stringify(reply));
    const text = reply.result.content[0].text;
    if (reply.result.isError) throw new Error(text);
    return JSON.parse(text);
  };
}

test("bank and analyzer MCP tools share a persistent Java ledger", { timeout: 60000 }, async t => {
  const { temp, classes, data } = await fixture();
  const first = await server(t, classes, data);
  const bank = tools(t, "malaysian-bank", first.origin);
  const analyzer = tools(t, "financial-analyzer", first.origin);
  const wallet = { id: "W", type: "STUDENT_EWALLET", name: "Campus", balance: "100.00" };
  await bank("create_account", wallet);
  await assert.rejects(bank("create_account", wallet), /409.*\n.*DuplicateAccountException/);
  await bank("create_account", { id: "S", type: "SAVINGS", name: "Reserve", balance: "50.00", extraField: "20.00" });
  const budget = { category: "Food", month: "2026-11", monthlyLimit: "15.00", alertThresholdPct: 80 };
  const created = await analyzer("upsert_budget", budget);
  await analyzer("upsert_budget", { ...budget, id: created.id, alertThresholdPct: 75 });
  const lunch = { id: "TX-lunch", type: "EXPENSE", accountId: "W", category: "Food", amount: "12.50",
    date: "2026-11-30", description: 'Lunch "set" A+B' };
  assert.equal((await bank("create_transaction", lunch)).flagged, true);
  const expense = { ...lunch, id: "TX-tea", amount: "3.00" };
  await assert.rejects(bank("create_transaction", expense), /HTTP 422\n.*BudgetLimitExceededException/);
  assert.equal((await bank("list_accounts"))[0].balance, "87.50");
  await bank("create_transaction", { ...expense, allowOverBudget: true });
  const transfer = { accountId: "S", targetAccountId: "W", date: lunch.date, amount: "31.00" };
  await assert.rejects(bank("transfer_funds", transfer), /InsufficientBalanceException/);
  await bank("transfer_funds", { ...transfer, amount: "1.00" });
  await assert.rejects(bank("create_transaction", { ...expense, amount: "NaN" }), /InvalidTransactionAmountException/);
  await assert.rejects(bank("delete_account", { id: "absent" }), /EntityNotFoundException/);
  await assert.rejects(bank("delete_account", { id: "S" }), /HTTP 409/);
  assert.equal((await bank("sync_duitnow_feed", { accountId: "W" })).imported, 1);
  assert.equal((await bank("sync_duitnow_feed", { accountId: "W" })).imported, 0);
  assert.deepEqual((await bank("list_transactions", { category: "food", q: "A+B", sortBy: "amount", order: "asc" }))
    .map(row => row.id), ["TX-tea", "TX-lunch"]);
  const summary = await analyzer("get_analytics_summary");
  assert.equal(summary.categorySpending[0].spent, "15.50");
  assert.deepEqual(summary.monthlyCashflow, [{ month: "2026-11", income: "25.00", expense: "15.50" }]);
  assert.equal(summary.budgetBurnRates[0].overBudget, true);
  assert.equal(summary.flaggedAnomalies.length, 2);
  const balances = (await bank("list_accounts")).map(row => row.balance);
  assert.deepEqual(balances, ["110.50", "49.00"]);

  // Two independently scheduled debits cannot spend the same available balance.
  const sendExpense = id => fetch(first.origin + "/api/transactions", { method: "POST",
    headers: { "Content-Type": "application/json" }, body: JSON.stringify({ ...lunch, id, accountId: "S", category: "Books", amount: "25.00" }) });
  const parallel = await Promise.all([sendExpense("C1"), sendExpense("C2")]);
  assert.deepEqual(parallel.map(reply => reply.status).sort(), [201, 422]);
  const winner = await parallel.find(reply => reply.status === 201).json();
  assert.equal((await fetch(first.origin + "/api/transactions/" + winner.id, { method: "DELETE" })).status, 200);
  const unicodeId = "wallet-\u{1F4B0}";
  await bank("create_account", { ...wallet, id: unicodeId });
  const accountsBeforeInvalidId = await bank("list_accounts");
  for (const invalidId of ["wallet-\uD83D", "wallet-\uDCB0"]) {
    await assert.rejects(bank("create_account", { ...wallet, id: invalidId }), /HTTP 400\n.*InvalidRequest/);
  }
  assert.deepEqual(await bank("list_accounts"), accountsBeforeInvalidId);
  await first.stop();
  assert.match(await fs.readFile(path.join(data, "transactions.txt"), "utf8"), /EXPENSE\|TX-lunch\|W\|Food\|12\.50/);

  const second = await server(t, classes, data);
  const restored = tools(t, "malaysian-bank", second.origin);
  const budgets = tools(t, "financial-analyzer", second.origin);
  assert.deepEqual(await restored("list_accounts"), accountsBeforeInvalidId);
  await restored("delete_account", { id: unicodeId });
  assert.deepEqual((await restored("list_accounts")).map(row => row.balance), balances);
  assert.equal((await restored("list_transactions")).length, 4);
  assert.equal((await restored("sync_duitnow_feed", { accountId: "W" })).imported, 0);
  assert.equal((await budgets("list_budgets"))[0].alertThresholdPct, 75);
  assert.deepEqual(await budgets("get_analytics_summary"), summary);
  await budgets("delete_budget", { id: created.id });
  await restored("create_account", { ...wallet, id: "unused" });
  await restored("delete_account", { id: "unused" });
  const saved = await fs.readFile(path.join(data, "accounts.txt"), "utf8");
  await fs.appendFile(path.join(data, "accounts.txt"), "BROKEN\n");
  const reload = () => fetch(second.origin + "/api/system/reload", { method: "POST" });
  const bad = await reload();
  assert.equal(bad.status, 422);
  assert.equal((await bad.json()).error, "CorruptedDataFileException");
  await assert.rejects(restored("create_account", { ...wallet, id: "blocked" }), /CorruptedDataFileException/);
  await fs.writeFile(path.join(data, "accounts.txt"), saved);
  assert.equal((await reload()).status, 200);
  await fs.writeFile(path.join(data, "accounts.txt"), Buffer.concat([Buffer.from(saved), Buffer.from([0xff])]));
  const badEncoding = await reload();
  assert.equal(badEncoding.status, 422);
  assert.match((await badEncoding.json()).message, /UTF-8/);
  await fs.writeFile(path.join(data, "accounts.txt"), saved);
  assert.equal((await reload()).status, 200);
  assert.deepEqual((await restored("list_accounts")).map(row => row.balance), balances);
  await second.stop();
  assert.equal(path.dirname(temp), path.resolve(os.tmpdir()));
  await fs.rm(temp, { recursive: true });
});

test("ported bank tools preserve loans, wallet limits, and separate statements", { timeout: 60000 }, async t => {
  const { temp, classes, data } = await fixture();
  await fs.mkdir(data);
  await fs.writeFile(path.join(data, "accounts.txt"), "STUDENT_EWALLET|W|Legacy wallet|1501.00|\n");
  for (const name of ["transactions.txt", "budgets.txt"]) await fs.writeFile(path.join(data, name), "");

  const first = await server(t, classes, data);
  const bank = tools(t, "malaysian-bank", first.origin);
  const account = { id: "A:1", type: "SAVINGS", name: "Borrower", balance: "100.00" };
  await bank("create_account", account);
  await bank("create_account", { ...account, id: "A_1", name: "Other" });
  await assert.rejects(bank("create_account", { ...account, id: "new-wallet", type: "STUDENT_EWALLET", balance: "1500.01" }),
    /HTTP 400\n.*InvalidTransactionAmountException/);
  assert.equal((await bank("get_account", { id: "W" })).balance, "1501.00");
  assert.equal((await bank("withdraw", { accountId: "W", amount: "1.00" })).account.balance, "1500.00");
  await assert.rejects(bank("deposit", { accountId: "W", amount: "0.01" }), /HTTP 400\n.*InvalidTransactionAmountException/);
  await assert.rejects(bank("transfer_funds", { accountId: account.id, targetAccountId: "W", amount: "1.00", date: "2026-11-30" }),
    /HTTP 400\n.*InvalidTransactionAmountException/);
  assert.equal((await bank("get_account", { id: account.id })).balance, "100.00");

  const loanArgs = { accountId: account.id, loanType: "STUDY", principal: "1000.00", termMonths: 12 };
  const loan = await bank("apply_loan", loanArgs);
  const declined = await bank("apply_loan", loanArgs);
  await assert.rejects(bank("delete_account", { id: account.id }), /HTTP 409\n.*open loan/);
  const decide = (id, action, token) => fetch(first.origin + "/api/loans/" + id + "/" + action, { method: "POST",
    headers: { "Content-Type": "application/json", ...(token ? { Authorization: "Bearer " + token } : {}) },
    body: JSON.stringify({ id: "disbursement" }) });
  assert.equal((await decide(loan.id, "approve")).status, 403);
  assert.equal((await decide(declined.id, "reject", "invalid")).status, 403);
  assert.equal((await bank("get_loan", { id: loan.id })).status, "PENDING");
  assert.equal((await decide(loan.id, "approve", first.officerToken)).status, 201);
  assert.equal((await decide(declined.id, "reject", first.officerToken)).status, 201);
  const repayment = await bank("pay_loan", { id: loan.id, amount: "200.00" });
  assert.equal(repayment.loan.outstanding, "810.00");
  for (const id of ["disbursement", repayment.transaction.id]) {
    assert.equal((await fetch(first.origin + "/api/transactions/" + id, { method: "DELETE" })).status, 409);
  }
  assert.equal((await bank("get_account", { id: account.id })).balance, "900.00");

  const firstReport = await bank("get_statement", { accountId: account.id, month: "2026-11" });
  const secondReport = await bank("get_statement", { accountId: "A_1", month: "2026-11" });
  assert.notEqual(firstReport.reportFile, secondReport.reportFile);
  assert.match(await fs.readFile(firstReport.reportFile, "utf8"), /Holder: +Borrower/);
  assert.match(await fs.readFile(secondReport.reportFile, "utf8"), /Holder: +Other/);

  await first.stop();
  // Exercise the date boundary even on a development machine set to Malaysia time.
  const now = new Date();
  const malaysiaDate = now.toLocaleDateString("sv-SE", { timeZone: "Asia/Kuala_Lumpur" });
  const westDate = now.toLocaleDateString("sv-SE", { timeZone: "Etc/GMT+12" });
  const otherZone = malaysiaDate === westDate ? "GMT+14:00" : "GMT-12:00";
  const second = await server(t, classes, data, ["-Duser.timezone=" + otherZone]);
  const restored = tools(t, "malaysian-bank", second.origin);
  assert.equal((await restored("get_account", { id: account.id })).balance, "900.00");
  assert.equal((await restored("get_loan", { id: loan.id })).outstanding, "810.00");
  assert.equal((await restored("get_loan", { id: declined.id })).status, "REJECTED");
  for (const name of ["loans.txt", "payees.txt"]) await fs.rename(path.join(data, name), path.join(data, name + ".bak"));
  const reload = () => fetch(second.origin + "/api/system/reload", { method: "POST" });
  const incomplete = await reload();
  assert.equal(incomplete.status, 422);
  assert.match((await incomplete.json()).message, /loans\.txt/);
  await assert.rejects(restored("list_loans"), /CorruptedDataFileException/);
  for (const name of ["loans.txt", "payees.txt"]) await fs.rename(path.join(data, name + ".bak"), path.join(data, name));
  assert.equal((await reload()).status, 200);
  assert.equal((await restored("get_loan", { id: loan.id })).outstanding, "810.00");
  const todayMY = new Date().toLocaleDateString("sv-SE", { timeZone: "Asia/Kuala_Lumpur" });
  const schedule = { name: "Rent", amount: "40.00", recurrence: "MONTHLY", dueDate: todayMY };
  const submitBill = (method, pathSuffix, body) => fetch(second.origin + "/api/bills" + pathSuffix, {
    method, headers: { "Content-Type": "application/json" }, body: JSON.stringify(body)
  });
  const stale = { ...schedule, dueDate: "1026-12-01" };
  assert.equal((await submitBill("POST", "", stale)).status, 400);
  const createdBill = await submitBill("POST", "", schedule);
  assert.equal(createdBill.status, 201);
  const { id: billId } = await createdBill.json();
  assert.equal((await submitBill("PUT", "/" + billId, stale)).status, 400);
  const before = await restored("list_scheduled_bills");
  assert.equal(before.unpaidTotal, "40.00");
  const due = before.occurrences[0];
  const paid = await restored("pay_bill", { accountId: account.id, amount: "40.00",
    scheduledBillId: due.billId, scheduledDueDate: due.dueDate });
  assert.equal(paid.transaction.description, "Rent");
  assert.equal(paid.transaction.date, todayMY);
  assert.equal((await restored("list_scheduled_bills")).unpaidTotal, "0.00");
  const utility = await restored("pay_bill", { accountId: account.id, amount: "1.00", biller: "TNB", billAccountNo: "220012345678" });
  assert.match(utility.transaction.extraField, /TNB · 220012345678/);
  const mobile = await restored("pay_bill", { accountId: account.id, amount: "1.00", biller: "CELCOMDIGI", billAccountNo: "+60 12-345 6789" });
  assert.match(mobile.transaction.extraField, /CelcomDigi · 0123456789/);
  const billsFile = path.join(data, "bills.txt");
  const savedBill = await fs.readFile(billsFile, "utf8");
  await fs.writeFile(billsFile, savedBill.trimEnd().replace(/\|$/, "") + "\n");
  const corrupt = await reload();
  assert.equal(corrupt.status, 422);
  assert.equal((await corrupt.json()).error, "CorruptedDataFileException");
  await fs.writeFile(billsFile, savedBill);
  assert.equal((await reload()).status, 200);
  await second.stop();
  assert.equal(path.dirname(temp), path.resolve(os.tmpdir()));
  await fs.rm(temp, { recursive: true });
});
