#!/usr/bin/env node
"use strict";

// Thin MCP JSON-RPC 2.0 bridge for malaysian-finance-rag. ALL retrieval logic
// (corpus reading, tokenizing, scoring, chunking) lives in the Java HttpServer
// behind KnowledgeRagService (AGENTS.md §3.1); this file only forwards tool calls
// to the Java HTTP API and frames the responses: no file reads, no scoring, no
// caching. stdout carries JSON-RPC messages only; diagnostics go to stderr.

const API_BASE = (process.env.FOP_API_BASE_URL || "http://127.0.0.1:8080").replace(/\/+$/, "");
const LOG_PREFIX = "[malaysian-finance-rag]";
const SERVER_INFO = { name: "malaysian-finance-rag", version: "1.0.0" };
const DEFAULT_PROTOCOL_VERSION = "2024-11-05";
const SUPPORTED_PROTOCOLS = ["2025-06-18", "2025-03-26", "2024-11-05"];
const REQUEST_TIMEOUT_MS = 5000;
const MAX_MESSAGE_BYTES = 8 * 1024 * 1024;
const log = (...parts) => console.error(LOG_PREFIX, ...parts);
// Tool schemas: the Java API exposes `sourceFilter` (not `source`) and expects a
// JSON-Schema object shape that pi's normalizer accepts.
const TOOLS = [
  {
    name: "hello_world",
    description: "Connectivity check: proxies GET /api/health on the Java backend.",
    inputSchema: { type: "object", properties: {} },
  },
  {
    name: "search_knowledge",
    description: "Keyword search over knowledge/*.md (BNM, DuitNow, EPF, LHDN, PIDM, student budgeting).",
    inputSchema: {
      type: "object",
      properties: {
        query: { type: "string", description: "Search keywords in English or Bahasa Malaysia" },
        limit: { type: "integer", description: "Max passages to return (default 5, max 20)" },
        sourceFilter: { type: "string", description: "Case-insensitive source filter, e.g. BNM, LHDN, PIDM" },
      },
      required: ["query"],
    },
  },
  {
    name: "get_document",
    description: "Fetch a knowledge document, or one section of it, with SOURCE|TITLE|URL metadata.",
    inputSchema: {
      type: "object",
      properties: {
        filename: { type: "string", description: "Markdown filename in knowledge/ (with or without .md)" },
        section: { type: "string", description: "Optional section heading to return only that section" },
      },
      required: ["filename"],
    },
  },
];

// Forwards one GET to the Java backend. A non-200 response or a transport
// failure becomes an MCP tool result with isError:true (a tool failure is a result,
// not a JSON-RPC protocol error).
async function apiGet(endpoint, params) {
  const url = new URL(API_BASE + endpoint);
  for (const key of Object.keys(params)) {
    const value = params[key];
    if (value !== undefined && value !== null && value !== "") {
      url.searchParams.set(key, String(value));
    }
  }
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), REQUEST_TIMEOUT_MS);
  try {
    const response = await fetch(url, { signal: controller.signal });
    const text = await response.text();
    let payload;
    try {
      payload = JSON.parse(text);
    } catch (_err) {
      payload = { raw: text };
    }
    const result = { content: [{ type: "text", text: JSON.stringify(payload, null, 2) }] };
    if (!response.ok) result.isError = true;
    return result;
  } catch (err) {
    return { isError: true, content: [{ type: "text", text: `Java backend unreachable at ${API_BASE}: ${err.message}` }] };
  } finally {
    clearTimeout(timer);
  }
}

function callTool(name, args) {
  const a = args && typeof args === "object" ? args : {};
  if (name === "hello_world") return apiGet("/api/health", {});
  if (name === "search_knowledge") {
    return apiGet("/api/knowledge/search", { query: String(a.query || ""), limit: a.limit, sourceFilter: a.sourceFilter });
  }
  if (name === "get_document") {
    return apiGet("/api/knowledge/document", { filename: String(a.filename || ""), section: a.section });
  }
  return Promise.resolve({ isError: true, content: [{ type: "text", text: `Unknown tool: ${name}` }] });
}

async function handleRequest(msg) {
  if (!msg || typeof msg !== "object" || Array.isArray(msg)) {
    return { jsonrpc: "2.0", id: null, error: { code: -32600, message: "Invalid Request" } };
  }
  const id = msg.id;
  const method = msg.method;
  const params = msg.params;
  if (id === undefined || id === null) return null; // notification: no reply
  if (method === "initialize") {
    const requested = params && typeof params.protocolVersion === "string" ? params.protocolVersion : "";
    const version = SUPPORTED_PROTOCOLS.includes(requested) ? requested : DEFAULT_PROTOCOL_VERSION;
    return { jsonrpc: "2.0", id, result: { protocolVersion: version, capabilities: { tools: {} }, serverInfo: SERVER_INFO } };
  }
  if (method === "ping") return { jsonrpc: "2.0", id, result: {} };
  if (method === "tools/list") return { jsonrpc: "2.0", id, result: { tools: TOOLS } };
  if (method === "tools/call") {
    const result = await callTool(params && params.name, params && params.arguments);
    return { jsonrpc: "2.0", id, result };
  }
  return { jsonrpc: "2.0", id, error: { code: -32601, message: `Method not found: ${method}` } };
}
// Framing: newline-delimited JSON-RPC by default, auto-latching to Content-Length
// framing once a client sends a Content-Length header.
let framingMode = "line";
let buffer = Buffer.alloc(0);

function findHeaderEnd(buf) {
  const crlf = buf.indexOf("\r\n\r\n");
  const lf = buf.indexOf("\n\n");
  if (crlf === -1 && lf === -1) return null;
  if (crlf === -1) return { end: lf, sep: 2 };
  if (lf === -1) return { end: crlf, sep: 4 };
  return crlf + 4 <= lf + 2 ? { end: crlf, sep: 4 } : { end: lf, sep: 2 };
}

function looksLikeContentLength(buf) {
  return /^\s*Content-Length:/i.test(buf.slice(0, Math.min(buf.length, 64)).toString("latin1"));
}

function sendResponse(responseObj) {
  if (!responseObj) return;
  const payload = JSON.stringify(responseObj);
  if (framingMode === "content-length") {
    process.stdout.write(`Content-Length: ${Buffer.byteLength(payload, "utf8")}\r\n\r\n${payload}`);
  } else {
    process.stdout.write(`${payload}\n`);
  }
}

async function dispatchJson(rawText) {
  let parsed;
  try {
    parsed = JSON.parse(rawText);
  } catch (err) {
    sendResponse({ jsonrpc: "2.0", id: null, error: { code: -32700, message: `Parse error: ${err.message}` } });
    return;
  }
  sendResponse(await handleRequest(parsed));
}

function processBuffer() {
  while (buffer.length > 0) {
    if (looksLikeContentLength(buffer)) {
      framingMode = "content-length";
      const header = findHeaderEnd(buffer);
      if (!header) return; // wait for the complete header block
      const headerText = buffer.slice(0, header.end).toString("utf8");
      const bodyStart = header.end + header.sep;
      const match = /Content-Length:\s*(\d+)/i.exec(headerText);
      if (!match) {
        buffer = buffer.slice(bodyStart);
        continue;
      }
      const contentLength = parseInt(match[1], 10);
      if (buffer.length < bodyStart + contentLength) return; // wait for the body
      const bodyText = buffer.slice(bodyStart, bodyStart + contentLength).toString("utf8");
      buffer = buffer.slice(bodyStart + contentLength);
      dispatchJson(bodyText);
    } else {
      const newlineIdx = buffer.indexOf(0x0a);
      if (newlineIdx === -1) {
        if (buffer.length > MAX_MESSAGE_BYTES) buffer = Buffer.alloc(0);
        return;
      }
      const line = buffer.slice(0, newlineIdx).toString("utf8").trim();
      buffer = buffer.slice(newlineIdx + 1);
      if (framingMode === "content-length") framingMode = "line";
      if (line.length > 0) dispatchJson(line);
    }
  }
}

process.stdin.on("data", (chunk) => {
  buffer = Buffer.concat([buffer, chunk]);
  processBuffer();
});

process.stdin.on("end", () => {
  const trailing = buffer.toString("utf8").trim();
  buffer = Buffer.alloc(0);
  if (trailing.length > 0) dispatchJson(trailing);
});

log(`bridge ready -> ${API_BASE}`);
