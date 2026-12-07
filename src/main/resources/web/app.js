/* ============================================================
   fop — Track 8 Student Budget & Expense Tracker
   Two-tab GUI logic (zero dependencies, vanilla JS)
   Thin client only: every computation lives in the Java backend.
   ============================================================ */
"use strict";

const API_BASE = ""; // same origin, served by the Java HttpServer

/* ---------------- tiny DOM helpers ---------------- */
const $ = (id) => document.getElementById(id);
const el = (tag, attrs, children) => {
  const n = document.createElement(tag);
  if (attrs) Object.entries(attrs).forEach(([k, v]) => n.setAttribute(k, v));
  if (children != null) n.textContent = children;
  return n;
};
const fmtRM = (n) => "RM " + Number(n).toLocaleString("en-MY", {
  minimumFractionDigits: 2, maximumFractionDigits: 2
});
const fmtTime = (value) => value ? new Date(value).toLocaleString("en-MY", {
  day: "2-digit", month: "short", hour: "2-digit", minute: "2-digit"
}) : "—";
const esc = (s) => String(s == null ? "" : s).replace(/[&<>"']/g,
  (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));

/* Inline SVG icons (consistent 14px stroke icons replace emoji glyphs, which
   render inconsistently across platforms). Decorative: hidden from a11y tree. */
const ICONS = {
  edit: '<svg viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="m4 16-1 5 5-1L20 8a2.8 2.8 0 0 0-4-4zM14 6l4 4"/></svg>',
  trash: '<svg viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M3 6h18M9 6V3h6v3M6 6l1 15h10l1-15M10 10v7m4-7v7"/></svg>',
  warn: '<svg viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M10.29 3.86L1.82 18a2 2 0 0 0 1.71 3h16.94a2 2 0 0 0 1.71-3L13.71 3.86a2 2 0 0 0-3.42 0z"/><line x1="12" y1="9" x2="12" y2="13"/><line x1="12" y1="17" x2="12.01" y2="17"/></svg>',
  bulb: '<svg viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M9 18h6"/><path d="M10 22h4"/><path d="M15.09 14c.18-.98.65-1.74 1.41-2.5A4.65 4.65 0 0 0 18 8 6 6 0 0 0 6 8c0 1 .23 2.23 1.5 3.5A4.65 4.65 0 0 1 8.91 14h6.18z"/></svg>',
  gear: '<svg viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><circle cx="12" cy="12" r="3"/><path d="M19.4 15a1.65 1.65 0 0 0 .33 1.82l.06.06a2 2 0 0 1-2.83 2.83l-.06-.06a1.65 1.65 0 0 0-1.82-.33 1.65 1.65 0 0 0-1 1.51V21a2 2 0 0 1-4 0v-.09A1.65 1.65 0 0 0 9 19.4a1.65 1.65 0 0 0-1.82.33l-.06.06a2 2 0 0 1-2.83-2.83l.06-.06a1.65 1.65 0 0 0 .33-1.82 1.65 1.65 0 0 0-1.51-1H3a2 2 0 0 1 0-4h.09A1.65 1.65 0 0 0 4.6 9a1.65 1.65 0 0 0-.33-1.82l-.06-.06a2 2 0 0 1 2.83-2.83l.06.06a1.65 1.65 0 0 0 1.82.33H9a1.65 1.65 0 0 0 1-1.51V3a2 2 0 0 1 4 0v.09a1.65 1.65 0 0 0 1 1.51 1.65 1.65 0 0 0 1.82-.33l.06-.06a2 2 0 0 1 2.83 2.83l-.06.06a1.65 1.65 0 0 0-.33 1.82V9a1.65 1.65 0 0 0 1.51 1H21a2 2 0 0 1 0 4h-.09a1.65 1.65 0 0 0-1.51 1z"/></svg>',
  brain: '<svg viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M12 5a3 3 0 1 0-5.997.125 4 4 0 0 0-2.526 5.77 4 4 0 0 0 .556 6.588A4 4 0 1 0 12 18Z"/><path d="M12 5a3 3 0 1 1 5.997.125 4 4 0 0 1 2.526 5.77 4 4 0 0 1-.556 6.588A4 4 0 1 1 12 18Z"/><path d="M12 5v13"/></svg>',
  moon: '<svg viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M21 12.79A9 9 0 1 1 11.21 3 7 7 0 0 0 21 12.79z"/></svg>',
  sun: '<svg viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><circle cx="12" cy="12" r="5"/><line x1="12" y1="1" x2="12" y2="3"/><line x1="12" y1="21" x2="12" y2="23"/><line x1="4.22" y1="4.22" x2="5.64" y2="5.64"/><line x1="18.36" y1="18.36" x2="19.78" y2="19.78"/><line x1="1" y1="12" x2="3" y2="12"/><line x1="21" y1="12" x2="23" y2="12"/><line x1="4.22" y1="19.78" x2="5.64" y2="18.36"/><line x1="18.36" y1="5.64" x2="19.78" y2="4.22"/></svg>'
};
const icon = (name) => ICONS[name] || "";

/* ---------------- theme (light/dark) ---------------- */
const THEME_KEY = "campus-theme";
const root = document.documentElement;

function applyTheme(theme) {
  root.setAttribute("data-theme", theme);
  const btn = $("btn-theme-toggle");
  if (btn) {
    btn.innerHTML = icon(theme === "dark" ? "sun" : "moon");
    btn.setAttribute("aria-label", theme === "dark" ? "Switch to light mode" : "Switch to dark mode");
    btn.title = btn.getAttribute("aria-label");
  }
}

function initTheme() {
  let saved = null;
  try { saved = localStorage.getItem(THEME_KEY); } catch (_) {}
  const prefersDark = window.matchMedia && window.matchMedia("(prefers-color-scheme: dark)").matches;
  applyTheme(saved === "dark" || saved === "light" ? saved : (prefersDark ? "dark" : "light"));
  const btn = $("btn-theme-toggle");
  if (btn) {
    btn.addEventListener("click", () => {
      const next = root.getAttribute("data-theme") === "dark" ? "light" : "dark";
      try { localStorage.setItem(THEME_KEY, next); } catch (_) {}
      applyTheme(next);
    });
  }
  if (window.matchMedia) {
    window.matchMedia("(prefers-color-scheme: dark)").addEventListener("change", (ev) => {
      let saved = null;
      try { saved = localStorage.getItem(THEME_KEY); } catch (_) {}
      if (!saved) applyTheme(ev.matches ? "dark" : "light");
    });
  }
}

/* ---------------- inline form validation ----------------
   Replaces the browser's native white validation bubbles with
   theme-aware messages under each field. */
function fieldMessage(field) {
  if (field.validity.valueMissing) return "This field is required.";
  if (field.validity.patternMismatch || field.validity.typeMismatch) {
    if (field.pattern === "\\d{4}-\\d{2}") return "Use the YYYY-MM format, e.g. 2026-12.";
    return "Please match the requested format.";
  }
  if (field.validity.rangeUnderflow || field.validity.stepMismatch || field.validity.badInput) {
    return "Enter a valid amount (minimum " + (field.min || "0") + ").";
  }
  return field.validationMessage;
}

function showFieldError(field) {
  clearFieldError(field);
  if (!field.parentElement) return;
  const msg = el("p", { class: "field-error", role: "alert" }, fieldMessage(field));
  field.setAttribute("aria-invalid", "true");
  field.parentElement.appendChild(msg);
}

function clearFieldError(field) {
  field.removeAttribute("aria-invalid");
  if (!field.parentElement) return;
  const existing = field.parentElement.querySelectorAll(".field-error");
  for (let i = 0; i < existing.length; i++) existing[i].remove();
}

function initInlineValidation() {
  document.addEventListener("invalid", (ev) => {
    const field = ev.target;
    if (!field.form) return;
    // stop the native white bubble
    ev.preventDefault();
    showFieldError(field);
  }, true);
  // clear the message as soon as the user edits the field
  document.addEventListener("input", (ev) => {
    const field = ev.target;
    if (field.form && field.parentElement) clearFieldError(field);
  });
  document.addEventListener("change", (ev) => {
    const field = ev.target;
    if (field.form && field.validity && field.validity.valid) clearFieldError(field);
  });
}
const currentMonthYM = () => {
  const d = new Date();
  return d.getFullYear() + "-" + String(d.getMonth() + 1).padStart(2, "0");
};
const prevMonthYM = () => {
  const d = new Date();
  d.setDate(1);
  d.setMonth(d.getMonth() - 1);
  return d.getFullYear() + "-" + String(d.getMonth() + 1).padStart(2, "0");
};

/* ---------------- markdown renderer (zero-dependency, safe) ----------------
   Supports: ## headings, **bold**, *italic*, `code`, ``` code blocks,
   - / 1. lists, > quotes, [links](url), tables, --- rules, line breaks.
   HTML is escaped FIRST, so AI output can never inject scripts. */
function renderMarkdown(src) {
  const lines = String(src == null ? "" : src).split(/\r?\n/);
  let html = "";
  let inCode = false, codeBuf = [];
  let listType = null, listBuf = [];
  let tableRows = [];

  const flushList = () => {
    if (listType) { html += `<${listType}>` + listBuf.join("") + `</${listType}>`; listType = null; listBuf = []; }
  };
  const flushTable = () => {
    if (tableRows.length) {
      const head = tableRows[0], body = tableRows.slice(2); // skip separator row
      html += "<table class='md-table'><thead><tr>" +
        head.map((c) => `<th>${c}</th>`).join("") + "</tr></thead><tbody>" +
        body.map((r) => "<tr>" + r.map((c) => `<td>${c}</td>`).join("") + "</tr>").join("") +
        "</tbody></table>";
      tableRows = [];
    }
  };

  // inline markdown on already-escaped text
  const inline = (text) => {
    let t = esc(text);
    t = t.replace(/`([^`\n]+)`/g, "<code>$1</code>");                          // `code`
    t = t.replace(/\*\*([^*\n]+)\*\*/g, "<strong>$1</strong>");                 // **bold**
    t = t.replace(/(^|[\s(])\*([^*\n]+)\*(?=[\s).,!?:;]|$)/g, "$1<em>$2</em>"); // *italic*
    t = t.replace(/\[([^\]]+)\]\((https?:\/\/[^)\s]+)\)/g,                      // [text](url)
      '<a href="$2" target="_blank" rel="noopener noreferrer">$1</a>');
    return t;
  };

  for (const raw of lines) {
    const line = raw.trimEnd();

    // fenced code blocks toggle
    const fence = line.match(/^```/);
    if (fence) {
      if (!inCode) { flushList(); flushTable(); inCode = true; codeBuf = []; }
      else { html += "<pre class='md-pre'><code>" + esc(codeBuf.join("\n")) + "</code></pre>"; inCode = false; }
      continue;
    }
    if (inCode) { codeBuf.push(raw); continue; }

    // table row
    if (/^\|.*\|$/.test(line.trim())) {
      const cells = line.trim().slice(1, -1).split("|").map((c) => inline(c.trim()));
      tableRows.push(cells);
      continue;
    }
    flushTable();

    if (!line.trim()) { flushList(); continue; }

    // headings
    const h = line.match(/^(#{1,4})\s+(.*)$/);
    if (h) { flushList(); const lvl = h[1].length + 1; html += `<h${lvl} class='md-h'>${inline(h[2])}</h${lvl}>`; continue; }

    // horizontal rule
    if (/^(---+|\*\*\*+|___+)\s*$/.test(line)) { flushList(); html += "<hr class='md-hr'>"; continue; }

    // blockquote
    const q = line.match(/^>\s?(.*)$/);
    if (q) { flushList(); html += `<blockquote class='md-quote'>${inline(q[1])}</blockquote>`; continue; }

    // lists
    const ul = line.match(/^[-*+]\s+(.*)$/);
    const ol = line.match(/^(\d+)[.)]\s+(.*)$/);
    if (ul || ol) {
      const type = ul ? "ul" : "ol";
      if (listType !== type) { flushList(); listType = type; }
      listBuf.push(`<li>${inline(ul ? ul[1] : ol[2])}</li>`);
      continue;
    }
    flushList();

    // paragraph line
    html += `<p>${inline(line)}</p>`;
  }
  if (inCode) html += "<pre class='md-pre'><code>" + esc(codeBuf.join("\n")) + "</code></pre>";
  flushList();
  flushTable();
  return html;
}

/* ---------------- API layer ---------------- */
async function api(method, path, body, extraHeaders) {
  const headers = {
    ...(extraHeaders || {}),
    ...(body ? { "Content-Type": "application/json" } : {}),
  };
  let res;
  try {
    res = await fetch(API_BASE + path, {
      method,
      headers: Object.keys(headers).length ? headers : undefined,
      body: body ? JSON.stringify(body) : undefined,
    });
  } catch (e) {
    showExceptionBanner("NetworkError", 0, "Cannot reach the Java backend at " + location.host + " — is the server running?");
    throw e;
  }
  const text = await res.text();
  let json = null;
  try { json = text ? JSON.parse(text) : null; } catch (_) { /* non-JSON body */ }
  if (!res.ok) {
    const err = json && json.error ? json : { error: "HTTP_" + res.status, message: text || res.statusText };
    showExceptionBanner(err.error, res.status, err.message || "");
    const ex = new Error(err.message || err.error);
    ex.payload = err; ex.status = res.status;
    throw ex;
  }
  return json;
}

/* ---------------- exception banner ---------------- */

function showExceptionBanner(className, status, message) {
  const banner = $("exception-banner");
  const code = className ? `<code>${esc(className)}</code>` : "";
  const st = status ? ` <code>HTTP ${status}</code>` : "";
  $("exception-banner-text").innerHTML = `${code}${st} — ${esc(message)}`;
  banner.classList.remove("hidden");

}
function hideExceptionBanner() { $("exception-banner").classList.add("hidden"); }
$("exception-banner-close").addEventListener("click", hideExceptionBanner);

/* ---------------- persistence status bar ---------------- */
async function refreshPersistence() {
  const bar = $("persistence-bar");
  const t = $("persistence-status-text");
  try {
    const s = await api("GET", "/api/system/persistence-status");
    const parts = Object.values(s.files || s).map((f) => {
      if (f && f.path) return `${f.path.split(/[\\/]/).pop()}: ${f.count} rec`;
      return "";
    }).filter(Boolean).join(" · ");
    t.textContent = `Files: ${parts || `${s.accounts} accounts · ${s.transactions} transactions · ${s.budgets} budgets`} · Saved ${fmtTime(s.lastSaveTime || s.lastSave)} · Loaded ${fmtTime(s.lastLoad)}`
      + (s.lastSaveError ? ` · lastSaveError: ${s.lastSaveError}` : "");
    t.title = t.textContent;
    bar.classList.toggle("err", !!s.lastSaveError);
    bar.classList.toggle("ok", !s.lastSaveError);
  } catch (e) {
    t.textContent = "Persistence: unavailable (backend offline?)";
    bar.classList.add("err");
  }
}
$("btn-reload-data").addEventListener("click", async () => {
  try {
    await api("POST", "/api/system/reload", {});
    hideExceptionBanner();
    await refreshAll();
  } catch (e) { /* banner already shown by api() */ }
});

/* ---------------- tabs ---------------- */
document.querySelectorAll(".tab-btn").forEach((btn) => {
  btn.addEventListener("click", () => selectTab(btn.dataset.tab));
  btn.addEventListener("keydown", (event) => {
    if (!["ArrowLeft", "ArrowRight", "Home", "End"].includes(event.key)) return;
    event.preventDefault();
    const name = event.key === "Home" ? "viz" : event.key === "End" ? "ai" : btn.dataset.tab === "ai" ? "viz" : "ai";
    selectTab(name);
    $("tab-btn-" + name).focus();
  });
});
function selectTab(name) {
  try { sessionStorage.setItem("campus-tab", name); } catch (_) {}
  document.querySelectorAll(".tab-btn").forEach((b) => {
    const on = b.dataset.tab === name;
    b.classList.toggle("active", on);
    b.setAttribute("aria-selected", on ? "true" : "false");
    b.tabIndex = on ? 0 : -1;
  });
  document.querySelectorAll(".tab-panel").forEach((p) => {
    p.classList.toggle("active", p.id === "tab-" + name);
    p.hidden = p.id !== "tab-" + name;
  });
}

/* ============================================================
   TAB 1 — AI Financial Harness
   ============================================================ */
const chatLog = $("chat-log");
const chatHistory = [];
const MAX_CHAT_HISTORY = 24;

function pushMsg(role, html, meta) {
  const wrap = el("div", { class: "chat-msg " + role });
  const body = el("div", { class: "msg-body" });
  body.innerHTML = html;
  wrap.appendChild(body);
  if (meta) {
    const m = el("div", { class: "msg-meta" });
    m.textContent = meta;
    wrap.appendChild(m);
  }
  chatLog.appendChild(wrap);
  chatLog.scrollTop = chatLog.scrollHeight;
  return wrap;
}

const CHAT_STORAGE_KEY = "campus-chat";

function saveChatHistory() {
  try {
    let items = chatHistory.slice();
    while (true) {
      try {
        if (items.length === 0) sessionStorage.removeItem(CHAT_STORAGE_KEY);
        else sessionStorage.setItem(CHAT_STORAGE_KEY, JSON.stringify(items));
        return;
      } catch (_) {
        if (items.length === 0) return;
        items = items.slice(2);
      }
    }
  } catch (_) {}
}

function restoreChatHistory() {
  let raw = null;
  try { raw = sessionStorage.getItem(CHAT_STORAGE_KEY); } catch (_) { return; }
  if (raw == null) return;
  let items = null;
  try {
    const parsed = JSON.parse(raw);
    if (Array.isArray(parsed) && parsed.every((m) => m && typeof m === "object" &&
        (m.role === "user" || m.role === "assistant") && typeof m.content === "string")) {
      items = parsed.slice(-MAX_CHAT_HISTORY);
    }
  } catch (_) {}
  if (!items) {
    try { sessionStorage.removeItem(CHAT_STORAGE_KEY); } catch (_) {}
    return;
  }
  for (const m of items) {
    chatHistory.push({ role: m.role, content: m.content });
    const wrap = pushMsg(m.role, m.role === "user" ? esc(m.content) : renderMarkdown(m.content));
    wrap.classList.add("restored");
  }
}

function setModeBadge(mode, live) {
  const badge = $("ai-mode-badge");
  // The backend's live mode string contains an internal acronym that must never reach the UI.
  const label = (mode || "unknown").replace(/\bRAG\b/gi, "Knowledge").trim() || "unknown";
  badge.textContent = "● " + label;
  const cls = live === true ? "mode-live" : live === false ? "mode-offline" : "mode-unknown";
  badge.className = "mode-badge " + cls;
}

const AI_SETUP_HINT = "To fix this, set <code>ILMU_API_KEY</code> to your ilmu.ai key in <code>.env</code> " +
  "(when running via Docker Compose) or in <code>config.txt</code> (when self-launching Java directly), then restart the server.";

function showAiErrorPanel(errName, message) {
  const body = $("ai-error-panel-body");
  const name = errName ? `<code class="ai-error-code">${esc(errName)}</code> ` : "";
  body.innerHTML =
    `<p class="ai-error-message">${name}${esc(message || "The AI service could not be reached.")}</p>` +
    `<p class="ai-error-hint">${AI_SETUP_HINT}</p>`;
  $("ai-error-panel").classList.remove("hidden");
}

function hideAiErrorPanel() {
  $("ai-error-panel").classList.add("hidden");
}

function renderCitations(citations) {
  const ul = $("knowledge-citations");
  ul.innerHTML = "";
  if (!citations || !citations.length) {
    ul.appendChild(el("li", { class: "citation-empty" }, "No citations yet — ask the AI a question."));
    return;
  }
  citations.forEach((c) => {
    const li = document.createElement("li");
    if (typeof c === "string") {
      if (c.includes("|")) {
        const parts = c.split("|");
        const src = parts[0] || "knowledge";
        const title = parts[1] || "";
        const url = parts.slice(2).join("|");
        li.innerHTML =
          `<span class="cite-src">${esc(src)}</span> — ` +
          `<span class="cite-title">${esc(title)}</span>` +
          (url ? ` <a href="${esc(url)}" target="_blank" rel="noopener">↗</a>` : "");
      } else {
        li.textContent = c;
      }
      ul.appendChild(li);
      return;
    }
    li.innerHTML =
      `<span class="cite-src">${esc(c.source || c.file || "knowledge")}</span> — ` +
      `<span class="cite-title">${esc(c.title || c.passage || "")}</span>` +
      (c.url ? ` <a href="${esc(c.url)}" target="_blank" rel="noopener">↗</a>` : "");
    ul.appendChild(li);
  });
}

function formatJsonMaybe(str) {
  if (!str) return "";
  try {
    return JSON.stringify(JSON.parse(str), null, 2);
  } catch (_) {
    return String(str);
  }
}

function renderInlineToolCalls(actions) {
  if (!actions || !actions.length) return "";
  const items = actions.map((a) => {
    const name = esc(a.tool || a.name || "tool");
    const status = a.status || (a.isError ? "error" : "done");
    const isRunning = status === "running";
    const isErr = status === "error" || !!a.isError;
    const statusCls = isRunning ? "running" : (isErr ? "err" : "ok");
    const dur = typeof a.durationMs === "number" && a.durationMs >= 0 ? ` · ${a.durationMs}ms` : "";
    const statusLabel = isRunning ? "⏳ Running…" : (isErr ? `✗ Error${dur}` : `✓ OK${dur}`);
    const argsText = formatJsonMaybe(a.args);
    const resText = a.result ? formatJsonMaybe(a.result) : "";
    const openAttr = isRunning ? " open" : "";
    return `<details class="tool-call-item ${statusCls}"${openAttr}>` +
      `<summary>` +
        `<span class="tool-call-name">${icon("gear")} ${esc(name)}</span>` +
        `<span class="tool-call-badge ${statusCls}">${statusLabel}</span>` +
      `</summary>` +
      `<div class="tool-call-body">` +
        (argsText ? `<div class="tool-call-sec"><strong>Args:</strong><pre>${esc(argsText)}</pre></div>` : "") +
        (resText ? `<div class="tool-call-sec"><strong>Result:</strong><pre>${esc(resText)}</pre></div>` : "") +
      `</div>` +
    `</details>`;
  }).join("");
  return `<div class="tool-calls-box"><div class="tool-calls-head">Tool Calls (${actions.length})</div>${items}</div>`;
}

function renderToolActions(actions) {
  const ul = $("mcp-activity");
  ul.innerHTML = "";
  if (!actions || !actions.length) {
    ul.appendChild(el("li", { class: "mcp-empty" }, "No tool calls for this turn."));
    return;
  }
  actions.forEach((a) => {
    const li = document.createElement("li");
    if (typeof a === "string") {
      li.textContent = a;
      ul.appendChild(li);
      return;
    }
    const name = esc(a.tool || a.name || "mcp_tool");
    const statusVal = a.status || (a.isError ? "error" : "done");
    const isRunning = statusVal === "running";
    const isErr = statusVal === "error" || !!a.isError;
    const dur = typeof a.durationMs === "number" && a.durationMs >= 0 ? ` (${a.durationMs}ms)` : "";
    const status = isRunning
      ? '<span class="mcp-run">⏳</span>'
      : (isErr ? '<span class="mcp-err">✗</span>' : '<span class="mcp-ok">✓</span>');
    const argsStr = a.args && a.args !== "{}" ? ` <span class="mcp-args">${esc(a.args)}</span>` : "";
    const resPreview = a.result ? `<div class="mcp-res">${esc(String(a.result).slice(0, 180))}${String(a.result).length > 180 ? "…" : ""}</div>` : "";
    li.innerHTML = `${status} <span class="mcp-tool">${name}</span><span class="mcp-dur">${dur}</span>${argsStr}${resPreview}`;
    ul.appendChild(li);
  });
}

async function sendChat(prompt) {
  const input = $("ai-chat-input");
  const send = $("ai-chat-send");
  const newChatBtn = $("btn-new-chat");
  if (send.disabled) return;
  input.value = "";
  send.disabled = true;
  if (newChatBtn) newChatBtn.disabled = true;
  pushMsg("user", esc(prompt));
  const think = pushMsg("assistant", '<span class="msg-think">Connecting to Pi agent…</span>');
  const msgBody = think.querySelector(".msg-body");

  const liveTools = [];
  let liveThinking = "";
  let liveText = "";
  let donePayload = null;
  let streamAiPanelShown = false;

  const upsertTool = (t, status) => {
    const idx = t.toolCallId ? liveTools.findIndex((x) => x.toolCallId === t.toolCallId) : -1;
    const entry = {
      toolCallId: t.toolCallId || ("call_" + liveTools.length),
      tool: t.tool || "tool",
      args: t.args || "{}",
      result: t.result || "",
      isError: !!t.isError,
      durationMs: typeof t.durationMs === "number" ? t.durationMs : -1,
      status
    };
    if (idx >= 0) {
      liveTools[idx] = { ...liveTools[idx], ...entry };
    } else {
      liveTools.push(entry);
    }
    renderToolActions(liveTools);
  };

  const renderLive = (streaming) => {
    let html = "";
    if (liveThinking) {
      html += `<details class="thinking-box"><summary>${icon("brain")} Thinking</summary><pre>${esc(liveThinking)}</pre></details>`;
    }
    if (liveTools.length) {
      html += renderInlineToolCalls(liveTools);
    }
    if (liveText) {
      html += renderMarkdown(liveText) + (streaming ? '<span class="stream-cursor">▍</span>' : "");
    } else if (streaming && !liveTools.length && !liveThinking) {
      html += '<span class="msg-think">Thinking… (streaming from Pi agent)</span>';
    } else if (streaming && liveTools.length) {
      html += '<span class="msg-think">Executing tools…</span>';
    }
    msgBody.innerHTML = html;
    chatLog.scrollTop = chatLog.scrollHeight;
  };

  try {
    renderToolActions([]);
    const res = await fetch(API_BASE + "/api/ai/chat/stream", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ prompt: prompt, history: chatHistory })
    });
    if (!res.ok) {
      const errText = await res.text();
      let errJson = null;
      try { errJson = errText ? JSON.parse(errText) : null; } catch (_) {}
      const err = errJson && errJson.error ? errJson : { error: "HTTP_" + res.status, message: errText || res.statusText };
      showExceptionBanner(err.error, res.status, err.message || "");
      showAiErrorPanel(err.error, err.message || "");
      const aiErr = new Error(err.message || err.error);
      aiErr.aiPanelShown = true;
      throw aiErr;
    }

    const reader = res.body.getReader();
    const decoder = new TextDecoder("utf-8");
    let buf = "";

    const handleSseBlock = (block) => {
      if (!block.trim()) return;
      let evType = "message";
      const dataLines = [];
      for (const line of block.split(/\r?\n/)) {
        if (line.startsWith("event:")) evType = line.slice(6).trim();
        else if (line.startsWith("data:")) dataLines.push(line.slice(5).trim());
      }
      if (!dataLines.length) return;
      let payload = null;
      try { payload = JSON.parse(dataLines.join("\n")); } catch (_) { return; }

      if (evType === "mode") {
        setModeBadge(payload.mode, /live/i.test(payload.mode || ""));
      } else if (evType === "error") {
        showExceptionBanner(payload.error, 503, payload.message || "AI service error.");
        showAiErrorPanel(payload.error, payload.message || "");
        streamAiPanelShown = true;
      } else if (evType === "thinking_delta") {
        liveThinking += payload.delta || "";
        renderLive(true);
      } else if (evType === "tool_start") {
        upsertTool(payload, "running");
        renderLive(true);
      } else if (evType === "tool_update") {
        upsertTool(payload, "running");
        renderLive(true);
      } else if (evType === "tool_end") {
        upsertTool(payload, payload.isError ? "error" : "done");
        renderLive(true);
      } else if (evType === "text_delta") {
        liveText += payload.delta || "";
        renderLive(true);
      } else if (evType === "text_break") {
        if (liveText && !liveText.endsWith("\n\n")) liveText += "\n\n";
      } else if (evType === "done") {
        donePayload = payload;
      }
    };

    while (true) {
      const { value, done } = await reader.read();
      if (done) break;
      buf += decoder.decode(value, { stream: true });
      let sep;
      while ((sep = buf.indexOf("\n\n")) !== -1) {
        const block = buf.slice(0, sep);
        buf = buf.slice(sep + 2);
        handleSseBlock(block);
      }
    }
    if (buf.trim()) handleSseBlock(buf);

    const r = donePayload || {};
    if (r.error) {
      // The backend emits a terminal "error" SSE frame with the full message before this;
      // only fall back to a generic notice when that frame never arrived.
      if (!streamAiPanelShown) {
        showExceptionBanner(r.error, 503, "The AI service returned an error for this request.");
        showAiErrorPanel(r.error, "The AI service returned an error for this request.");
      }
      msgBody.innerHTML = '<span class="msg-think">AI request failed — see the red panel above for setup instructions.</span>';
      return;
    }
    const live = /live/i.test(r.mode || "");
    if (r.mode) setModeBadge(r.mode, live);
    const finalTools = (r.toolActions && r.toolActions.length) ? r.toolActions : liveTools;
    const finalAnswer = (r.answer && (!liveText || !live)) ? r.answer : (liveText || r.answer || "(empty answer)");
    let finalHtml = "";
    if (liveThinking) {
      finalHtml += `<details class="thinking-box"><summary>${icon("brain")} Thinking</summary><pre>${esc(liveThinking)}</pre></details>`;
    }
    finalHtml += renderInlineToolCalls(finalTools) + renderMarkdown(finalAnswer) +
      (r.savingsTips && r.savingsTips.length
        ? '<p class="tips-head">' + icon("bulb") + ' <strong>Savings tips</strong></p>' +
          renderMarkdown(r.savingsTips.map((t) => "- " + t).join("\n"))
        : "");
    msgBody.innerHTML = finalHtml;
    if (r.meta) msgBody.appendChild(el("p", null, r.meta));
    renderCitations(r.citations);
    const sources = $("knowledge-citations").cloneNode(true);
    sources.removeAttribute("id");
    sources.setAttribute("aria-label", "Sources for this answer");
    think.appendChild(sources);
    renderToolActions(finalTools);
    hideExceptionBanner();
    hideAiErrorPanel();
    chatHistory.push({ role: "user", content: prompt });
    chatHistory.push({ role: "assistant", content: finalAnswer });
    while (chatHistory.length > MAX_CHAT_HISTORY) {
      chatHistory.shift();
    }
    saveChatHistory();
    await refreshAll();
  } catch (e) {
    if ((e && e.aiPanelShown) || streamAiPanelShown) {
      msgBody.innerHTML = '<span class="msg-think">AI request failed — see the red panel above for setup instructions.</span>';
    } else {
      msgBody.innerHTML = '<span class="msg-think">Request failed — see the error banner above.</span>';
    }
  } finally {
    send.disabled = false;
    if (newChatBtn) newChatBtn.disabled = false;
    input.focus();
  }
}

function newChat() {
  if ($("ai-chat-send").disabled) return;
  const chatLog = $("chat-log");
  Array.from(chatLog.children).forEach((child) => {
    if (!child.classList.contains("chat-welcome")) {
      child.remove();
    }
  });
  chatHistory.length = 0;
  saveChatHistory();
  renderCitations([]);
  const mcpList = $("mcp-activity");
  mcpList.innerHTML = "";
  mcpList.appendChild(el("li", { class: "mcp-empty" }, "No tool calls yet."));
  hideAiErrorPanel();
  const input = $("ai-chat-input");
  input.value = "";
  input.focus();
}

const btnNewChat = $("btn-new-chat");
if (btnNewChat) {
  btnNewChat.addEventListener("click", newChat);
}

$("ai-chat-form").addEventListener("submit", (ev) => {
  ev.preventDefault();
  const v = $("ai-chat-input").value.trim();
  if (v) sendChat(v);
});
document.querySelectorAll("#quick-chips .chip").forEach((c) => {
  c.addEventListener("click", () => sendChat(c.dataset.prompt));
});

/* ============================================================
   Proactive assistant — inbox, unread badge, what-if previews
   (thin client: all decisions and math live in the Java backend)
   ============================================================ */
let assistantFeedCache = [];

function updateUnreadBadge(unread) {
  const badge = $("assistant-unread-badge");
  badge.textContent = unread > 9 ? "9+" : String(unread);
  badge.classList.toggle("hidden", !unread);
  badge.setAttribute("aria-label", unread + " unread assistant messages");
}

function renderAssistantInbox(feed) {
  assistantFeedCache = feed.messages || [];
  const ul = $("assistant-inbox");
  ul.innerHTML = "";
  $("btn-mark-all-read").hidden = !(feed.unread > 0);
  if (!assistantFeedCache.length) {
    ul.appendChild(el("li", { class: "inbox-empty" }, "No notices yet — budget alerts and reviews appear here."));
    return;
  }
  assistantFeedCache.forEach((m) => {
    const li = document.createElement("li");
    li.className = "inbox-item " + (m.kind || "").toLowerCase() + (m.read ? "" : " unread");
    const head = el("div", { class: "inbox-item-head" });
    head.appendChild(el("span", { class: "inbox-kind kind-" + (m.kind || "").toLowerCase() }, inboxKindLabel(m.kind)));
    if (!m.read) head.appendChild(el("span", { class: "inbox-dot", "aria-hidden": "true" }, "●"));
    head.appendChild(el("span", { class: "inbox-title" }, m.title || ""));
    li.appendChild(head);
    const body = el("div", { class: "inbox-body" });
    body.textContent = m.body || "";
    li.appendChild(body);

    const actions = el("div", { class: "inbox-actions-row" });
    if (m.transactionId) {
      const view = el("button", { class: "btn btn-ghost btn-small" }, "View entry");
      view.addEventListener("click", () => revealTransaction(m.transactionId));
      actions.appendChild(view);
    }
    const d = m.data || {};
    if (d.category && d.limit && !d.over) {
      const whatIf = el("button", { class: "btn btn-ghost btn-small" }, "What if I spend more?");
      whatIf.addEventListener("click", () => openPreview(m));
      actions.appendChild(whatIf);
    }
    if (!m.read) {
      const read = el("button", { class: "btn btn-ghost btn-small" }, "Mark read");
      read.addEventListener("click", async () => {
        try { await api("POST", "/api/assistant/messages/" + encodeURIComponent(m.id) + "/read"); await refreshAssistant(); } catch (_) {}
      });
      actions.appendChild(read);
    }
    const dismiss = el("button", { class: "btn btn-ghost btn-small" }, "Dismiss");
    dismiss.addEventListener("click", async () => {
      try { await api("POST", "/api/assistant/messages/" + encodeURIComponent(m.id) + "/dismiss"); await refreshAssistant(); } catch (_) {}
    });
    actions.appendChild(dismiss);
    li.appendChild(actions);
    ul.appendChild(li);
  });
}

function inboxKindLabel(kind) {
  switch (kind) {
    case "BUDGET_ALERT": return "Budget";
    case "OVER_BUDGET": return "Over budget";
    case "UNUSUAL_EXPENSE": return "Unusual";
    case "WEEKLY_REVIEW": return "Weekly";
    case "MONTHLY_REVIEW": return "Monthly";
    default: return "Notice";
  }
}

async function refreshAssistant() {
  try {
    const feed = await api("GET", "/api/assistant/feed");
    if (feed.lastSaveError) showExceptionBanner("AssistantPersistenceError", 500, feed.lastSaveError);
    updateUnreadBadge(feed.unread || 0);
    renderAssistantInbox(feed);
    $("pref-weekly").checked = !!(feed.settings && feed.settings.weeklyReview);
    $("pref-monthly").checked = !!(feed.settings && feed.settings.monthlyReview);
  } catch (_) { /* backend offline; banner already shown */ }
}

/* Reviews settings (opt-in). Saving never calls the live model. */
$("btn-assistant-settings").addEventListener("click", () => {
  const form = $("assistant-settings-form");
  form.classList.toggle("hidden");
  if (!form.classList.contains("hidden")) $("pref-weekly").focus();
});
$("assistant-settings-form").addEventListener("submit", async (ev) => {
  ev.preventDefault();
  const hint = $("assistant-settings-hint");
  try {
    await api("PUT", "/api/assistant/settings", {
      weeklyReview: $("pref-weekly").checked, monthlyReview: $("pref-monthly").checked,
    });
    hint.textContent = "Saved. Reviews appear after each period closes.";
    await refreshAssistant();
  } catch (e) {
    hint.textContent = "Could not save preferences.";
  }
});

$("btn-mark-all-read").addEventListener("click", async () => {
  try { await api("POST", "/api/assistant/read-all"); await refreshAssistant(); } catch (_) {}
});

/* Jump to a transaction even when current filters hide it. */
async function revealTransaction(txId) {
  $("tx-filter-form").reset();
  try { const tx = await api("GET", "/api/transactions/" + encodeURIComponent(txId));
    $("ledger-month").value = (tx.date || "").slice(0, 7);
  } catch (_) { /* month select stays on current value */ }
  $("tx-filter-q").value = txId;
  txFilterState = { accountId: "", category: "", type: "", q: txId, sortBy: "date", order: "desc" };
  updateMonthHeading();
  selectTab("viz");
  await refreshAll();
  const row = document.querySelector('[data-transaction-id="' + CSS.escape(txId) + '"]');
  if (row) {
    row.classList.add("saved-row");
    row.scrollIntoView({ block: "center" });
    setTimeout(() => row.classList.remove("saved-row"), 4000);
  }
}

/* What-if preview dialog */
function openPreview(message) {
  const d = message.data || {};
  closePreview();
  const card = document.createElement("div");
  card.id = "preview-card";
  card.className = "preview-card";
  card.setAttribute("role", "dialog");
  card.setAttribute("aria-label", "Preview a hypothetical expense");
  const form = document.createElement("form");
  form.id = "preview-form";
  form.innerHTML =
    '<h3>Preview a purchase — ' + esc(d.category || "category") + '</h3>' +
    '<p class="form-hint">Hypothetical amount. This is a preview: nothing is recorded.</p>' +
    '<label>Amount RM <input name="amount" type="number" inputmode="decimal" step="0.01" min="0.01" required placeholder="15.00" autofocus></label>' +
    '<p id="preview-result" class="preview-result" role="status"></p>' +
    '<div class="form-actions">' +
    '<button type="submit" class="btn btn-small btn-primary">Preview</button>' +
    '<button type="button" class="btn btn-small btn-ghost" id="preview-close">Close</button></div>';
  form.addEventListener("submit", async (ev) => {
    ev.preventDefault();
    const amount = form.elements.amount.value;
    const result = $("preview-result");
    result.textContent = "Calculating…";
    try {
      const r = await api("POST", "/api/assistant/preview", { category: d.category, month: d.month, amount });
      result.textContent = r.message || "Computed.";
      result.classList.remove("preview-over");
      result.classList.toggle("preview-over", !!r.overBudget);
    } catch (e) {
      result.textContent = "Could not preview: " + (e.message || "error");
      result.classList.add("preview-over");
    }
  });
  card.appendChild(form);
  const inbox = $("assistant-inbox").closest(".assistant-inbox-card") || $("assistant-inbox");
  inbox.closest(".card").appendChild(card);
  $("preview-close").addEventListener("click", closePreview);
  card.scrollIntoView({ block: "center" });
  form.elements.amount.focus();
}
function closePreview() {
  const existing = $("preview-card");
  if (existing) existing.remove();
}
document.addEventListener("keydown", (ev) => {
  if (ev.key === "Escape") closePreview();
});

/* Compact notice next to the saved transaction (stays on the Ledger tab). */
async function pollForAssistantAlert(afterTxId) {
  try {
    const feed = await api("GET", "/api/assistant/feed");
    updateUnreadBadge(feed.unread || 0);
    renderAssistantInbox(feed);
    const match = (feed.messages || []).find((m) => m.transactionId === afterTxId && !m.dismissed);
    if (!match) return;
    const notice = $("assistant-notice");
    notice.innerHTML = "";
    notice.classList.remove("hidden");
    notice.appendChild(el("span", { class: "notice-icon" }, "🔔"));
    notice.appendChild(document.createTextNode(" " + (match.title || "Assistant alert") + " " + (match.data && match.data.daily ? "RM" + match.data.remaining + " left · RM" + match.data.daily + "/day " : "")));
    const open = el("button", { class: "btn btn-ghost btn-small" }, "Open");
    open.addEventListener("click", () => {
      selectTab("ai");
      const row = document.querySelector(".inbox-item");
      if (row) row.scrollIntoView({ block: "center" });
    });
    const dismiss = el("button", { class: "btn btn-ghost btn-small", "aria-label": "Dismiss notice" }, "Dismiss");
    dismiss.addEventListener("click", () => notice.classList.add("hidden"));
    notice.appendChild(open);
    notice.appendChild(dismiss);
    notice.setAttribute("aria-label", "Assistant alert: " + (match.title || ""));
  } catch (_) { /* feed poll failures stay silent; the banner handles outages */ }
}

/* ---------- SVG chart helpers ---------- */
const NS = "http://www.w3.org/2000/svg";
function svgNode(tag, attrs) {
  const n = document.createElementNS(NS, tag);
  Object.entries(attrs).forEach(([k, v]) => n.setAttribute(k, v));
  return n;
}
const cssVar = (name, fallback) => getComputedStyle(document.documentElement).getPropertyValue(name).trim() || fallback;
const PALETTE = ["#2e8b57", "#4a9dbf", "#d9a441", "#c26a5e", "#738dbd", "#5fae8f", "#d08a55", "#7ba05b"];
const INK = () => cssVar("--text", "#20251f");
const INK_DIM = () => cssVar("--text-dim", "#62685e");
const RULE = () => cssVar("--border", "#d7d4c8");
const CARD = () => cssVar("--bg-card", "#fffdf8");
const POS_INK = () => cssVar("--pos", "#2e8b57");
const NEG_INK = () => cssVar("--neg", "#a23228");

function clearSvg(svg) { while (svg.firstChild) svg.removeChild(svg.firstChild); }

/* Horizontal bar chart: category spending */
function drawCategoryChart(svg, categories) {
  clearSvg(svg);
  const W = 340, H = 220, L = 70, R = 90, T = 10, B = 8;
  const items = (categories || []).slice(0, 8);
  const max = Math.max(1, ...items.map((c) => +c.spent || 0));
  const rowH = items.length ? (H - T - B) / items.length : 20;
  const barMax = W - L - R;
  svg.appendChild(svgNode("text", { x: L, y: 14, fill: INK_DIM(), "font-size": "10", "font-family": "monospace" })).textContent = "spend RM";
  if (!items.length) {
    svg.appendChild(svgNode("text", { x: W / 2, y: H / 2, fill: INK_DIM(), "font-size": "12", "text-anchor": "middle" })).textContent = "No expense data";
    return;
  }
  items.forEach((c, i) => {
    const y = T + i * rowH;
    const w = Math.max(2, ((+c.spent || 0) / max) * barMax);
    svg.appendChild(svgNode("rect", { x: L, y: y + rowH * 0.18, width: w, height: rowH * 0.56, rx: 3, fill: PALETTE[i % PALETTE.length] }));
    const label = svgNode("text", { x: L - 6, y: y + rowH * 0.62, fill: INK(), "font-size": "10", "text-anchor": "end", "font-family": "monospace" });
    label.textContent = (c.category || "?").slice(0, 10);
    svg.appendChild(label);
    const val = svgNode("text", { x: L + w + 5, y: y + rowH * 0.62, fill: INK_DIM(), "font-size": "9.5", "font-family": "monospace" });
    val.textContent = fmtRM(+c.spent || 0);
    svg.appendChild(val);
  });
}

/* Grouped bar chart: monthly income vs expense */
function drawCashflowChart(svg, months) {
  clearSvg(svg);
  const W = 340, H = 220, L = 56, R = 10, T = 14, B = 26;
  const items = (months || []).slice(-6);
  const legend = $("chart-cashflow-legend");
  legend.replaceChildren(...items.map(m => el("li", null,
    m.month + " · Income " + fmtRM(m.income) + " · Expenses " + fmtRM(m.expense))));
  const max = Math.max(1, ...items.flatMap((m) => [+m.income || 0, +m.expense || 0]));
  const plotW = W - L - R, plotH = H - T - B;
  // gridlines
  for (let g = 0; g <= 4; g++) {
    const y = T + plotH - (g / 4) * plotH;
    svg.appendChild(svgNode("line", { x1: L, y1: y, x2: W - R, y2: y, stroke: RULE(), "stroke-width": "0.7" }));
    const t = svgNode("text", { x: L - 5, y: y + 3, fill: INK_DIM(), "font-size": "8.5", "text-anchor": "end", "font-family": "monospace" });
    t.textContent = Math.round((g / 4) * max);
    svg.appendChild(t);
  }
  if (!items.length) {
    svg.appendChild(svgNode("text", { x: W / 2, y: H / 2, fill: INK_DIM(), "font-size": "12", "text-anchor": "middle" })).textContent = "No monthly data";
    return;
  }
  const slot = plotW / items.length;
  items.forEach((m, i) => {
    const cx = L + slot * i + slot / 2;
    const bw = Math.min(16, slot * 0.32);
    const ih = ((+m.income || 0) / max) * plotH;
    const eh = ((+m.expense || 0) / max) * plotH;
    svg.appendChild(svgNode("rect", { x: cx - bw - 2, y: T + plotH - ih, width: bw, height: ih, rx: 2, fill: POS_INK() }));
    svg.appendChild(svgNode("rect", { x: cx + 2, y: T + plotH - eh, width: bw, height: eh, rx: 2, fill: NEG_INK() }));
    const lab = svgNode("text", { x: cx, y: H - 8, fill: INK_DIM(), "font-size": "9", "text-anchor": "middle", "font-family": "monospace" });
    lab.textContent = (m.month || "?").slice(2);
    svg.appendChild(lab);
  });
}

/* Donut chart: account distribution by polymorphic type */
function drawAccountDonut(svg, accounts, netWorth) {
  clearSvg(svg);
  $("chart-accounts-legend").innerHTML = "";
  const W = 340, H = 220, cx = W / 2 - 30, cy = H / 2, r = 78, inner = 46;
  const items = (accounts || []).filter((a) => (+a.balance || 0) > 0);
  const total = Number(netWorth);
  if (!total) {
    svg.appendChild(svgNode("text", { x: W / 2, y: H / 2, fill: INK_DIM(), "font-size": "12", "text-anchor": "middle" })).textContent = "No account balances";
    return;
  }
  let a0 = -Math.PI / 2;
  items.forEach((a, i) => {
    const frac = (+a.balance || 0) / total;
    const a1 = a0 + frac * Math.PI * 2;
    const large = a1 - a0 > Math.PI ? 1 : 0;
    const p = (ang, rad) => [cx + rad * Math.cos(ang), cy + rad * Math.sin(ang)];
    const [x0o, y0o] = p(a0, r), [x1o, y1o] = p(a1, r);
    const [x1i, y1i] = p(a1, inner), [x0i, y0i] = p(a0, inner);
    const d = `M ${x0o} ${y0o} A ${r} ${r} 0 ${large} 1 ${x1o} ${y1o} L ${x1i} ${y1i} A ${inner} ${inner} 0 ${large} 0 ${x0i} ${y0i} Z`;
    if (frac === 1) {
      svg.appendChild(svgNode("circle", { cx, cy, r: (r + inner) / 2, fill: "none", stroke: PALETTE[i % PALETTE.length], "stroke-width": r - inner }));
    } else {
      svg.appendChild(svgNode("path", { d, fill: PALETTE[i % PALETTE.length], stroke: CARD(), "stroke-width": "1.5" }));
    }
    a0 = a1;
  });
  const c1 = svgNode("text", { x: cx, y: cy - 2, fill: INK(), "font-size": "13", "font-weight": "bold", "text-anchor": "middle", "font-family": "monospace" });
  c1.textContent = fmtRM(total);
  svg.appendChild(c1);
  const c2 = svgNode("text", { x: cx, y: cy + 14, fill: INK_DIM(), "font-size": "9.5", "text-anchor": "middle" });
  c2.textContent = "By account type";
  svg.appendChild(c2);
  // side labels
  const legend = $("chart-accounts-legend");
  legend.innerHTML = "";
  items.forEach((a, i) => {
    const li = document.createElement("li");
    li.innerHTML = `<span class="sw" style="background:${PALETTE[i % PALETTE.length]}"></span>${esc(a.type || a.recordType || "ACCOUNT")} · ${a.count != null ? esc(a.count) + " acct · " : ""}${fmtRM(+a.balance || 0)}`;
    legend.appendChild(li);
  });
}

/* Budget progress bars show the server's burn rate and alert threshold. */
function drawGauges(container, budgets) {
  container.innerHTML = "";
  if (!budgets || !budgets.length) {
    container.appendChild(el("p", { class: "form-hint" }, "No budgets for this month. Add a category budget below."));
    return;
  }
  budgets.forEach((b) => {
    const state = b.overBudget ? "over" : b.burnRatePct >= b.alertThresholdPct ? "warn" : "";
    const item = el("section", { class: "budget-line " + state });
    item.innerHTML = '<h3>' + esc(b.category) + '</h3><p>' + fmtRM(b.spent) + ' of ' + fmtRM(b.monthlyLimit) + '</p>' +
      '<svg viewBox="0 0 300 14" role="img" aria-label="' + esc(b.category) + ': ' + esc(b.burnRatePct) + '% used, alert at ' + esc(b.alertThresholdPct) + '%">' +
      '<rect x="0" y="4" width="300" height="6" rx="3" fill="var(--border)"/>' +
      '<rect x="0" y="4" width="' + Math.max(0, Math.min(100, Number(b.burnRatePct))) * 3 + '" height="6" rx="3" class="budget-fill"/>' +
      '<line x1="' + Number(b.alertThresholdPct) * 3 + '" x2="' + Number(b.alertThresholdPct) * 3 + '" y1="0" y2="14" stroke="var(--text)"/></svg>' +
      '<p class="budget-state">' + esc(b.burnRatePct) + '% used · ' + (b.overBudget ? 'Over budget' : state ? 'Alert threshold reached' : 'Within budget') + '</p>' +
      '<p class="form-hint">Alert at ' + esc(b.alertThresholdPct) + '%</p>';
    container.appendChild(item);
  });
}

function svgNodeNSHelper(w, h) { return svgNode("svg", { viewBox: `0 0 ${w} ${h}` }); }

/* ---------- analytics refresh ---------- */
async function refreshAnalytics() {
  const month = $("ledger-month").value;
  try {
    const s = await api("GET", "/api/analytics/summary?month=" + encodeURIComponent(month));
    if (month !== $("ledger-month").value) return null;
    $("spending-error").classList.add("hidden");
    $("gauges").classList.remove("hidden");
    drawCategoryChart($("chart-category"), s.categorySpending);
    drawCashflowChart($("chart-cashflow"), s.monthlyCashflow || s.months);
    drawAccountDonut($("chart-accounts"), s.accountDistribution || s.accounts, s.netWorth);
    drawGauges($("gauges"), s.budgetBurnRates || s.budgets);
    // stat cards
    const cur = (s.monthlyCashflow || s.months || []).find((m) => m.month === month) || {};
    $("stat-net-worth").textContent = fmtRM(s.netWorth != null ? s.netWorth : (s.totalBalance != null ? s.totalBalance : 0));
    $("stat-income").textContent = fmtRM(cur.income || 0);
    $("stat-expense").textContent = fmtRM(cur.expense || 0);
    const anoms = s.anomalies || s.flaggedAnomalies || [];
    $("stat-anomalies").textContent = anoms.length;
    // category legend
    const legend = $("chart-category-legend");
    legend.innerHTML = "";
    (s.categorySpending || []).slice(0, 8).forEach((c, i) => {
      const li = document.createElement("li");
      li.innerHTML = `<span class="sw" style="background:${PALETTE[i % PALETTE.length]}"></span>${esc(c.category)} — ${fmtRM(c.spent)}`;
      legend.appendChild(li);
    });
    // anomaly badges: mark flagged rows in the tx table
    window.__flaggedTxIds = new Set(anoms.map((a) => a.transactionId || a.id).filter(Boolean));
    return s;
  } catch (e) {
    if (month !== $("ledger-month").value) return null;
    $("spending-error").classList.remove("hidden");
    $("gauges").classList.add("hidden");
    $("stat-net-worth").textContent = "Unavailable";
    $("stat-income").textContent = "Unavailable";
    $("stat-expense").textContent = "Unavailable";
    $("stat-anomalies").textContent = "—";
    ["chart-category", "chart-cashflow", "chart-accounts"].forEach(id => clearSvg($(id)));
    $("chart-category-legend").innerHTML = "";
    $("chart-cashflow-legend").innerHTML = "";
    $("chart-accounts-legend").innerHTML = "";
    return null;
  }
}

/* ---------- accounts CRUD ---------- */
let accountsCache = [];
async function refreshAccounts() {
  try {
    accountsCache = await api("GET", "/api/accounts");
    renderAccountsTable();
    syncAccountSelects();
  } catch (e) { /* banner shown */ }
}

function renderAccountsTable() {
  const tb = $("accounts-tbody");
  tb.innerHTML = "";
  $("first-account").classList.toggle("hidden", accountsCache.length > 0);
  $("btn-add-expense").disabled = !accountsCache.length;
  $("btn-add-tx").disabled = !accountsCache.length;
  if (!accountsCache.length) {
    tb.appendChild(el("tr", null, "")).appendChild(el("td", { colspan: "5", class: "empty-cell" }, "No accounts — add one."));
    return;
  }
  accountsCache.forEach((a) => {
    const tr = document.createElement("tr");
    const del = el("button", { class: "btn-danger-ghost", title: "DELETE /api/accounts/" + a.id }, "Delete");
    del.addEventListener("click", async () => {
      if (!confirm(`Delete account ${a.id} (${a.name})?`)) return;
      try { await api("DELETE", "/api/accounts/" + encodeURIComponent(a.id)); await refreshAll(); } catch (e) {}
    });
    tr.innerHTML =
      `<td class="amt">${esc(a.id)}</td>` +
      `<td><span class="type-pill type-${esc(a.type || a.recordType || "")}">${esc(a.type || a.recordType || "")}</span></td>` +
      `<td>${esc(a.name)}</td>` +
      `<td class="amt">${fmtRM(a.balance)}</td>` +
      `<td></td>`;
    tr.lastElementChild.appendChild(del);
    tb.appendChild(tr);
  });
}

function syncAccountSelects() {
  const opts = accountsCache.map((a) => `<option value="${esc(a.id)}">${esc(a.id)} — ${esc(a.name)}</option>`).join("");
  const accountChoice = $("tx-form-account").value;
  const secondaryChoice = $("tx-form-secondary").value;
  $("tx-form-account").innerHTML = (accountsCache.length === 1 ? "" : '<option value="">Choose an account</option>') + opts;
  if (accountsCache.some(a => a.id === accountChoice)) $("tx-form-account").value = accountChoice;
  $("tx-form-secondary").innerHTML = '<option value="">—</option>' + opts;
  $("tx-form-secondary").value = secondaryChoice;
  // filter select keeps current choice
  const fs = $("tx-filter-account");
  const cur = fs.value;
  fs.innerHTML = `<option value="">All</option>` + opts;
  fs.value = cur;
  document.querySelectorAll("select.account-select").forEach((sel) => {
    const prev = sel.value;
    sel.innerHTML = opts || `<option value="">(no accounts)</option>`;
    if (prev && accountsCache.some((a) => a.id === prev)) sel.value = prev;
  });
}

function bindCrudForm(formId, titleId, openBtnId, cancelBtnId, submitFn) {
  const form = $(formId);
  $(openBtnId).addEventListener("click", () => {
    form.classList.remove("hidden");
    form.dataset.mode = "create";
    $(titleId).textContent = $(titleId).textContent.replace(/^Edit .*/, (m) => m.replace(/^Edit/, "Add"));
    form.reset();
    const d = form.querySelector('input[name="date"]');
    if (d && !d.value) d.value = localToday();
  });
  $(cancelBtnId).addEventListener("click", () => form.classList.add("hidden"));
  form.addEventListener("submit", async (ev) => {
    ev.preventDefault();
    const data = Object.fromEntries(new FormData(form).entries());
    data.allowOverBudget = form.elements.allowOverBudget != null && form.elements.allowOverBudget.checked;
    try {
      await submitFn(data);
      form.classList.add("hidden");
      hideExceptionBanner();
      await refreshAll();
    } catch (e) { /* banner already shown by api() */ }
  });
}

bindCrudForm("account-form", "account-form-title", "btn-add-account", "account-form-cancel",
  (d) => api("POST", "/api/accounts", {
    id: d.id, type: d.type, name: d.name,
    balance: d.balance, extraField: d.extra || "",
  }));

/* budgets: create via POST, edit via PUT /api/budgets/{id} */
(function () {
  const form = $("budget-form");
  $("btn-add-budget").addEventListener("click", () => {
    openBudgetCreate();
    form.classList.remove("hidden");
    form.reset();
    form.elements.month.value = $("ledger-month").value;
  });
  $("budget-form-cancel").addEventListener("click", () => form.classList.add("hidden"));
  form.addEventListener("submit", async (ev) => {
    ev.preventDefault();
    const data = Object.fromEntries(new FormData(form).entries());
    const isEdit = form.dataset.mode === "edit" && !!form.dataset.editId;
    try {
      if (isEdit) {
        await api("PUT", "/api/budgets/" + encodeURIComponent(form.dataset.editId), {
          category: data.category, monthlyLimit: data.monthlyLimit,
          alertThresholdPct: data.alertThresholdPct, month: data.month,
        });
      } else {
        await api("POST", "/api/budgets", {
          id: data.id, category: data.category,
          monthlyLimit: data.monthlyLimit, alertThresholdPct: data.alertThresholdPct, month: data.month,
        });
      }
      form.classList.add("hidden");
      form.reset();
      openBudgetCreate(); // restore defaults for the next open
      hideExceptionBanner();
      await refreshAll();
    } catch (e) { /* banner already shown by api() */ }
  });
})();

/* tx form: show secondary account select only for TRANSFER */
$("tx-form-type").addEventListener("change", () => {
  const isTransfer = $("tx-form-type").value === "TRANSFER";
  $("tx-form-secondary-wrap").classList.toggle("hidden", !isTransfer);
  $("tx-form-secondary").required = isTransfer;
});

const receipt = $("receipt");
const receiptForm = $("tx-form");
let receiptOpener = null;
let savingExpense = false;
let savedTransaction = null;
let highlightedSavedId = null;
function localToday() {
  const now = new Date();
  return now.getFullYear() + "-" + String(now.getMonth() + 1).padStart(2,"0") + "-" + String(now.getDate()).padStart(2,"0");
}
function openReceipt(event, advanced = false) {
  receiptOpener = event.currentTarget;
  receiptForm.reset();
  receiptForm.elements.id.value = "T-" + crypto.randomUUID();
  receiptForm.elements.date.value = localToday();
  $("receipt-error").textContent = "";
  receiptForm.querySelectorAll("[aria-invalid]").forEach(n => n.removeAttribute("aria-invalid"));
  $("transaction-options").open = advanced;
  $("transaction-options").hidden = !advanced;
  $("tx-form-secondary-wrap").classList.add("hidden");
  $("tx-form-secondary").required = false;
  updateReceiptType();
  receipt.prepend($("exception-banner"));
  receipt.showModal();
  $("receipt-amount").focus();
}
function updateReceiptType() {
  const label = receiptForm.elements.type.value.toLowerCase();
  $("tx-form-title").textContent = "Add " + label;
  $("save-expense").textContent = "Save " + label;
}
$("tx-form-type").addEventListener("change", updateReceiptType);
$("btn-add-expense").addEventListener("click", openReceipt);
$("btn-add-tx").addEventListener("click", event => openReceipt(event, true));
function closeReceipt() { if (!savingExpense) receipt.close(); }
$("tx-form-cancel").addEventListener("click", closeReceipt);
$("receipt-cancel").addEventListener("click", closeReceipt);
receipt.addEventListener("cancel", event => { if (savingExpense) event.preventDefault(); });
receipt.addEventListener("close", () => {
  document.body.prepend($("exception-banner"));
  if (receiptOpener) receiptOpener.focus();
});
receiptForm.addEventListener("submit", async event => {
  event.preventDefault();
  if (savingExpense) return;
  savingExpense = true;
  $("save-expense").disabled = true;
  $("tx-form-cancel").disabled = true;
  $("receipt-cancel").disabled = true;
  receiptForm.setAttribute("aria-busy", "true");
  $("receipt-error").textContent = "";
  receiptForm.querySelectorAll("[aria-invalid]").forEach(n => n.removeAttribute("aria-invalid"));
  const data = Object.fromEntries(new FormData(receiptForm).entries());
  try {
    const result = await api("POST", "/api/transactions", {
      ...data, targetAccountId: data.secondaryAccountId || null,
      allowOverBudget: receiptForm.elements.allowOverBudget.checked
    });
    savedTransaction = result;
    receipt.close();
    hideExceptionBanner();
    $("assistant-notice").classList.add("hidden");
    $("save-feedback").classList.remove("hidden");
    $("save-feedback").textContent = "Saved " + (result.description || "transaction") + ".";
    await refreshAll();
    // The Java backend records any alert during the same POST; poll the feed for the
    // compact notice + unread badge while keeping the student on the Ledger tab.
    await pollForAssistantAlert(result.id);
  } catch (error) {
    const balanceError = error.payload && error.payload.error === "InsufficientBalanceException";
    $("receipt-error").textContent = (error.payload ? error.payload.error + " · HTTP " + error.status + ": " : "") + error.message +
      (balanceError ? " Check the amount and paid-from account." : "");
    receiptForm.elements.amount.setAttribute("aria-invalid", "true");
    if (balanceError) receiptForm.elements.accountId.setAttribute("aria-invalid", "true");
    receiptForm.elements.amount.focus();
  } finally {
    savingExpense = false;
    $("save-expense").disabled = false;
    $("tx-form-cancel").disabled = false;
    $("receipt-cancel").disabled = false;
    receiptForm.removeAttribute("aria-busy");
  }
});

/* ---------- budgets table ---------- */
let budgetsCache = [];
async function refreshBudgets() {
  try {
    budgetsCache = await api("GET", "/api/budgets");
    renderBudgetsTable();
  } catch (e) {}
}
function renderBudgetsTable() {
  const tb = $("budgets-tbody");
  tb.innerHTML = "";
  if (!budgetsCache.length) {
    tb.appendChild(el("tr")).appendChild(el("td", { colspan: "6", class: "empty-cell" }, "No budgets — add one."));
    return;
  }
  budgetsCache.forEach((b) => {
    const tr = document.createElement("tr");
    const actions = el("td", null, "");
    const group = el("div", { class: "budget-row-actions", role: "group", "aria-label": b.category + " budget actions" });
    const edit = el("button", { type: "button" }, "Edit");
    edit.insertAdjacentHTML("afterbegin", icon("edit"));
    edit.addEventListener("click", () => openBudgetEdit(b));
    const del = el("button", { type: "button", class: "budget-delete" }, "Delete");
    del.insertAdjacentHTML("afterbegin", icon("trash"));
    del.addEventListener("click", async () => {
      if (!confirm(`Delete budget ${b.id} (${b.category})?`)) return;
      try { await api("DELETE", "/api/budgets/" + encodeURIComponent(b.id)); await refreshAll(); } catch (e) {}
    });
    group.append(edit, del);
    actions.appendChild(group);
    tr.innerHTML =
      `<td class="amt">${esc(b.id)}</td>` +
      `<td>${esc(b.category)}</td>` +
      `<td class="amt">${fmtRM(b.monthlyLimit ?? b.limit)}</td>` +
      `<td class="amt">${esc(b.alertThresholdPct ?? "—")}${b.alertThresholdPct != null ? "%" : ""}</td>` +
      `<td class="amt">${esc(b.month || "—")}</td>` +
      `<td></td>`;
    tr.replaceChild(actions, tr.lastElementChild);
    tb.appendChild(tr);
  });
}

function openBudgetEdit(b) {
  const form = $("budget-form");
  form.classList.remove("hidden");
  form.dataset.mode = "edit";
  form.dataset.editId = b.id;
  $("budget-form-title").textContent = "Edit Budget " + b.id;
  const idInput = form.elements.id;
  idInput.value = b.id;
  idInput.disabled = true; // ID is the key — it cannot change on PUT
  form.elements.category.value = b.category || "";
  form.elements.monthlyLimit.value = b.monthlyLimit ?? b.limit ?? "";
  form.elements.alertThresholdPct.value = b.alertThresholdPct ?? "";
  form.elements.month.value = b.month || "";
}

function openBudgetCreate() {
  const form = $("budget-form");
  form.dataset.mode = "create";
  form.dataset.editId = "";
  $("budget-form-title").textContent = "Add Budget";
  form.elements.id.disabled = false;
}

/* ---------- transactions table (server-side filter/sort) ---------- */
let txFilterState = { accountId: "", category: "", type: "", q: "", sortBy: "date", order: "desc" };

async function refreshTransactions() {
  const qs = new URLSearchParams({month: $("ledger-month").value});
  Object.entries(txFilterState).forEach(([k, v]) => { if (v) qs.set(k, v); });
  try {
    const list = await api("GET", "/api/transactions?" + qs.toString());
    renderTransactionsTable(Array.isArray(list) ? list : (list.transactions || []));
  } catch (e) {}
}

function renderTransactionsTable(txs) {
  const tb = $("transactions-tbody");
  tb.innerHTML = "";
  if (!txs.length) {
    const cell = el("td", {colspan:"3", class:"empty-cell"}, accountsCache.length ? "No entries match this view. " : "Add an account to start. ");
    if (accountsCache.length) {
      const button = el("button", {class:"btn btn-ghost btn-small"}, "Record your first expense");
      button.addEventListener("click", openReceipt);
      cell.appendChild(button);
    }
    tb.appendChild(el("tr")).appendChild(cell);
  }
  txs.forEach(t => {
    const tr = el("tr", {"data-transaction-id":t.id});
    const type = t.type || "";
    const sign = type === "INCOME" ? "+" : type === "EXPENSE" ? "−" : "";
    tr.innerHTML = '<td class="tx-date">' + esc(t.date) + '</td><td><div class="entry-summary">' + esc(t.description || t.category || type) +
      ((t.flagged || window.__flaggedTxIds?.has(t.id)) ? '<span class="badge-flag">Unusual expense</span>' : '') + '</div><details class="entry-detail"><summary>Transaction details</summary><p>' +
      esc(t.accountId) + (t.targetAccountId ? ' → ' + esc(t.targetAccountId) : '') + ' · ' + esc(t.category) + ' · ' + esc(type) + '</p><p>Reference: ' + esc(t.id) + '</p></details></td>' +
      '<td class="tx-amount">' + sign + fmtRM(t.amount) + '</td>';
    const del = el("button", {class:"btn-danger-ghost", "aria-label":"Delete " + (t.description || t.id)}, "Delete");
    del.addEventListener("click", async () => {
      if (!confirm("Delete transaction " + t.id + "? Its effect on balances will be reversed.")) return;
      try { await api("DELETE", "/api/transactions/" + encodeURIComponent(t.id)); await refreshAll(); } catch (_) {}
    });
    tr.querySelector("details").appendChild(del);
    if (savedTransaction && t.id === savedTransaction.id && highlightedSavedId !== t.id) {
      highlightedSavedId = t.id;
      tr.classList.add("saved-row");
      setTimeout(() => tr.classList.remove("saved-row"), 4000);
    }
    tb.appendChild(tr);
  });
  if (savedTransaction) {
    const feedback = $("save-feedback");
    feedback.classList.remove("hidden");
    feedback.textContent = "Saved " + (savedTransaction.description || "transaction") + ".";
    if (!txs.some(t => t.id === savedTransaction.id)) {
      feedback.appendChild(document.createTextNode(" Your current filters hide it. "));
      const button = el("button", {class:"btn btn-ghost btn-small"}, "View transaction");
      button.addEventListener("click", async () => {
        $("tx-filter-form").reset();
        $("ledger-month").value = savedTransaction.date.slice(0,7);
        $("tx-filter-q").value = savedTransaction.id;
        txFilterState = {accountId:"", category:"", type:"", q:savedTransaction.id, sortBy:"date", order:"desc"};
        updateMonthHeading();
        await refreshAll();
        tb.scrollIntoView({block:"center"});
      });
      feedback.appendChild(button);
    }
  }
}

$("tx-filter-form").addEventListener("submit", async (ev) => {
  ev.preventDefault();
  txFilterState = {
    accountId: $("tx-filter-account").value,
    category: $("tx-filter-category").value,
    type: $("tx-filter-type").value,
    q: $("tx-filter-q").value.trim(),
    sortBy: $("tx-sort-by").value,
    order: $("tx-order").value,
  };
  await refreshTransactions();
});

/* keep the category filter in sync with budget categories */
function syncCategoryFilter() {
  const fs = $("tx-filter-category");
  const cur = fs.value;
  const cats = [...new Set(budgetsCache.map((b) => b.category).filter(Boolean))];
  fs.innerHTML = `<option value="">All</option>` + cats.map((c) => `<option>${esc(c)}</option>`).join("");
  fs.value = cur;
}

/* ---------- banking: payees, loans, cash, bills, DuitNow, officer, statements ---------- */
let payeesCache = [];
let loansCache = [];
const KNOWN_LOAN_STATUSES = new Set(["PENDING", "ACTIVE", "REJECTED", "PAID"]);

function readOfficerToken() {
  const token = $("officer-token").value.trim();
  if (!token) {
    showExceptionBanner("OfficerTokenMissing", 0, "Enter the bank officer token first.");
    return null;
  }
  if (/[^\x20-\x7E]/.test(token)) {
    showExceptionBanner("OfficerTokenInvalid", 0, "Officer token contains invalid characters.");
    return null;
  }
  return token;
}

async function refreshPayees() {
  try {
    const list = await api("GET", "/api/payees");
    payeesCache = Array.isArray(list) ? list : [];
    renderPayeesTable();
    syncPayeeSelect();
  } catch (e) {}
}

function renderPayeesTable() {
  const tb = $("payees-tbody");
  tb.innerHTML = "";
  if (!payeesCache.length) {
    tb.appendChild(el("tr")).appendChild(el("td", { colspan: "6", class: "empty-cell" }, "No payees yet."));
    return;
  }
  payeesCache.forEach((p) => {
    const tr = document.createElement("tr");
    const del = el("button", { class: "btn-danger-ghost", type: "button", title: "DELETE /api/payees/" + p.id }, "Delete");
    del.addEventListener("click", async () => {
      if (!confirm(`Delete payee ${p.id} (${p.name})?`)) return;
      del.disabled = true;
      try {
        await api("DELETE", "/api/payees/" + encodeURIComponent(p.id));
        hideExceptionBanner();
        await refreshAll();
      } catch (e) {} finally {
        del.disabled = false;
      }
    });
    tr.innerHTML =
      `<td class="amt payee-id-cell" title="${esc(p.id)}">${esc(p.id)}</td>` +
      `<td>${esc(p.name)}</td>` +
      `<td class="amt">${esc(p.proxyType)}</td>` +
      `<td class="amt">${esc(p.proxyValue)}</td>` +
      `<td>${esc(p.bankName)}</td>` +
      `<td></td>`;
    tr.lastElementChild.appendChild(del);
    tb.appendChild(tr);
  });
}

function syncPayeeSelect() {
  const sel = $("duitnow-payee");
  const prev = sel.value;
  if (!payeesCache.length) {
    sel.innerHTML = `<option value="">(no payees)</option>`;
    return;
  }
  sel.innerHTML = payeesCache
    .map((p) => `<option value="${esc(p.id)}">${esc(p.id)} — ${esc(p.name)} (${esc(p.proxyType)}: ${esc(p.proxyValue)})</option>`)
    .join("");
  if (prev && payeesCache.some((p) => p.id === prev)) sel.value = prev;
}

async function refreshLoans() {
  try {
    const list = await api("GET", "/api/loans");
    loansCache = Array.isArray(list) ? list : [];
    renderLoansTable();
  } catch (e) {}
}

function renderLoansTable() {
  const tb = $("loans-tbody");
  tb.innerHTML = "";
  if (!loansCache.length) {
    tb.appendChild(el("tr")).appendChild(el("td", { colspan: "11", class: "empty-cell" }, "No loans yet."));
    return;
  }
  loansCache.forEach((l) => {
    const tr = document.createElement("tr");
    const statusHtml = KNOWN_LOAN_STATUSES.has(l.status)
      ? `<span class="type-pill status-${esc(l.status)}">${esc(l.status)}</span>`
      : esc(l.status || "");
    const startText = l.startDate != null && l.startDate !== "" ? esc(l.startDate) : "—";
    tr.innerHTML =
      `<td class="amt">${esc(l.id)}</td>` +
      `<td class="amt">${esc(l.accountId)}</td>` +
      `<td>${esc(l.loanType)}</td>` +
      `<td class="amt">${fmtRM(l.principal)}</td>` +
      `<td class="amt">${esc(l.annualRatePct)}%</td>` +
      `<td class="amt">${esc(l.termMonths)}</td>` +
      `<td class="amt">${fmtRM(l.monthlyInstalment)}</td>` +
      `<td class="amt">${fmtRM(l.outstanding)}</td>` +
      `<td>${statusHtml}</td>` +
      `<td class="amt">${startText}</td>` +
      `<td></td>`;

    const actionsTd = tr.lastElementChild;
    if (l.status === "ACTIVE") {
      const wrap = el("div", { class: "row-actions" });
      const payBtn = el("button", { class: "btn btn-small btn-primary", type: "button" }, "Pay");
      payBtn.addEventListener("click", async () => {
        const amt = prompt(`Amount to pay (RM) for loan ${l.id}:`, l.monthlyInstalment || "");
        if (amt == null) return;
        payBtn.disabled = true;
        try {
          await api("POST", "/api/loans/" + encodeURIComponent(l.id) + "/pay", { amount: amt.trim() });
          hideExceptionBanner();
          await refreshAll();
        } catch (e) {} finally {
          payBtn.disabled = false;
        }
      });
      wrap.appendChild(payBtn);
      actionsTd.appendChild(wrap);
    } else if (l.status === "PENDING") {
      const wrap = el("div", { class: "row-actions" });
      const approveBtn = el("button", { class: "btn btn-small btn-primary", type: "button" }, "Approve");
      const rejectBtn = el("button", { class: "btn-danger-ghost", type: "button" }, "Reject");
      const runDecision = async (action) => {
        const token = readOfficerToken();
        if (!token) return;
        approveBtn.disabled = true;
        rejectBtn.disabled = true;
        try {
          await api(
            "POST",
            "/api/loans/" + encodeURIComponent(l.id) + "/" + action,
            {},
            { Authorization: "Bearer " + token }
          );
          hideExceptionBanner();
          await refreshAll();
        } catch (e) {} finally {
          approveBtn.disabled = false;
          rejectBtn.disabled = false;
        }
      };
      approveBtn.addEventListener("click", () => runDecision("approve"));
      rejectBtn.addEventListener("click", () => runDecision("reject"));
      wrap.appendChild(approveBtn);
      wrap.appendChild(rejectBtn);
      actionsTd.appendChild(wrap);
    }
    tb.appendChild(tr);
  });
}

function resetFormKeepSelects(form) {
  const saved = Array.from(form.querySelectorAll("select")).map((s) => [s, s.value]);
  form.reset();
  saved.forEach(([s, val]) => {
    if (Array.from(s.options).some((o) => o.value === val)) s.value = val;
  });
}

function bindBankForm(formId, submitFn, opts = {}) {
  const form = $(formId);
  const shouldReset = opts.reset !== false;
  form.addEventListener("submit", async (ev) => {
    ev.preventDefault();
    const data = Object.fromEntries(new FormData(form).entries());
    data.allowOverBudget = form.elements.allowOverBudget != null && form.elements.allowOverBudget.checked;
    const submitBtn = form.querySelector('button[type="submit"]');
    if (submitBtn) submitBtn.disabled = true;
    try {
      const ok = await submitFn(data, form);
      if (ok === false) return;
      if (shouldReset) resetFormKeepSelects(form);
      hideExceptionBanner();
      await refreshAll();
    } catch (e) { /* banner already shown by api() */ } finally {
      if (submitBtn) submitBtn.disabled = false;
    }
  });
}

(function initDefaultMonths() {
  const im = $("interest-form").elements.month;
  im.defaultValue = prevMonthYM();
  im.value = im.defaultValue;
  const sm = $("statement-form").elements.month;
  sm.defaultValue = currentMonthYM();
  sm.value = sm.defaultValue;
})();

bindBankForm("cash-form", async (d) => {
  const body = {
    amount: d.amount,
    allowOverBudget: !!d.allowOverBudget,
  };
  if (d.description && d.description.trim()) body.description = d.description.trim();
  await api(
    "POST",
    "/api/accounts/" + encodeURIComponent(d.accountId || "") + "/" + encodeURIComponent(d.action || ""),
    body
  );
});

bindBankForm("bill-form", async (d) => {
  await api("POST", "/api/payments/bill", {
    accountId: d.accountId || "",
    biller: d.biller,
    billAccountNo: (d.billAccountNo || "").trim(),
    amount: d.amount,
    allowOverBudget: !!d.allowOverBudget,
  });
});

bindBankForm("payee-form", async (d) => {
  const body = {
    name: (d.name || "").trim(),
    proxyType: d.proxyType,
    proxyValue: (d.proxyValue || "").trim(),
    bankName: (d.bankName || "").trim(),
  };
  if (d.id && d.id.trim()) body.id = d.id.trim();
  await api("POST", "/api/payees", body);
});

bindBankForm("duitnow-form", async (d) => {
  const body = {
    payeeId: d.payeeId || "",
    accountId: d.accountId || "",
    amount: d.amount,
    allowOverBudget: !!d.allowOverBudget,
  };
  if (d.description && d.description.trim()) body.description = d.description.trim();
  await api("POST", "/api/payments/duitnow", body);
});

bindBankForm("loan-form", async (d) => {
  await api("POST", "/api/loans", {
    accountId: d.accountId || "",
    loanType: d.loanType,
    principal: d.principal,
    termMonths: d.termMonths,
  });
});

bindBankForm("interest-form", async (d) => {
  const box = $("interest-result");
  const token = readOfficerToken();
  if (!token) {
    box.innerHTML = "";
    return false;
  }
  try {
    const res = await api(
      "POST",
      "/api/interest",
      { month: (d.month || "").trim() },
      { Authorization: "Bearer " + token }
    );
    const extra = Number(res && res.credited) === 0
      ? " Nothing new to credit (already credited or no savings balance)."
      : "";
    box.innerHTML = `Credited ${esc(res && res.credited)} account(s) for ${esc(res && res.month)}.${extra}`;
  } catch (e) {
    box.innerHTML = "";
    throw e;
  }
});

function renderStatementResult(s) {
  const box = $("statement-result");
  const txs = Array.isArray(s.transactions) ? s.transactions : [];
  const rows = txs.length
    ? txs.map((t) =>
        `<tr>` +
          `<td class="amt">${esc(t.date || "")}</td>` +
          `<td><span class="type-pill type-${esc(t.type || "")}">${esc(t.type || "")}</span></td>` +
          `<td class="amt">${fmtRM(t.amount)}</td>` +
          `<td>${esc(t.description || "")}</td>` +
        `</tr>`
      ).join("")
    : `<tr><td colspan="4" class="empty-cell">No transactions for ${esc(s.month || "")}.</td></tr>`;
  box.innerHTML =
    `<p class="form-hint">Statement for <code>${esc(s.accountId)}</code> · ${esc(s.month)} (${esc(s.count)} transactions)</p>` +
    `<div class="statement-totals">` +
      `<div><span>Opening</span><strong>${fmtRM(s.openingBalance)}</strong></div>` +
      `<div><span>Total in</span><strong>${fmtRM(s.totalIn)}</strong></div>` +
      `<div><span>Total out</span><strong>${fmtRM(s.totalOut)}</strong></div>` +
      `<div><span>Closing</span><strong>${fmtRM(s.closingBalance)}</strong></div>` +
    `</div>` +
    `<div class="table-wrap">` +
      `<table class="data-table">` +
        `<thead><tr><th>Date</th><th>Type</th><th>Amount RM</th><th>Description</th></tr></thead>` +
        `<tbody>${rows}</tbody>` +
      `</table>` +
    `</div>` +
    `<p class="form-hint">Saved to <code>${esc(s.reportFile || "")}</code></p>`;
}

bindBankForm("statement-form", async (d) => {
  try {
    const s = await api(
      "GET",
      "/api/accounts/" + encodeURIComponent(d.accountId || "") + "/statement?month=" + encodeURIComponent((d.month || "").trim())
    );
    renderStatementResult(s);
  } catch (e) {
    $("statement-result").innerHTML = "";
    throw e;
  }
}, { reset: false });

/* ============================================================
   Boot & auto-refresh
   ============================================================ */
async function refreshAll() {
  await Promise.allSettled([refreshAccounts(), refreshBudgets(), refreshPayees(), refreshLoans(), refreshAnalytics(), refreshPersistence(), refreshAssistant()]);
  syncCategoryFilter();
  await refreshTransactions();
}

async function boot() {
  initTheme();
  initInlineValidation();
  restoreChatHistory();
  $("ledger-month").value = localToday().slice(0,7);
  updateMonthHeading();
  let initialTab = "viz";
  try { initialTab = sessionStorage.getItem("campus-tab") === "ai" ? "ai" : "viz"; } catch (_) {}
  selectTab(initialTab);
  await refreshAll();
  // Read configuration without triggering an AI action.
  try {
    const r = await api("GET", "/api/health");
    if (r.apiKeyConfigured) {
      setModeBadge("Live configured · ILMU", null);
      hideAiErrorPanel();
    } else {
      setModeBadge("API key missing", false);
      showAiErrorPanel("AIServiceException", "ILMU_API_KEY is not configured — the AI assistant cannot answer questions.");
    }
  } catch (e) {
    setModeBadge("backend unreachable", false);
  }
}

function updateMonthHeading() {
  const value = $("ledger-month").value;
  if (!value) return;
  $("month-title").textContent = new Date(value + "-01T12:00:00").toLocaleDateString("en-MY", {month:"long", year:"numeric"});
}
$("ledger-month").addEventListener("change", () => {
  if (!$("ledger-month").value) return;
  updateMonthHeading();
  $("stat-expense").textContent = "Loading…";
  refreshAll();
});
$("retry-spending").addEventListener("click", refreshAnalytics);
$("banking-task").addEventListener("change", event => {
  for (const panel of document.querySelectorAll("[data-banking-task]")) {
    panel.hidden = panel.dataset.bankingTask !== event.target.value;
  }
});

/* ---------- TAB 3: personas + director mode ---------- */

let personaActive = null;
let directorPlaying = false;

async function refreshPersonas() {
  try {
    const data = await api("GET", "/api/system/personas");
    if (personaActive !== data.active) {
      lastSeenDirectorTxId = null;
      lastDirectorTriggersKey = null;
    }
    personaActive = data.active;
    renderPersonaChip(data);
    renderPersonaCards(data);
    $("director-card").hidden = !data.active;
    if (data.active) refreshDirector();
  } catch (e) { /* banner already shown by api() */ }
}

function renderPersonaChip(data) {
  const chip = $("persona-chip");
  const note = $("persona-active-note");
  const active = data.active;
  chip.classList.toggle("hidden", !active);
  note.classList.toggle("hidden", !active);
  if (!active) return;
  const persona = (data.personas || []).find(p => p.id === active);
  const label = persona ? persona.name : active;
  const chipText = `Demo: ${label} — your data is safe`;
  $("persona-chip-text").textContent = chipText;
  $("persona-chip-text").title = chipText;
  $("persona-active-text").textContent = `Demo persona active: ${label}. Your own ledger is untouched and can be restored any time.`;
}

function renderPersonaCards(data) {
  const grid = $("persona-grid");
  grid.textContent = "";
  for (const p of data.personas || []) {
    const card = document.createElement("div");
    card.className = "persona-card" + (p.id === data.active ? " persona-card-active" : "");
    const title = document.createElement("h4");
    title.textContent = p.name;
    const desc = document.createElement("p");
    desc.className = "persona-desc";
    desc.textContent = p.description;
    const stats = document.createElement("p");
    stats.className = "persona-stats";
    stats.textContent = `${p.accounts} accounts · ${p.transactions} transactions · ${p.budgets} budgets`
      + (p.loans ? ` · ${p.loans} loans` : "") + (p.payees ? ` · ${p.payees} payees` : "");
    const actions = document.createElement("div");
    actions.className = "form-actions";
    const loadBtn = document.createElement("button");
    loadBtn.type = "button";
    loadBtn.className = "btn btn-primary";
    loadBtn.textContent = p.id === data.active ? "Reload demo" : "Load demo";
    loadBtn.addEventListener("click", () => activatePersona(p));
    const resetBtn = document.createElement("button");
    resetBtn.type = "button";
    resetBtn.className = "btn btn-ghost";
    resetBtn.textContent = "Reset demo";
    resetBtn.title = "Rebuild this demo from its factory template";
    resetBtn.addEventListener("click", () => resetPersona(p));
    actions.append(loadBtn, resetBtn);
    card.append(title, desc, stats, actions);
    grid.append(card);
  }
}

async function activatePersona(p) {
  if (!confirm(`Switch to the ${p.name} demo ledger? Your own data is kept safe and untouched.`)) return;
  try {
    await api("POST", "/api/system/personas", {action: "activate", persona: p.id, confirm: true});
    hideExceptionBanner();
    await refreshAll();
    await refreshPersonas();
  } catch (e) { /* banner already shown by api() */ }
}

async function resetPersona(p) {
  if (!confirm(`Reset the ${p.name} demo to its original state? Changes made inside this demo will be discarded.`)) return;
  try {
    await api("POST", "/api/system/personas", {action: "reset", persona: p.id, confirm: true});
    hideExceptionBanner();
    await refreshAll();
    await refreshPersonas();
  } catch (e) { /* banner already shown by api() */ }
}

async function restoreOwnData() {
  try {
    await api("POST", "/api/system/personas", {action: "restore", confirm: true});
    hideExceptionBanner();
    $("director-card").hidden = true;
    await refreshAll();
    await refreshPersonas();
  } catch (e) { /* banner already shown by api() */ }
}

$("btn-persona-restore").addEventListener("click", restoreOwnData);
$("btn-chip-restore").addEventListener("click", restoreOwnData);
$("btn-persona-reset-active").addEventListener("click", () => {
  if (!personaActive) return;
  const p = {id: personaActive, name: personaActive};
  resetPersona(p);
});

/* ---------- director mode: trigger console + event log + approval gate ---------- */

let lastDirectorTriggersKey = null;

function renderDirectorTriggers(events) {
  if (!Array.isArray(events) || !events.length) return; // old server or no data yet: render nothing
  const key = events.map((e) => e.id).join(",");
  if (key === lastDirectorTriggersKey) return; // avoid button flicker on the 5 s poll
  const wrap = $("director-triggers");
  wrap.textContent = "";
  for (const ev of events) {
    const marker = ev.needsApproval ? "⚠️ " : (ev.budgetBuster ? "🚫 " : "");
    const btn = document.createElement("button");
    btn.type = "button";
    btn.className = "btn btn-ghost director-trigger";
    btn.textContent = marker + (ev.label || ev.id);
    btn.title = ev.label || ev.id;
    btn.addEventListener("click", () => directorAction({action: "trigger", event: ev.id}));
    wrap.append(btn);
  }
  lastDirectorTriggersKey = key;
}

async function refreshDirector() {
  try {
    const s = await api("GET", "/api/system/personas/director");
    if (!s.active) { $("director-card").hidden = true; return; }
    $("director-card").hidden = false;
    directorPlaying = !!s.autoplay;
    $("chk-director-autoplay").checked = directorPlaying;
    $("chk-director-random").checked = !!s.randomize;
    renderDirectorLog(s.log || []);
    renderDirectorPending(s.pending);
    // Refresh the Ledger/visualizer tab while autoplay records new transactions.
    const entries = s.log || [];
    let newestTxId = null;
    for (let i = entries.length - 1; i >= 0; i--) {
      if (entries[i] && entries[i].txId) { newestTxId = entries[i].txId; break; }
    }
    if (newestTxId !== null) {
      if (lastSeenDirectorTxId !== null && newestTxId !== lastSeenDirectorTxId) {
        refreshAll().catch(() => {});
      }
      lastSeenDirectorTxId = newestTxId;
    }
    if (s.nextEvent) {
      $("btn-director-next").textContent = `Next event: ${s.nextEvent.label} ${s.nextEvent.about}`;
    } else {
      $("btn-director-next").textContent = "Next event";
    }
    renderDirectorTriggers(s.events);
    // Rebuild the chip text from scratch each poll so the playing indicator never stacks.
    const chipLabel = $("persona-chip-text").textContent.split(" · Director:")[0];
    const fullChip = directorPlaying ? chipLabel + " · Director: playing" : chipLabel;
    $("persona-chip-text").textContent = fullChip;
    $("persona-chip-text").title = fullChip;
  } catch (e) { /* banner already shown by api() */ }
}

const DIRECTOR_KIND_BADGES = {
  event: "·",
  recorded: "Recorded",
  pending: "Pending",
  approved: "Approved",
  rejected: "Rejected",
  director: ""
};

let lastLogLength = 0;
let freshTxId = null;
let lastSeenDirectorTxId = null;

function renderDirectorLog(entries) {
  const log = $("director-log");
  log.textContent = "";
  if (!entries.length) {
    const hint = document.createElement("p");
    hint.className = "form-hint";
    hint.textContent = "No events yet. Trigger an event or enable autoplay to start the simulation.";
    log.append(hint);
    lastLogLength = 0;
    lastSeenDirectorTxId = null;
    return;
  }
  for (const entry of entries) {
    const p = document.createElement("p");
    const badge = DIRECTOR_KIND_BADGES[entry.kind] !== undefined ? DIRECTOR_KIND_BADGES[entry.kind] : "";
    p.className = "director-log-entry director-log-" + (entry.kind || "event");
    if (badge && entry.kind !== "event") {
      const b = document.createElement("span");
      b.className = "director-badge director-badge-" + entry.kind;
      b.textContent = badge;
      p.append(b);
    }
    p.append(entry.text || "");
    if (entry.balanceBefore && entry.balanceAfter) {
      const chip = document.createElement("span");
      chip.className = "director-balance";
      chip.textContent = ` RM ${entry.balanceBefore} → RM ${entry.balanceAfter}`;
      p.append(chip);
    }
    // Fresh entries flash so the user can spot what just changed.
    if (entries.length > lastLogLength || (freshTxId && entry.txId === freshTxId)) {
      p.classList.add("director-fresh");
    }
    // Recorded entries deep-link to the matching transaction row in the Ledger tab.
    if (entry.txId) {
      p.classList.add("director-log-clickable");
      p.title = "View this transaction in the Ledger tab";
      p.tabIndex = 0;
      const jump = () => jumpToTransaction(entry.txId).catch(() => {});
      p.addEventListener("click", jump);
      p.addEventListener("keydown", (e) => { if (e.key === "Enter" || e.key === " ") { e.preventDefault(); jump(); } });
    }
    log.append(p);
  }
  lastLogLength = entries.length;
  freshTxId = null;
  log.scrollTop = log.scrollHeight;
}

/** Deep-link: reuse the app's own transaction reveal; a 404 means the entry belongs to another persona. */
async function jumpToTransaction(txId) {
  if (typeof revealTransaction !== "function") { selectTab("viz"); return; }
  try {
    await api("GET", "/api/transactions/" + encodeURIComponent(txId));
  } catch (e) {
    if (e.status !== 404) throw e; // real failure: let the normal error banner speak
    // A 404 means the transaction lives in a different demo persona's directory.
    hideExceptionBanner();
    const log = $("director-log");
    const note = document.createElement("p");
    note.className = "form-hint";
    note.textContent = "That transaction belongs to another persona's demo. Switch back to that persona to view it.";
    log.prepend(note);
    setTimeout(() => note.remove(), 6000);
    return;
  }
  await revealTransaction(txId);
}

function renderDirectorPending(pending) {
  const box = $("director-pending");
  box.classList.toggle("hidden", !pending);
  if (pending) {
    $("director-pending-text").textContent = `${pending.label} · RM${pending.amount} — not recorded yet`;
  }
}

async function directorAction(body) {
  try {
    await api("POST", "/api/system/personas/director", body);
    hideExceptionBanner();
    await refreshAll();
    await refreshDirector();
  } catch (e) { /* banner already shown by api() */ }
}

$("btn-director-next").addEventListener("click", () => directorAction({action: "next"}));
$("chk-director-autoplay").addEventListener("change", event => {
  directorAction({action: "autoplay", on: event.target.checked});
});
$("chk-director-random").addEventListener("change", event => {
  directorAction({action: "randomize", on: event.target.checked});
});
$("btn-director-approve").addEventListener("click", async () => {
  try {
    await api("POST", "/api/system/personas/director/approve", {});
    hideExceptionBanner();
    await refreshAll();
    await refreshDirector();
  } catch (e) { /* banner already shown by api() */ }
});
$("btn-director-reject").addEventListener("click", async () => {
  try {
    await api("POST", "/api/system/personas/director/reject", {});
    hideExceptionBanner();
    await refreshDirector();
  } catch (e) { /* banner already shown by api() */ }
});

setInterval(() => { if (personaActive) refreshDirector(); }, 5000);
refreshPersonas();

$("btn-first-account").addEventListener("click", () => {
  $("btn-add-account").click();
  $("account-form").scrollIntoView({block:"center"});
  $("account-form").elements.id.focus();
});
$("btn-budget-shortcut").addEventListener("click", () => {
  $("budget-management-title").focus();
  $("budget-management-title").scrollIntoView({block:"center"});
});
boot();
setInterval(refreshAnalytics, 30000); // auto-refresh Tab 2 charts
setInterval(refreshPersistence, 30000);
