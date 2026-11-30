#!/usr/bin/env node
"use strict";

const { string, id, money, choices, tool, serve } = require("./finance-bridge");

const transaction = {
  id, accountId: id, amount: money,
  date: { type: "string", description: "Transaction date in YYYY-MM-DD format." },
  description: string,
};

serve("malaysian-bank", [
  tool("list_accounts", "List ledger accounts and their current MYR balances.", {}, [],
    () => ({ method: "GET", path: "/api/accounts" })),
  tool("create_account", "Create a ledger account with an opening MYR balance.", {
    id, type: choices("SAVINGS", "STUDENT_EWALLET", "STABLECOIN"), name: string, balance: money, extraField: string,
  }, ["id", "type", "name", "balance"], body => ({ method: "POST", path: "/api/accounts", body })),
  tool("delete_account", "Delete the specified ledger account.", { id }, ["id"],
    ({ id }) => ({ method: "DELETE", path: "/api/accounts/" + encodeURIComponent(id) })),
  tool("list_transactions", "List transactions with optional Java-side filtering and sorting.", {
    accountId: id, category: string, type: choices("EXPENSE", "INCOME", "TRANSFER"),
    q: string, sortBy: choices("date", "amount"), order: choices("asc", "desc"),
  }, [], query => ({ method: "GET", path: "/api/transactions", query })),
  tool("create_transaction", "Record income or an expense. Use allowOverBudget only for an explicitly requested override.", {
    ...transaction, type: choices("EXPENSE", "INCOME"), category: string, extraField: string, allowOverBudget: { type: "boolean" },
  }, ["type", "accountId", "amount", "category", "date"], body => ({ method: "POST", path: "/api/transactions", body })),
  tool("transfer_funds", "Transfer MYR from accountId to targetAccountId as one ledger transaction.", {
    ...transaction, targetAccountId: id,
  }, ["accountId", "targetAccountId", "amount", "date"],
  args => ({ method: "POST", path: "/api/transactions", body: { ...args, type: "TRANSFER" } })),
  tool("sync_duitnow_feed", "Ask Java to import the mock DuitNow feed into the specified account.", {
    accountId: id,
  }, ["accountId"], body => ({ method: "POST", path: "/api/transactions/sync-duitnow", body })),
]);
