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
  tool("sync_duitnow_feed", "Use mode preview to review the simulated feed. Use mode import only with the user's confirmed categories and the Java preview details. Omit mode for the legacy allowance-only import.", {
    accountId: id,
    mode: { type: "string", enum: ["preview", "import"] },
    previewId: id,
    reviewDate: { type: "string" },
    reviewMonth: { type: "string" },
    category0: { type: "string" },
    category1: { type: "string" },
    category2: { type: "string" },
  }, ["accountId"], ({ mode, ...body }) => {
    if (mode === "preview") return { method: "GET", path: "/api/transactions/duitnow/preview?accountId=" + encodeURIComponent(body.accountId) };
    return { method: "POST", path: mode === "import" ? "/api/transactions/duitnow/import" : "/api/transactions/sync-duitnow", body };
  }),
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
  tool("pay_bill", "Pay a MYR utility or telco bill from the specified ledger account. Use allowOverBudget only for an explicitly requested override.", {
    accountId: id, biller: choices("TNB", "AIR_SELANGOR", "UNIFI", "MAXIS", "CELCOM", "DIGI", "ASTRO"),
    billAccountNo: string, amount: money, date, allowOverBudget: { type: "boolean" },
  }, ["accountId", "biller", "billAccountNo", "amount"],
    body => ({ method: "POST", path: "/api/payments/bill", body })),
  tool("list_payees", "List the saved payees that can receive DuitNow transfers.", {}, [],
    () => ({ method: "GET", path: "/api/payees" })),
  tool("add_payee", "Save a new payee so it can receive DuitNow transfers later.", {
    id, name: string, proxyType: choices("MOBILE", "NRIC", "ACCOUNT"), proxyValue: string, bankName: string,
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
  tool("list_bills", "List scheduled bill occurrences with unpaid balances; optional month filter (YYYY-MM).", {
    month: { type: "string", description: "Occurrence month in YYYY-MM format." },
  }, [],
    query => ({ method: "GET", path: "/api/bills", query })),
  tool("create_bill", "Schedule a one-time or monthly bill in MYR with a due date.", {
    id, name: string, amount: money, dueDate: { type: "string", description: "Due date in YYYY-MM-DD format." },
    monthly: { type: "boolean", description: "True when the bill repeats every month." },
  }, ["name", "amount", "dueDate"],
    body => ({ method: "POST", path: "/api/bills", body })),
  tool("update_bill", "Edit a bill with scope thisMonth (one occurrence) or thisMonthOnward (series).", {
    scope: choices("thisMonth", "thisMonthOnward"), month: { type: "string" }, amount: money, name: string,
  }, ["scope", "month", "amount"],
    ({ id, ...body }) => ({ method: "PUT", path: "/api/bills/" + encodeURIComponent(id), body })),
  tool("delete_bill", "Delete the scheduled bill (must have no payment links).", { id }, ["id"],
    ({ id }) => ({ method: "DELETE", path: "/api/bills/" + encodeURIComponent(id) })),
  tool("record_bill_payment", "Post an expense and allocate it to a bill occurrence in one operation.", {
    accountId: id, amount: money, billId: id, billMonth: { type: "string" }, date, description: string,
  }, ["accountId", "amount", "billId", "billMonth"],
    body => ({ method: "POST", path: "/api/bills/" + encodeURIComponent(body.billId) + "/record-payment", body })),
  tool("link_bill_expense", "Allocate an existing expense to a bill occurrence without an extra debit.", {
    transactionId: id, allocationBill0: id, allocationMonth0: { type: "string" }, allocationAmount0: money,
  }, ["transactionId", "allocationBill0", "allocationMonth0", "allocationAmount0"],
    body => ({ method: "POST", path: "/api/bills/" + encodeURIComponent(body.allocationBill0) + "/link-expense", body })),
  tool("get_safe_to_spend", "Safe-to-spend-after-bills: daily MYR for the rest of the month once unpaid bills are reserved.", {
  }, [],
    () => ({ method: "GET", path: "/api/analytics/safe-to-spend-bills" })),
]);
