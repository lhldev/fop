"use strict";

const { createInterface } = require("node:readline");

const string = { type: "string" };
const id = { type: "string", pattern: "^(?!\\.{1,2}$)[^/\\\\?#\\s]+$" };
const money = { type: "string", description: "Exact MYR decimal string, e.g. 12.50." };
const choices = (...values) => ({ type: "string", enum: values });
const protocolVersions = ["2025-11-25", "2025-06-18", "2025-03-26", "2024-11-05"];

function tool(name, description, properties, required, request) {
  const inputSchema = { type: "object", properties, required, additionalProperties: false };
  return { name, description, inputSchema, request };
}

function validate(args, schema) {
  if (!args || typeof args !== "object" || Array.isArray(args)) return "Expected an arguments object.";
  for (const key of schema.required) {
    if (!Object.hasOwn(args, key)) return `Missing argument: ${key}`;
  }
  for (const [key, value] of Object.entries(args)) {
    if (!Object.hasOwn(schema.properties, key)) return `Unknown argument: ${key}`;
    const field = schema.properties[key];
    const validType = field.type === "integer" ? Number.isInteger(value) : typeof value === field.type;
    if (!validType || (field.enum && !field.enum.includes(value)) ||
        (field.pattern && !new RegExp(field.pattern).test(value))) return `Invalid argument: ${key}`;
  }
}

function content(text, isError = false) {
  return { content: [{ type: "text", text }], isError };
}

async function forward({ method, path, query, body }) {
  const url = new URL(path, process.env.FOP_API_BASE_URL || "http://127.0.0.1:8080");
  if (query) url.search = new URLSearchParams(query).toString();
  try {
    const response = await fetch(url, {
      method, redirect: "error", signal: AbortSignal.timeout(10000),
      headers: body ? { "Content-Type": "application/json", Accept: "application/json" } : { Accept: "application/json" },
      body: body ? JSON.stringify(body) : undefined,
    });
    const raw = await response.text();
    if (!response.ok) return content(`HTTP ${response.status}\n${raw}`, true);
    if (response.status === 204 && method === "DELETE") return content("HTTP 204");
    let payload;
    try {
      payload = JSON.parse(raw);
    } catch {
      return content(`The Java API returned HTTP ${response.status} without a JSON result for ${path}.`, true);
    }
    // The current Java catch-all returns its health document for missing routes.
    if (payload?.service === "fop-java-pi-backend" && payload.status === "ok") {
      return content(`The Java financial endpoint ${method} ${path} is unavailable (received health response).`, true);
    }
    return content(raw);
  } catch (error) {
    const message = `Java API request failed for ${method} ${path}: ${error.message}.`;
    return content(method === "GET" ? message : message + " Check the ledger before retrying.", true);
  }
}

async function serve(name, tools) {
  const lines = createInterface({ input: process.stdin, crlfDelay: Infinity });
  const catalog = tools.map(({ name, description, inputSchema }) => ({ name, description, inputSchema }));
  const send = (id, fields) => process.stdout.write(JSON.stringify({ jsonrpc: "2.0", id, ...fields }) + "\n");
  const fail = (id, code, message) => send(id, { error: { code, message } });
  for await (const line of lines) {
    if (!line.trim()) continue;
    let message;
    try {
      message = JSON.parse(line);
    } catch {
      fail(null, -32700, "Parse error");
      continue;
    }
    if (message?.jsonrpc !== "2.0" || typeof message.method !== "string") {
      fail(null, -32600, "Invalid request");
      continue;
    }
    if (!Object.hasOwn(message, "id")) continue;
    const { id, method, params } = message;
    switch (method) {
      case "initialize":
        send(id, { result: {
          protocolVersion: protocolVersions.includes(params?.protocolVersion) ? params.protocolVersion : protocolVersions[0],
          capabilities: { tools: {} }, serverInfo: { name, version: "1.0.0" },
        } });
        break;
      case "ping":
        send(id, { result: {} });
        break;
      case "tools/list":
        send(id, { result: { tools: catalog } });
        break;
      case "tools/call": {
        const entry = tools.find(item => item.name === params?.name);
        if (!entry) {
          fail(id, -32602, "Unknown financial tool");
          break;
        }
        const args = params.arguments === undefined ? {} : params.arguments;
        const error = validate(args, entry.inputSchema);
        if (error) {
          fail(id, -32602, error);
          break;
        }
        try {
          send(id, { result: await forward(entry.request(args)) });
        } catch (error) {
          send(id, { result: content(error.message, true) });
        }
        break;
      }
      default:
        fail(id, -32601, "Method not found");
    }
  }
}

module.exports = { string, id, money, choices, tool, serve };
