"use strict";

const assert = require("node:assert/strict");
const { once } = require("node:events");
const { createServer } = require("node:http");
const test = require("node:test");
const { client } = require("./client");

test("registered finance servers forward their complete HTTP contracts", { timeout: 20000 }, async t => {
  const requests = [];
  let status = 200;
  let response = { id: "TX-1", amount: "12.50" };
  const http = createServer(async (req, res) => {
    let raw = "";
    for await (const chunk of req) raw += chunk;
    requests.push({ method: req.method, url: req.url, body: raw ? JSON.parse(raw) : undefined });
    res.writeHead(status, { "Content-Type": "application/json" });
    res.end(JSON.stringify(response));
  });
  http.listen(0, "127.0.0.1");
  await once(http, "listening");
  t.after(() => { http.close(); http.closeAllConnections(); });
  const origin = "http://127.0.0.1:" + http.address().port;
  const bank = client(t, "malaysian-bank", origin);
  const analyzer = client(t, "financial-analyzer", origin);
  const account = { id: "A1", type: "SAVINGS", name: "Campus", balance: "100.00" };
  const expense = { accountId: "A1", type: "EXPENSE", category: "Food", amount: "12.50", date: "2026-11-30" };
  const transfer = { accountId: "A1", targetAccountId: "A2", amount: "1.05", date: expense.date };
  const budget = { category: "Food", monthlyLimit: "90.00", alertThresholdPct: 80, month: "2026-11" };
  const filters = { accountId: "A1", category: "Food & drinks", type: "EXPENSE", q: "a+b", sortBy: "amount", order: "desc" };
  const deposit = { accountId: "A1", amount: "12.50", description: "Top up", date: expense.date };
  const withdraw = { accountId: "A1", amount: "5.00" };
  const payee = { id: "P1", name: "Alice", proxyType: "MOBILE", proxyValue: "0123456789", bankName: "Maybank" };
  const duitnow = { accountId: "A1", payeeId: "P1", amount: "1.05", description: "Lunch", date: expense.date };
  const bill = { accountId: "A1", biller: "TNB", billAccountNo: "220012345678", amount: "12.50", date: expense.date };
  const mobileBill = { accountId: "A1", biller: "CELCOMDIGI", billAccountNo: "0123456789", amount: "20.00", date: expense.date };
  const loan = { accountId: "A1", loanType: "STUDY", principal: "1000.00", termMonths: 12 };
  const cases = [
    [bank, "list_accounts", {}, "GET", "/api/accounts"],
    [bank, "create_account", account, "POST", "/api/accounts", account],
    [bank, "delete_account", { id: "A:1" }, "DELETE", "/api/accounts/A%3A1"],
    [bank, "get_account", { id: "A1" }, "GET", "/api/accounts/A1"],
    [bank, "deposit", deposit, "POST", "/api/accounts/A1/deposit", { amount: "12.50", description: "Top up", date: "2026-11-30" }],
    [bank, "withdraw", withdraw, "POST", "/api/accounts/A1/withdraw", { amount: "5.00" }],
    [bank, "get_statement", { accountId: "A1", month: "2026-11" }, "GET", "/api/accounts/A1/statement?month=2026-11"],
    [bank, "list_transactions", filters, "GET", "/api/transactions?accountId=A1&category=Food+%26+drinks&type=EXPENSE&q=a%2Bb&sortBy=amount&order=desc"],
    [bank, "create_transaction", expense, "POST", "/api/transactions", expense],
    [bank, "get_transaction", { id: "TX-1" }, "GET", "/api/transactions/TX-1"],
    [bank, "transfer_funds", transfer, "POST", "/api/transactions", { ...transfer, type: "TRANSFER" }],
    [bank, "sync_duitnow_feed", { accountId: "A1" }, "POST", "/api/transactions/sync-duitnow", { accountId: "A1" }],
    [bank, "list_providers", {}, "GET", "/api/providers"],
    [bank, "sync_provider", { code: "TNG" }, "POST", "/api/providers/TNG/sync", {}],
    [bank, "sync_all_providers", {}, "POST", "/api/providers/sync", {}],
    [bank, "pay_bill", bill, "POST", "/api/payments/bill", bill],
    [bank, "pay_bill", mobileBill, "POST", "/api/payments/bill", mobileBill],
    [bank, "list_scheduled_bills", {}, "GET", "/api/bills"],
    [bank, "list_payees", {}, "GET", "/api/payees"],
    [bank, "add_payee", payee, "POST", "/api/payees", payee],
    [bank, "delete_payee", { id: "P:1" }, "DELETE", "/api/payees/P%3A1"],
    [bank, "duitnow_transfer", duitnow, "POST", "/api/payments/duitnow", duitnow],
    [bank, "list_loans", {}, "GET", "/api/loans"],
    [bank, "get_loan", { id: "L1" }, "GET", "/api/loans/L1"],
    [bank, "apply_loan", loan, "POST", "/api/loans", loan],
    [bank, "pay_loan", { id: "L1", accountId: "A1", amount: "100.00", date: expense.date }, "POST", "/api/loans/L1/pay",
      { accountId: "A1", amount: "100.00", date: "2026-11-30" }],
    [analyzer, "get_analytics_summary", {}, "GET", "/api/analytics/summary"],
    [analyzer, "list_budgets", {}, "GET", "/api/budgets"],
    [analyzer, "upsert_budget", budget, "POST", "/api/budgets", budget],
    [analyzer, "upsert_budget", { id: "B1", ...budget }, "PUT", "/api/budgets/B1", budget],
    [analyzer, "delete_budget", { id: "B1" }, "DELETE", "/api/budgets/B1"],
  ];
  for (const [send, name] of [[bank, "malaysian-bank"], [analyzer, "financial-analyzer"]]) {
    const init = await send("initialize", { protocolVersion: "2024-11-05" });
    assert.equal(init.result.serverInfo.name, name);
    const listed = await send("tools/list", {});
    const expected = new Set(cases.filter(row => row[0] === send).map(row => row[1]));
    assert.deepEqual(new Set(listed.result.tools.map(tool => tool.name)), expected);
  }
  for (const [send, name, args, method, url, body] of cases) {
    const reply = await send("tools/call", { name, arguments: args });
    assert.equal(reply.result.isError, false, name + ": " + reply.result.content[0].text);
    assert.deepEqual(JSON.parse(reply.result.content[0].text), response);
    assert.deepEqual(requests.shift(), { method, url, body });
  }

  for (const args of [{ ...expense, allowOverBudget: "false" }, { ...expense, unknown: true }]) {
    const reply = await bank("tools/call", { name: "create_transaction", arguments: args });
    assert.equal(reply.error.code, -32602);
  }
  assert.equal((await bank("tools/call", { name: "delete_account", arguments: { id: ".." } })).error.code, -32602);
  assert.equal(requests.length, 0);

  status = 422;
  response = { error: "BudgetLimitExceededException", message: "Food budget exceeded", timestamp: "2026-11-30T00:00:00Z" };
  const rejected = await bank("tools/call", { name: "create_transaction", arguments: expense });
  assert.equal(rejected.result.isError, true);
  assert.equal(rejected.result.content[0].text, "HTTP 422\n" + JSON.stringify(response));
  assert.equal(requests.length, 1, "A rejected expense must never be automatically retried");
  status = 200;
  response = { status: "ok", service: "fop-java-pi-backend" };
  const missing = await analyzer("tools/call", { name: "get_analytics_summary" });
  assert.equal(missing.result.isError, true);
  assert.match(missing.result.content[0].text, /endpoint.*unavailable/);

  status = 204;
  const deleted = await analyzer("tools/call", { name: "delete_budget", arguments: { id: "B1" } });
  assert.equal(deleted.result.isError, false);
  assert.equal(deleted.result.content[0].text, "HTTP 204");
});
