#!/usr/bin/env node
"use strict";

const { string, id, money, choices, tool, serve } = require("./finance-bridge");

const transaction = {
  id, accountId: id, amount: money,
  date: { type: "string", description: "Transaction date in YYYY-MM-DD format." },
  description: string,
};

const date = { type: "string", description: "Transaction date in YYYY-MM-DD format; omit for today." };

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
  tool("list_providers", "List the banks and e-wallets the user can connect, which are connected, their linked accounts and when each last synced. Connecting or disconnecting is done by the user in the app, never by this tool.", {}, [],
    () => ({ method: "GET", path: "/api/providers" })),
  tool("sync_provider", "Pull new balances and transactions from one connected bank or e-wallet into the ledger.", {
    code: choices("MAYBANK", "CIMB", "PBB", "RHB", "HLB", "AMBANK", "TNG", "BOOST", "SHOPEEPAY", "GXBANK", "BOOSTBANK", "AEON", "RYT"),
  }, ["code"], ({ code }) => ({ method: "POST", path: "/api/providers/" + encodeURIComponent(code) + "/sync", body: {} })),
  tool("sync_all_providers", "Pull new balances and transactions from every connected bank or e-wallet.", {}, [],
    () => ({ method: "POST", path: "/api/providers/sync", body: {} })),
  tool("get_account", "Fetch a single ledger account and its current MYR balance.", { id }, ["id"],
    ({ id }) => ({ method: "GET", path: "/api/accounts/" + encodeURIComponent(id) })),
  tool("deposit", "Deposit MYR into the specified ledger account.", {
    accountId: id, amount: money, description: string, date,
  }, ["accountId", "amount"],
    ({ accountId, ...body }) => ({ method: "POST", path: "/api/accounts/" + encodeURIComponent(accountId) + "/deposit", body })),
  tool("withdraw", "Withdraw MYR from the specified ledger account. Use allowOverBudget only for an explicitly requested override.", {
    accountId: id, amount: money, description: string, date, allowOverBudget: { type: "boolean" },
  }, ["accountId", "amount"],
    ({ accountId, ...body }) => ({ method: "POST", path: "/api/accounts/" + encodeURIComponent(accountId) + "/withdraw", body })),
  tool("get_transaction", "Fetch a single ledger transaction by its id.", { id }, ["id"],
    ({ id }) => ({ method: "GET", path: "/api/transactions/" + encodeURIComponent(id) })),
  tool("get_statement", "Fetch the MYR statement for an account and month; the bank also saves the statement as a text report and returns its path.", {
    accountId: id, month: { type: "string", description: "Statement month in YYYY-MM format." },
  }, ["accountId", "month"],
    ({ accountId, month }) => ({ method: "GET", path: "/api/accounts/" + encodeURIComponent(accountId) + "/statement", query: { month } })),
  tool("list_scheduled_bills", "List schedules and unpaid occurrences with their billId, dueDate and unpaidAmount before paying a scheduled bill.", {}, [],
    () => ({ method: "GET", path: "/api/bills" })),
  tool("pay_bill", "For a scheduled bill, use list_scheduled_bills and pass its scheduledBillId and scheduledDueDate to record the payment. For an unscheduled utility bill, supply biller and billAccountNo. Use allowOverBudget only for an explicitly requested override.", {
    accountId: id, biller: choices("TNB", "AIR_SELANGOR", "MAXIS", "CELCOMDIGI", "UMOBILE", "UNIFI", "ASTRO", "CELCOM", "DIGI"),
    billAccountNo: string, scheduledBillId: id, scheduledDueDate: { type: "string", description: "Occurrence dueDate in YYYY-MM-DD format." },
    amount: money, date, allowOverBudget: { type: "boolean" },
  }, ["accountId", "amount"],
    body => ({ method: "POST", path: "/api/payments/bill", body })),
  tool("list_payees", "List the saved payees that can receive DuitNow transfers.", {}, [],
    () => ({ method: "GET", path: "/api/payees" })),
  tool("add_payee", "Save a new payee so it can receive DuitNow transfers later. proxyValue: mobile (e.g. 0123456789), 12-digit NRIC, or account number. bankName is required only for ACCOUNT and must be a bank name exactly as the app's DuitNow bank list shows it (GET /api/payments/duitnow-banks), e.g. Maybank, CIMB Bank, Public Bank.", {
    id, name: string, proxyType: choices("MOBILE", "NRIC", "ACCOUNT"), proxyValue: string,
    bankName: { ...string, description: "Required only for ACCOUNT. A bank name exactly as the app's DuitNow bank list shows it (GET /api/payments/duitnow-banks), e.g. Maybank, CIMB Bank, Public Bank." },
  }, ["name", "proxyType", "proxyValue"], body => ({ method: "POST", path: "/api/payees", body })),
  tool("delete_payee", "Delete the specified saved payee.", { id }, ["id"],
    ({ id }) => ({ method: "DELETE", path: "/api/payees/" + encodeURIComponent(id) })),
  tool("duitnow_transfer", "Send MYR from an account to a saved payee over DuitNow; add the payee first. Use allowOverBudget only for an explicitly requested override.", {
    accountId: id, payeeId: id, amount: money, description: string, date, allowOverBudget: { type: "boolean" },
  }, ["accountId", "payeeId", "amount"], body => ({ method: "POST", path: "/api/payments/duitnow", body })),
  tool("list_loans", "List all loans and their MYR outstanding amounts.", {}, [],
    () => ({ method: "GET", path: "/api/loans" })),
  tool("get_loan", "Fetch a single loan and its MYR outstanding amount by id.", { id }, ["id"],
    ({ id }) => ({ method: "GET", path: "/api/loans/" + encodeURIComponent(id) })),
  tool("apply_loan", "Apply for a MYR loan, which stays PENDING until a bank officer approves it.", {
    accountId: id, loanType: choices("PERSONAL", "STUDY", "CAR"), principal: money, termMonths: { type: "integer" },
  }, ["accountId", "loanType", "principal", "termMonths"],
    body => ({ method: "POST", path: "/api/loans", body })),
  tool("pay_loan", "Repay MYR toward the specified loan from the specified account.", {
    id, accountId: id, amount: money, date,
  }, ["id", "amount"],
    ({ id, ...body }) => ({ method: "POST", path: "/api/loans/" + encodeURIComponent(id) + "/pay", body })),
]);
