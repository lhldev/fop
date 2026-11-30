#!/usr/bin/env node
"use strict";

const { string, id, money, tool, serve } = require("./finance-bridge");

serve("financial-analyzer", [
  tool("get_analytics_summary", "Get Java-calculated spending by category, cashflow, budget usage, account distribution and anomalies.",
    {}, [], () => ({ method: "GET", path: "/api/analytics/summary" })),
  tool("list_budgets", "List the ledger's monthly category budgets and alert thresholds.", {}, [],
    () => ({ method: "GET", path: "/api/budgets" })),
  tool("upsert_budget", "Create a budget by omitting id, or update an existing budget by supplying its id.", {
    id, category: string, monthlyLimit: money, alertThresholdPct: { type: "integer" },
    month: { type: "string", description: "Budget month in YYYY-MM format." },
  }, ["category", "monthlyLimit", "alertThresholdPct", "month"], ({ id, ...body }) => id
    ? { method: "PUT", path: "/api/budgets/" + encodeURIComponent(id), body }
    : { method: "POST", path: "/api/budgets", body }),
  tool("delete_budget", "Delete the specified monthly category budget.", { id }, ["id"],
    ({ id }) => ({ method: "DELETE", path: "/api/budgets/" + encodeURIComponent(id) })),
]);
