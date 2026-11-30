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
  const cases = [
    [bank, "list_accounts", {}, "GET", "/api/accounts"],
    [bank, "create_account", account, "POST", "/api/accounts", account],
    [bank, "delete_account", { id: "A:1" }, "DELETE", "/api/accounts/A%3A1"],
    [bank, "list_transactions", filters, "GET", "/api/transactions?accountId=A1&category=Food+%26+drinks&type=EXPENSE&q=a%2Bb&sortBy=amount&order=desc"],
    [bank, "create_transaction", expense, "POST", "/api/transactions", expense],
    [bank, "transfer_funds", transfer, "POST", "/api/transactions", { ...transfer, type: "TRANSFER" }],
    [bank, "sync_duitnow_feed", { accountId: "A1" }, "POST", "/api/transactions/sync-duitnow", { accountId: "A1" }],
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
