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
async function api(method, path, body, extraHeaders, options) {
  const quiet = !!(options && options.quiet);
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
    if (!quiet) showExceptionBanner("NetworkError", 0, "Cannot reach the Java backend at " + location.host + " - is the server running?");
    throw e;
  }
  const text = await res.text();
  let json = null;
  try { json = text ? JSON.parse(text) : null; } catch (_) { /* non-JSON body */ }
  if (!res.ok) {
    const err = json && json.error ? json : { error: "HTTP_" + res.status, message: text || res.statusText };
    if (!quiet) showExceptionBanner(err.error, res.status, err.message || "");
    const ex = new Error(err.message || err.error);
    ex.payload = err; ex.status = res.status;
    throw ex;
  }
  return json;
}

/* ---------------- exception banner ---------------- */

function showExceptionBanner(className, status, message) {
  const banner = $("exception-banner");
  const details = $("exception-banner-details");
  const diagnostics = [className, status ? "HTTP " + status : ""].filter(Boolean).join(" · ");
  $("exception-banner-title").textContent = className === "NetworkError"
    ? "Can’t connect to the ledger" : "Couldn’t complete the request";
  $("exception-banner-text").textContent = message || "Try again.";
  $("exception-banner-diagnostics").textContent = diagnostics;
  details.open = false;
  details.hidden = !diagnostics;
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
const workspaceTabs = Array.from(document.querySelectorAll(".tab-btn"));
workspaceTabs.forEach((btn, index) => {
  btn.addEventListener("click", () => selectTab(btn.dataset.tab));
  btn.addEventListener("keydown", (event) => {
    if (!["ArrowLeft", "ArrowRight", "Home", "End"].includes(event.key)) return;
    event.preventDefault();
    const last = workspaceTabs.length - 1;
    let next = index;
    if (event.key === "Home") next = 0;
    else if (event.key === "End") next = last;
    else if (event.key === "ArrowLeft") next = index === 0 ? last : index - 1;
    else next = index === last ? 0 : index + 1;
    selectTab(workspaceTabs[next].dataset.tab);
    workspaceTabs[next].focus();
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
let selectedBudgetContext = null;
let backendCurrentMonth = "";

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
        const title = parts.slice(1, -1).join("|") || parts[1] || "";
        const url = parts[parts.length - 1] || "";
        li.innerHTML =
          `<span class="cite-src">${esc(src)}</span> — ` +
          `<span class="cite-title">${esc(title)}</span>` +
          (/^https?:\/\//i.test(url) ? ` <a href="${esc(url)}" target="_blank" rel="noopener">↗</a>` : "");
      } else {
        li.textContent = c;
      }
      ul.appendChild(li);
      return;
    }
    const [source, title, url] = [c.source || c.file, c.title || c.passage, c.url];
    if (title) {
      li.append(el("span", { class: "cite-src" }, source || "Knowledge"), " — ");
      li.append(/^https?:\/\//i.test(url || "")
        ? el("a", { href: url, target: "_blank", rel: "noopener noreferrer" }, title)
        : el("span", { class: "cite-title" }, title));
    } else {
      li.textContent = source || "Knowledge";
    }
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
    return `<details class="tool-call-item ${statusCls}">` +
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
  return items;
}

function renderChatActivity(actions, thinking) {
  if (!actions.length && !thinking) return "";
  const calls = actions.length === 1 ? "1 MCP call" : actions.length + " MCP calls";
  const running = actions.some(action => action.status === "running");
  const failed = actions.filter(action => action.isError).length;
  const elapsed = actions.reduce((total, action) => total + Math.max(0, action.durationMs || 0), 0);
  let summary = "Thinking";
  if (actions.length) {
    summary = calls + (running ? " · running" : failed ? " · " + failed + " failed" : "");
    if (!running && elapsed) summary += " · " + elapsed + " ms";
  }
  return `<details class="chat-activity"><summary>${esc(summary)}</summary>` +
    (thinking ? `<details class="thinking-box"><summary>Thinking</summary><pre>${esc(thinking)}</pre></details>` : "") +
    renderInlineToolCalls(actions) + "</details>";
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

async function sendChat(prompt, budgetContext) {
  if (budgetContext !== undefined) selectedBudgetContext = budgetContext;
  updateSelectedBudgetContext();
  const turnBudgetContext = selectedBudgetContext ? { ...selectedBudgetContext } : null;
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

  const renderLive = () => {
    const activityOpen = msgBody.querySelector(".chat-activity")?.open;
    const answer = liveText ? renderMarkdown(liveText) + '<span class="stream-cursor" aria-hidden="true">▍</span>'
      : '<span class="msg-think">Preparing your answer…</span>';
    msgBody.innerHTML = answer + renderChatActivity(liveTools, liveThinking);
    if (activityOpen) {
      const activity = msgBody.querySelector(".chat-activity");
      if (activity) activity.open = true;
    }
    chatLog.scrollTop = chatLog.scrollHeight;
  };

  try {
    renderToolActions([]);
    const res = await fetch(API_BASE + "/api/ai/chat/stream", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        prompt: prompt,
        history: chatHistory,
        ...(turnBudgetContext ? {
          budgetId: turnBudgetContext.id,
          budgetMonth: turnBudgetContext.month
        } : {})
      })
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
        renderLive();
      } else if (evType === "tool_start") {
        upsertTool(payload, "running");
        renderLive();
      } else if (evType === "tool_update") {
        upsertTool(payload, "running");
        renderLive();
      } else if (evType === "tool_end") {
        upsertTool(payload, payload.isError ? "error" : "done");
        renderLive();
      } else if (evType === "text_delta") {
        liveText += payload.delta || "";
        renderLive();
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
      chatHistory.push({ role: "user", content: prompt });
      chatHistory.push({ role: "assistant", content: "(the assistant could not answer — the AI service returned an error)" });
      while (chatHistory.length > MAX_CHAT_HISTORY) {
        chatHistory.shift();
      }
      saveChatHistory();
      return;
    }
    const live = /live/i.test(r.mode || "");
    if (r.mode && r.mode !== "Ledger budget preview") setModeBadge(r.mode, live);
    const finalTools = (r.toolActions && r.toolActions.length) ? r.toolActions : liveTools;
    const finalAnswer = (r.answer && (!liveText || !live)) ? r.answer : (liveText || r.answer || "(empty answer)");
    msgBody.innerHTML = renderMarkdown(finalAnswer) +
      (r.savingsTips && r.savingsTips.length
        ? '<p class="tips-head">' + icon("bulb") + ' <strong>Savings tips</strong></p>' +
          renderMarkdown(r.savingsTips.map((t) => "- " + t).join("\n"))
        : "") + renderChatActivity(finalTools, liveThinking);
    if (r.meta) msgBody.appendChild(el("p", null, r.meta));
    if (r.proposal) think.appendChild(proposalButton(r.proposal));
    renderCitations(r.citations);
    if (r.citations?.length) {
      const sources = $("knowledge-citations").cloneNode(true);
      sources.removeAttribute("id");
      sources.setAttribute("aria-label", "Sources for this answer");
      think.appendChild(sources);
    }
    renderCopilot(finalAnswer, r.citations, r.proposal);
    renderToolActions(finalTools);
    if (turnBudgetContext) {
      const reviewButton = el("button", { type: "button", class: "btn btn-ghost btn-small assistant-budget-review" }, "Review budget");
      reviewButton.addEventListener("click", () => reviewBudgetContext(turnBudgetContext));
      think.appendChild(reviewButton);
    }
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
  c.addEventListener("click", () => {
    if (c.dataset.prompt) sendChat(c.dataset.prompt);
  });
});
$("chip-review-feed").addEventListener("click", openReviewedFeed);
$("chip-review-budget").addEventListener("click", reviewSelectedBudget);
$("chip-suggest-budget").addEventListener("click", () => sendChat("Suggest a budget based on my spending this month.", null));
$("clear-budget-context").addEventListener("click", () => {
  selectedBudgetContext = null;
  updateSelectedBudgetContext();
});

function updateSelectedBudgetContext() {
  const container = $("selected-budget-context");
  if (!selectedBudgetContext) {
    container.classList.add("hidden");
    $("selected-budget-label").textContent = "";
    return;
  }
  $("selected-budget-label").textContent =
    "Budget context · " + selectedBudgetContext.category + " · " + selectedBudgetContext.month;
  container.classList.remove("hidden");
}

async function reviewSelectedBudget() {
  if (!selectedBudgetContext) {
    const current = budgetsCache.filter((b) => b.month === backendCurrentMonth);
    if (current.length === 1) {
      selectedBudgetContext = { id: current[0].id, category: current[0].category, month: current[0].month };
      updateSelectedBudgetContext();
    } else {
      pushMsg("assistant", "<p>Choose a budget from the Ledger's <strong>Ask about</strong> action, then select <strong>Review budget</strong> here. The editor will open with the current Java ledger figures for you to review and save.</p>");
      selectTab("viz");
      $("budget-management-title").scrollIntoView({block:"center"});
      return;
    }
  }
  await reviewBudgetContext({ ...selectedBudgetContext });
}

async function reviewBudgetContext(context) {
  try {
    const review = await api("GET", "/api/budgets/" + encodeURIComponent(context.id)
      + "/review?month=" + encodeURIComponent(context.month));
    openBudgetEdit(review, review);
    selectTab("viz");
    $("budget-form").scrollIntoView({block:"center"});
    $("budget-form").elements.monthlyLimit.focus();
  } catch (_) { /* api() shows the precise backend error */ }
}

/* Reviewed simulated feed: the browser edits only categories; Java owns fixtures and import rules. */
const reviewedFeedDialog = $("reviewed-feed-dialog");
let reviewedFeedPreview = null;
let reviewedFeedOpener = null;
let reviewedFeedBusy = false;
let reviewedFeedRequest = 0;

function setReviewedFeedError(message) {
  $("reviewed-feed-error").textContent = message || "";
}

function populateReviewedFeedAccounts() {
  const select = $("reviewed-feed-account");
  const eligible = accountsCache.filter((a) => (a.type || a.recordType) !== "STABLECOIN");
  select.innerHTML = "";
  if (!eligible.length) {
    select.appendChild(el("option", { value: "" }, "No savings or e-wallet accounts"));
    select.disabled = true;
    return false;
  }
  select.disabled = false;
  eligible.forEach((account) => {
    const option = el("option", { value: account.id }, account.name + " · " + (account.type || account.recordType));
    select.appendChild(option);
  });
  const preferred = eligible.find((a) => (a.type || a.recordType) === "STUDENT_EWALLET") || eligible[0];
  select.value = preferred.id;
  return true;
}

function renderReviewedFeedItems(preview) {
  const list = $("reviewed-feed-items");
  list.innerHTML = "";
  preview.transactions.forEach((tx, index) => {
    const row = el("article", { class: "reviewed-feed-row" });
    const heading = el("div", { class: "reviewed-feed-row-head" });
    heading.appendChild(el("strong", null, tx.description));
    heading.appendChild(el("span", { class: tx.type === "INCOME" ? "feed-income" : "feed-expense" },
      (tx.type === "INCOME" ? "+ " : "− ") + fmtRM(tx.amount)));
    row.appendChild(heading);
    row.appendChild(el("span", { class: "reviewed-feed-type" }, tx.type === "INCOME" ? "Allowance" : "DuitNow/TNG purchase"));
    const label = el("label", null, "Category");
    const input = el("input", { type: "text", required: "required", maxlength: "48", "data-review-category": String(index) });
    input.value = tx.suggestedCategory || "Other";
    label.appendChild(input);
    row.appendChild(label);
    list.appendChild(row);
  });
}

async function loadReviewedFeedPreview() {
  const requestId = ++reviewedFeedRequest;
  reviewedFeedPreview = null;
  $("reviewed-feed-import").disabled = true;
  $("reviewed-feed-refresh").disabled = true;
  setReviewedFeedError("");
  $("reviewed-feed-period").textContent = "Loading a Java ledger preview.";
  const accountId = $("reviewed-feed-account").value;
  if (!accountId) {
    $("reviewed-feed-period").textContent = "Choose an eligible savings or e-wallet account.";
    $("reviewed-feed-refresh").disabled = false;
    return;
  }
  try {
    const preview = await api("GET", "/api/transactions/duitnow/preview?accountId=" + encodeURIComponent(accountId), null, null, { quiet: true });
    if (requestId !== reviewedFeedRequest || !reviewedFeedDialog.open || accountId !== $("reviewed-feed-account").value) return;
    hideExceptionBanner();
    reviewedFeedPreview = preview;
    renderReviewedFeedItems(preview);
    const batch = preview.batchStatus || "ready";
    if (batch === "alreadyImported") {
      $("reviewed-feed-period").textContent = preview.accountName + " · " + preview.month
        + " · already imported on " + preview.importedDate + ". The reviewed categories are shown below.";
    } else if (batch === "partial") {
      $("reviewed-feed-period").textContent = "Part of this monthly batch already exists. Import is paused; check the ledger before continuing.";
    } else if (batch === "conflict") {
      $("reviewed-feed-period").textContent = "A transaction ID conflicts with this feed. Import is paused so no entry can be duplicated.";
    } else {
      $("reviewed-feed-period").textContent = preview.accountName + " · " + preview.month + " · proposed date " + preview.date;
      $("reviewed-feed-import").disabled = false;
    }
  } catch (error) {
    if (requestId !== reviewedFeedRequest || !reviewedFeedDialog.open || accountId !== $("reviewed-feed-account").value) return;
    if (error.payload) showExceptionBanner(error.payload.error, error.status, error.message);
    else showExceptionBanner("NetworkError", 0, "Cannot reach the Java backend at " + location.host + " - is the server running?");
    const detail = error.payload
      ? error.payload.error + " · HTTP " + error.status + ": " + error.message
      : error.message || "Could not load the feed preview.";
    setReviewedFeedError(detail);
    $("reviewed-feed-period").textContent = "Preview unavailable.";
  } finally {
    if (requestId === reviewedFeedRequest && reviewedFeedDialog.open) $("reviewed-feed-refresh").disabled = false;
  }
}

function openReviewedFeed(event) {
  reviewedFeedOpener = event.currentTarget;
  reviewedFeedRequest++;
  reviewedFeedPreview = null;
  setReviewedFeedError("");
  $("reviewed-feed-items").innerHTML = "";
  $("reviewed-feed-import").disabled = true;
  $("reviewed-feed-account").disabled = false;
  $("reviewed-feed-close").disabled = false;
  $("reviewed-feed-cancel").disabled = false;
  $("reviewed-feed-refresh").disabled = false;
  reviewedFeedDialog.prepend($("exception-banner"));
  reviewedFeedDialog.showModal();
  if (!populateReviewedFeedAccounts()) {
    $("reviewed-feed-period").textContent = "Add a savings or student e-wallet account before reviewing a feed.";
    return;
  }
  loadReviewedFeedPreview();
}

$("reviewed-feed-account").addEventListener("change", loadReviewedFeedPreview);
$("reviewed-feed-refresh").addEventListener("click", loadReviewedFeedPreview);
$("reviewed-feed-close").addEventListener("click", () => reviewedFeedDialog.close());
$("reviewed-feed-cancel").addEventListener("click", () => reviewedFeedDialog.close());
reviewedFeedDialog.addEventListener("close", () => {
  reviewedFeedRequest++;
  reviewedFeedPreview = null;
  document.body.prepend($("exception-banner"));
  if (reviewedFeedOpener) reviewedFeedOpener.focus();
});
reviewedFeedDialog.addEventListener("cancel", (event) => {
  if (reviewedFeedBusy) event.preventDefault();
});
$("reviewed-feed-import").addEventListener("click", async () => {
  if (!reviewedFeedPreview || reviewedFeedPreview.batchStatus !== "ready" || reviewedFeedBusy) return;
  if (reviewedFeedPreview.accountId !== $("reviewed-feed-account").value) {
    setReviewedFeedError("The selected account changed. Load its preview before importing.");
    await loadReviewedFeedPreview();
    return;
  }
  const categoryFields = $("reviewed-feed-items").querySelectorAll("[data-review-category]");
  const body = {
    accountId: reviewedFeedPreview.accountId,
    reviewDate: reviewedFeedPreview.date,
    reviewMonth: reviewedFeedPreview.month,
    previewId: reviewedFeedPreview.previewId
  };
  for (let i = 0; i < categoryFields.length; i++) {
    const category = categoryFields[i].value.trim();
    if (!category) {
      categoryFields[i].setAttribute("aria-invalid", "true");
      categoryFields[i].focus();
      setReviewedFeedError("Enter a category for every feed item.");
      return;
    }
    body["category" + i] = category;
  }
  reviewedFeedBusy = true;
  $("reviewed-feed-import").disabled = true;
  $("reviewed-feed-refresh").disabled = true;
  $("reviewed-feed-account").disabled = true;
  $("reviewed-feed-close").disabled = true;
  $("reviewed-feed-cancel").disabled = true;
  $("reviewed-feed-items").querySelectorAll("input").forEach((field) => { field.disabled = true; });
  setReviewedFeedError("");
  try {
    const result = await api("POST", "/api/transactions/duitnow/import", body);
    hideExceptionBanner();
    reviewedFeedDialog.close();
    $("ledger-month").value = result.month;
    updateMonthHeading();
    selectTab("viz");
    await refreshAll();
    $("save-feedback").classList.remove("hidden");
    $("save-feedback").textContent = result.alreadyImported
      ? "This reviewed feed was already imported; no balances changed."
      : "Imported " + result.imported + " reviewed feed entries for " + result.month + ".";
  } catch (error) {
    const detail = error.payload
      ? error.payload.error + " · HTTP " + error.status + ": " + error.message
      : error.message || "Feed import failed.";
    setReviewedFeedError(detail);
    if (error.status === 409) {
      reviewedFeedPreview = null;
      $("reviewed-feed-import").disabled = true;
    } else {
      $("reviewed-feed-import").disabled = false;
    }
  } finally {
    reviewedFeedBusy = false;
    $("reviewed-feed-refresh").disabled = false;
    $("reviewed-feed-account").disabled = false;
    $("reviewed-feed-close").disabled = false;
    $("reviewed-feed-cancel").disabled = false;
    $("reviewed-feed-items").querySelectorAll("input").forEach((field) => { field.disabled = false; });
  }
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
  const W = 340, H = 220, L = 122, R = 90, T = 10, B = 8;
  const items = (categories || []).slice(0, 8);
  const max = Math.max(1, ...items.map((c) => +c.spent || 0));
  const rowH = items.length ? (H - T - B) / items.length : 20;
  const barMax = W - L - R;
  if (!items.length) {
    svg.appendChild(svgNode("text", { x: W / 2, y: H / 2, fill: "var(--text-dim)", "font-size": "12", "text-anchor": "middle" })).textContent = "No expense data";
    return;
  }
  items.forEach((c, i) => {
    const y = T + i * rowH;
    const w = Math.max(2, ((+c.spent || 0) / max) * barMax);
    svg.appendChild(svgNode("rect", { x: L, y: y + rowH * 0.18, width: w, height: rowH * 0.56, rx: 3, fill: PALETTE[i % PALETTE.length] }));
    const label = svgNode("text", { x: L - 6, y: y + rowH * 0.62, fill: "var(--text)", "font-size": "10", "text-anchor": "end", "font-family": "monospace" });
    const category = c.category || "?";
    label.textContent = category.length > 18 ? category.slice(0, 17) + "…" : category;
    const title = svgNode("title", {});
    title.textContent = category;
    label.prepend(title);
    svg.appendChild(label);
    const val = svgNode("text", { x: L + w + 5, y: y + rowH * 0.62, fill: "var(--text-dim)", "font-size": "9.5", "font-family": "monospace" });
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
    svg.appendChild(svgNode("line", { x1: L, y1: y, x2: W - R, y2: y, stroke: "var(--border)", "stroke-width": "0.7" }));
    const t = svgNode("text", { x: L - 5, y: y + 3, fill: "var(--text-dim)", "font-size": "8.5", "text-anchor": "end", "font-family": "monospace" });
    t.textContent = Math.round((g / 4) * max);
    svg.appendChild(t);
  }
  if (!items.length) {
    svg.appendChild(svgNode("text", { x: W / 2, y: H / 2, fill: "var(--text-dim)", "font-size": "12", "text-anchor": "middle" })).textContent = "No monthly data";
    return;
  }
  const slot = plotW / items.length;
  items.forEach((m, i) => {
    const cx = L + slot * i + slot / 2;
    const bw = Math.min(16, slot * 0.32);
    const ih = ((+m.income || 0) / max) * plotH;
    const eh = ((+m.expense || 0) / max) * plotH;
    svg.appendChild(svgNode("rect", { x: cx - bw - 2, y: T + plotH - ih, width: bw, height: ih, rx: 2, fill: "var(--pos)" }));
    svg.appendChild(svgNode("rect", { x: cx + 2, y: T + plotH - eh, width: bw, height: eh, rx: 2, fill: "var(--neg)" }));
    const lab = svgNode("text", { x: cx, y: H - 8, fill: "var(--text-dim)", "font-size": "9", "text-anchor": "middle", "font-family": "monospace" });
    lab.textContent = (m.month || "?").slice(2);
    svg.appendChild(lab);
  });
}

/* Donut chart: account distribution by polymorphic type */
function drawAccountDonut(svg, accounts, netWorth) {
  clearSvg(svg);
  $("chart-accounts-legend").innerHTML = "";
  const W = 164, H = 164, cx = W / 2, cy = H / 2, r = 76, inner = 54;
  svg.setAttribute("viewBox", "0 0 " + W + " " + H);
  const items = (accounts || []).filter((a) => (+a.balance || 0) > 0);
  const total = Number(netWorth);
  if (!total) {
    svg.appendChild(svgNode("text", { x: W / 2, y: H / 2, fill: "var(--text-dim)", "font-size": "12", "text-anchor": "middle" })).textContent = "No account balances";
    return;
  }
  const names = {SAVINGS:"Savings", STUDENT_EWALLET:"eWallet", STABLECOIN:"Stablecoin"};
  const colours = {SAVINGS:PALETTE[0], STUDENT_EWALLET:PALETTE[1], STABLECOIN:PALETTE[2]};
  const colour = (account, index) => colours[account.type] || PALETTE[index % PALETTE.length];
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
      svg.appendChild(svgNode("circle", { cx, cy, r: (r + inner) / 2, fill: "none", stroke: colour(a, i), "stroke-width": r - inner }));
    } else {
      svg.appendChild(svgNode("path", { d, fill: colour(a, i), stroke: "var(--bg-card)", "stroke-width": "1.5" }));
    }
    a0 = a1;
  });
  const c1 = svgNode("text", { x: cx, y: cy - 2, fill: "var(--text)", "font-size": "13", "font-weight": "bold", "text-anchor": "middle", "font-family": "monospace" });
  const compact = new Intl.NumberFormat("en-MY", {notation:"compact", maximumFractionDigits:1});
  c1.textContent = "RM " + compact.format(total);
  svg.appendChild(c1);
  const c2 = svgNode("text", { x: cx, y: cy + 14, fill: "var(--text-dim)", "font-size": "9.5", "text-anchor": "middle" });
  c2.textContent = "Total";
  svg.appendChild(c2);
  // side labels
  const legend = $("chart-accounts-legend");
  legend.innerHTML = "";
  items.forEach((a, i) => {
    const li = document.createElement("li");
    li.innerHTML = `<span class="sw" style="background:${colour(a, i)}"></span>${esc(names[a.type] || a.type || a.recordType || "Account")} · ${a.count != null ? esc(a.count) + " acct · " : ""}${fmtRM(+a.balance || 0)}`;
    legend.appendChild(li);
  });
}

/* Budget rows pair the current figures, alert threshold and Assistant action. */
function drawGauges(container, budgets) {
  container.innerHTML = "";
  if (!budgets || !budgets.length) {
    container.appendChild(el("p", { class: "form-hint" }, "No budgets for this month. Add a category budget below."));
    return;
  }
  budgets.forEach((b) => {
    const state = b.overBudget ? "over" : b.burnRatePct >= b.alertThresholdPct ? "warn" : "";
    const item = el("section", { class: "budget-line " + state });
    const heading = el("div", { class: "budget-line-heading" });
    heading.append(el("h3", null, b.category), el("span", { class: "budget-amount" },
      fmtRM(b.spent) + " / " + fmtRM(b.monthlyLimit)));
    item.appendChild(heading);
    const progress = svgNodeNSHelper(300, 18);
    progress.setAttribute("preserveAspectRatio", "none");
    progress.setAttribute("role", "img");
    progress.setAttribute("aria-label", b.category + ": " + b.burnRatePct + "% used, alert at "
      + b.alertThresholdPct + "%");
    progress.appendChild(svgNode("rect", { x:0, y:6, width:300, height:6, rx:3, fill:"var(--border)" }));
    progress.appendChild(svgNode("rect", { x:0, y:6, width:Math.max(0, Math.min(100, Number(b.burnRatePct))) * 3,
      height:6, rx:3, class:"budget-fill" }));
    progress.appendChild(svgNode("line", { x1:Number(b.alertThresholdPct) * 3, x2:Number(b.alertThresholdPct) * 3,
      y1:1, y2:17, stroke:"var(--text)" }));
    item.appendChild(progress);
    const footer = el("div", { class: "budget-line-footer" });
    const status = b.overBudget ? "Over budget" : state ? "Alert threshold reached" : "Within budget";
    footer.append(el("span", { class:"budget-state" },
      esc(b.burnRatePct) + "% used · " + status + " · Alert at " + esc(b.alertThresholdPct) + "%"));
    const ask = el("button", { type:"button", class:"ask-budget" }, "Ask about " + b.category);
    ask.addEventListener("click", () => {
      selectedBudgetContext = { id:b.id, category:b.category, month:b.month };
      updateSelectedBudgetContext();
      selectTab("ai");
      $("ai-chat-input").value = "How much remains in my " + b.category + " budget for " + b.month + "?";
      $("ai-chat-input").focus();
    });
    footer.appendChild(ask);
    item.appendChild(footer);
    container.appendChild(item);
  });
}

function svgNodeNSHelper(w, h) { return svgNode("svg", { viewBox: `0 0 ${w} ${h}` }); }

/* ---------- analytics refresh ---------- */
let analyticsRequest = 0;
async function refreshAnalytics() {
  const month = $("ledger-month").value;
  const request = ++analyticsRequest;
  try {
    const s = await api("GET", "/api/analytics/summary?month=" + encodeURIComponent(month));
    if (request !== analyticsRequest || month !== $("ledger-month").value) return null;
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
    renderStudentSplit(s.benchmark);
    renderRelief(s.relief);
    renderStudySummary(s.activeStudyLoan);
    if (s.safeToSpend) {
      backendCurrentMonth = s.safeToSpend.month;

    }
    // The daily headline comes from refreshBillsSummary (bill-adjusted, Java-computed);
    // this summary reply never writes it, so ordering can never flash a wrong figure.
    refreshBillsSummary();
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
    if (request !== analyticsRequest || month !== $("ledger-month").value) return null;
    $("spending-error-message").textContent = "Spending unavailable for " + $("month-title").textContent + ".";
    $("spending-error").classList.remove("hidden");
    $("gauges").classList.add("hidden");
    $("stat-net-worth").textContent = "Unavailable";
    $("stat-income").textContent = "Unavailable";
    $("stat-expense").textContent = "Unavailable";
    $("safe-to-spend-label").textContent = "Safe to spend today";
    clearBillsSummary();
    $("stat-safe-remaining").textContent = "Analytics unavailable";
    $("safe-to-spend").removeAttribute("title");
    $("stat-anomalies").textContent = "—";
    renderStudentSplit(null);
    renderRelief(null);
    $("study-quick-summary").replaceChildren();
    window.__flaggedTxIds = new Set();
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
    syncTabungAccounts();
  } catch (e) { /* banner shown */ }
}

function labelTableRow(tbody, row) {
  const headers = tbody.closest("table").tHead.rows[0].cells;
  row.setAttribute("role", "row");
  Array.from(row.cells).forEach((cell, index) => {
    cell.setAttribute("role", "cell");
    if (headers[index].textContent) cell.dataset.label = headers[index].textContent;
  });
  return row;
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
    tb.appendChild(labelTableRow(tb, tr));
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
function openReceipt(event, advanced = false, type = "EXPENSE") {
  receiptOpener = event.currentTarget;
  // A fresh open always clears any stuck save state and pending confirmation.
  savingExpense = false;
  billShortfallConfirmed = null;
  billShortfallSave = null;
  $("bill-shortfall-warning").classList.add("hidden");
  receiptForm.reset();
  // Default to the first account when the select is empty (multi-account placeholder).
  const accountSelect = receiptForm.elements.accountId;
  if (accountSelect && !accountSelect.value && accountSelect.options.length) {
    const firstReal = Array.from(accountSelect.options).find(o => o.value);
    if (firstReal) accountSelect.value = firstReal.value;
  }
  receiptForm.elements.type.value = type;
  receiptForm.elements.id.value = "T-" + crypto.randomUUID();
  receiptForm.elements.date.value = localToday();
  $("receipt-error").textContent = "";
  receiptForm.querySelectorAll("[aria-invalid]").forEach(n => n.removeAttribute("aria-invalid"));
  $("transaction-options").open = advanced;
  $("transaction-options").hidden = !advanced;
  updateReceiptType();
  receipt.prepend($("exception-banner"));
  receipt.showModal();
  $("receipt-amount").focus();
}
function updateReceiptType() {
  const label = receiptForm.elements.type.value.toLowerCase();
  $("tx-form-title").textContent = "Add " + label;
  $("tx-form-cancel").setAttribute("aria-label", "Close add " + label + " dialog");
  $("receipt-relief").hidden = label !== "expense";
  receiptForm.elements.reliefTag.disabled = label !== "expense";
  $("save-expense").textContent = "Save " + label;
  $("tx-account-label").textContent = { expense: "Paid from", income: "Deposit to", transfer: "From account" }[label];
  $("tx-form-secondary-wrap").classList.toggle("hidden", label !== "transfer");
  $("tx-form-secondary").required = label === "transfer";
  $("tx-budget-override").hidden = label !== "expense";
  receiptForm.elements.allowOverBudget.disabled = label !== "expense";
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
    if (data.type === "EXPENSE" || !data.type) {
      const confirmed = billShortfallConfirmed === data.amount;
      billShortfallConfirmed = null;
      if (!confirmed) {
        let preview;
        try {
          preview = await api("GET", "/api/transactions/expense-preview?amount=" + encodeURIComponent(data.amount));
        } catch (error) {
          $("receipt-error").textContent = "Could not check upcoming bills. Try saving again.";
          return;
        }
        if (preview.worsens) {
          billShortfallSave = () => {
            billShortfallConfirmed = data.amount;
            receiptForm.requestSubmit();
          };
          showBillShortfallWarning(preview);
          return;
        }
      }
    }
    billShortfallSave = null;
    $("bill-shortfall-warning").classList.add("hidden");
    const result = await api("POST", "/api/transactions", {
      ...data, targetAccountId: data.secondaryAccountId || null,
      allowOverBudget: !receiptForm.elements.allowOverBudget.disabled && receiptForm.elements.allowOverBudget.checked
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
    tb.appendChild(labelTableRow(tb, tr));
  });
}

function openBudgetEdit(b, reviewContext) {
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
  const hint = $("budget-review-context");
  hint.hidden = !reviewContext;
  hint.classList.toggle("hidden", !reviewContext);
  hint.textContent = reviewContext
    ? `Java ledger review: ${reviewContext.category} has spent ${fmtRM(reviewContext.spent)} of ${fmtRM(reviewContext.monthlyLimit)} (${reviewContext.burnRatePct}% used). Review any changes, then save explicitly.`
    : "";
}

function openBudgetCreate() {
  const form = $("budget-form");
  form.dataset.mode = "create";
  form.dataset.editId = "";
  $("budget-form-title").textContent = "Add Budget";
  form.elements.id.disabled = false;
  $("budget-review-context").hidden = true;
  $("budget-review-context").classList.add("hidden");
  $("budget-review-context").textContent = "";
}

/* ---------- transactions table (server-side filter/sort) ---------- */
let txFilterState = { accountId: "", category: "", type: "", q: "", sortBy: "date", order: "desc" };

async function refreshTransactions() {
  const qs = transactionParams();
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
    const tr = el("tr", {"data-transaction-id":t.id, "data-type": t.type || ""});
    const type = t.type || "";
    const sign = type === "INCOME" ? "+" : type === "EXPENSE" ? "−" : "";
    tr.innerHTML = '<td class="tx-date">' + esc(t.date) + '</td><td><div class="entry-summary">' + esc(t.description || t.category || type) + '<span class="tx-category">' + esc(t.category) + '</span>' +
      ((t.flagged || window.__flaggedTxIds?.has(t.id)) ? '<span class="badge-flag">Unusual expense</span>' : '') + '</div><details class="entry-detail"><summary>Transaction details</summary><p>' +
      esc(t.accountId) + (t.targetAccountId ? ' → ' + esc(t.targetAccountId) : '') + ' · ' + esc(t.category) + ' · ' + esc(type) + '</p><p>Reference: ' + esc(t.id) + '</p></details></td>' +
      '<td class="tx-amount">' + sign + fmtRM(t.amount) + '</td>';
    const del = el("button", {class:"btn-danger-ghost", "aria-label":"Delete " + (t.description || t.id)}, "Delete");
    del.addEventListener("click", async () => {
      // Linked expenses show which bills reopen and by how much before confirming.
      let reopened = [];
      try {
        const bills = await api("GET", "/api/bills");
        for (const b of bills) {
          for (const link of (b.links || [])) {
            if (link.transactionId === t.id) reopened.push(b.name + " " + b.month + " (RM" + fmtRM(link.amount) + ")");
          }
        }
      } catch (_) {}
      const reopenNote = reopened.length
        ? String.fromCharCode(10) + "Reopens: " + reopened.join(", ") : "";
      if (!confirm("Delete transaction " + t.id + "? Its effect on balances will be reversed." + reopenNote)) return;
      try { await api("DELETE", "/api/transactions/" + encodeURIComponent(t.id)); } catch (_) {}
      await refreshAll();
      await refreshBillsSummary();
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

const officerTokenInput = $("officer-token");
const officerTokenError = $("officer-token-error");

function clearOfficerTokenError() {
  officerTokenInput.removeAttribute("aria-invalid");
  officerTokenError.textContent = "";
}

officerTokenInput.addEventListener("input", clearOfficerTokenError);

function showOfficerTokenError(message) {
  $("bank-officer").open = true;
  officerTokenInput.setAttribute("aria-invalid", "true");
  officerTokenError.textContent = message;
  officerTokenInput.focus();
}

function readOfficerToken() {
  const token = officerTokenInput.value.trim();
  if (!token) {
    showOfficerTokenError("Enter your bank officer token to continue.");
    return null;
  }
  if (/[^\x20-\x7E]/.test(token)) {
    showOfficerTokenError("The token contains unsupported characters. Copy it again from the startup log.");
    return null;
  }
  clearOfficerTokenError();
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
    tb.appendChild(labelTableRow(tb, tr));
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

const loanPayment = $("loan-payment");
const loanPaymentForm = $("loan-payment-form");
const loanPaymentAmount = $("loan-payment-amount");
const loanPaymentError = $("loan-payment-error");
const loanPaymentSubmit = $("loan-payment-submit");
const loanPaymentCancel = $("loan-payment-cancel");
const loanPaymentMonthly = $("loan-payment-monthly");
const loanPaymentFull = $("loan-payment-full");
const loanPaymentPreview = $("loan-payment-preview");
let paymentLoanId = null;
let monthlyPaymentAmount = "";
let loanPreviewTimer;
let loanPreviewRequest;

function clearLoanPaymentError() {
  loanPaymentAmount.removeAttribute("aria-invalid");
  loanPaymentError.textContent = "";
}

function validLoanPaymentAmount() {
  return loanPaymentAmount.validity.valid && /^\d+(?:\.\d{1,2})?$/.test(loanPaymentAmount.value);
}

function cancelLoanPaymentPreview() {
  clearTimeout(loanPreviewTimer);
  loanPreviewRequest?.abort();
}

function updateLoanPaymentPreview() {
  cancelLoanPaymentPreview();
  clearLoanPaymentError();
  loanPaymentPreview.textContent = "—";
  const valid = validLoanPaymentAmount();
  const amount = loanPaymentAmount.value;
  loanPaymentSubmit.textContent = valid ? "Pay " + fmtRM(amount) : "Pay loan";
  if (!valid) return;

  loanPreviewTimer = setTimeout(async () => {
    const request = new AbortController();
    loanPreviewRequest = request;
    try {
      const path = "/api/loans/" + encodeURIComponent(paymentLoanId) + "/pay?amount=" + encodeURIComponent(amount);
      const response = await fetch(API_BASE + path, { signal: request.signal, cache: "no-store" });
      if (!response.ok) throw new Error("Preview unavailable");
      const preview = await response.json();
      if (!request.signal.aborted) loanPaymentPreview.textContent = fmtRM(preview.remaining);
    } catch {
      if (!request.signal.aborted) loanPaymentPreview.textContent = "Unavailable";
    }
  }, 160);
}

function openLoanPayment(loan) {
  paymentLoanId = loan.id;
  $("loan-payment-reference").textContent = "Loan " + loan.id + " · Paid from " + loan.accountId;
  $("loan-payment-balance").textContent = fmtRM(loan.outstanding);
  $("loan-payment-instalment").textContent = fmtRM(loan.monthlyInstalment);
  loanPaymentAmount.max = loan.outstanding;
  monthlyPaymentAmount = Number(loan.monthlyInstalment) > Number(loan.outstanding)
    ? loan.outstanding : loan.monthlyInstalment || "";
  loanPaymentAmount.value = monthlyPaymentAmount;
  $("loan-payment-status").textContent = "";
  loanPayment.showModal();
  updateLoanPaymentPreview();
  loanPaymentAmount.select();
}

loanPaymentAmount.addEventListener("input", updateLoanPaymentPreview);
loanPaymentMonthly.addEventListener("click", () => {
  loanPaymentAmount.value = monthlyPaymentAmount;
  updateLoanPaymentPreview();
});
loanPaymentFull.addEventListener("click", () => {
  loanPaymentAmount.value = loanPaymentAmount.max;
  updateLoanPaymentPreview();
});
loanPaymentCancel.addEventListener("click", () => loanPayment.close());
loanPayment.addEventListener("cancel", event => {
  if (loanPaymentSubmit.disabled) event.preventDefault();
});
loanPayment.addEventListener("close", () => {
  cancelLoanPaymentPreview();
  const banner = $("exception-banner");
  if (banner.parentElement === loanPayment) {
    hideExceptionBanner();
    document.querySelector(".app-header").before(banner);
  }
  const payButton = Array.from($("loans-tbody").querySelectorAll("[data-pay-loan]"))
    .find(button => button.dataset.payLoan === paymentLoanId);
  (payButton || $("loans-heading")).focus();
  paymentLoanId = null;
});

loanPaymentForm.addEventListener("submit", async event => {
  event.preventDefault();
  if (!paymentLoanId || loanPaymentSubmit.disabled) return;
  if (!validLoanPaymentAmount()) {
    loanPaymentAmount.setAttribute("aria-invalid", "true");
    loanPaymentError.textContent = loanPaymentAmount.validity.rangeOverflow
      ? "Enter an amount up to " + fmtRM(loanPaymentAmount.max) + "."
      : "Enter at least RM 0.01, with up to two decimal places.";
    loanPaymentAmount.focus();
    return;
  }

  const loanId = paymentLoanId;
  const banner = $("exception-banner");
  hideExceptionBanner();
  loanPayment.prepend(banner);
  const controls = [loanPaymentSubmit, loanPaymentCancel, loanPaymentMonthly, loanPaymentFull, loanPaymentAmount];
  controls.forEach(control => { control.disabled = true; });
  loanPaymentSubmit.textContent = "Processing…";
  let result;
  try {
    result = await api("POST", "/api/loans/" + encodeURIComponent(loanId) + "/pay", {
      amount: loanPaymentAmount.value,
    });
  } catch (error) {
    if (banner.classList.contains("hidden")) {
      showExceptionBanner("", 0, error.message);
    }
    banner.scrollIntoView({ block: "nearest" });
  }
  if (result) {
    hideExceptionBanner();
    $("loan-payment-status").textContent = fmtRM(result.paid) + " paid toward loan " + loanId + ".";
    await refreshAll().catch(() => {
      $("loan-payment-status").textContent += " Reload the page to see the updated balance.";
    });
    loanPayment.close();
  }
  controls.forEach(control => { control.disabled = false; });
  loanPaymentSubmit.textContent = "Pay " + fmtRM(loanPaymentAmount.value);
});

function renderLoansTable() {
  const tb = $("loans-tbody");
  const officerLoans = $("officer-loans");
  tb.innerHTML = "";
  officerLoans.replaceChildren();
  if (!loansCache.some(loan => loan.status === "PENDING")) {
    officerLoans.appendChild(el("li", null, "No pending applications."));
  }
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
    if (l.loanType === "STUDY") actionsTd.append(simulatorButton(l));
    if (l.status === "ACTIVE") {
      const wrap = el("div", { class: "row-actions" });
      const payBtn = el("button", { class: "btn btn-small btn-primary", type: "button", "data-pay-loan": l.id,
        "aria-label": "Pay loan " + l.id, "aria-haspopup": "dialog" }, "Pay");
      payBtn.addEventListener("click", () => openLoanPayment(l));
      wrap.appendChild(payBtn);
      actionsTd.appendChild(wrap);
    } else if (l.status === "PENDING") {
      const application = el("li");
      application.appendChild(el("span", null, l.id + " · " + l.accountId + " · " + l.loanType + " · " + fmtRM(l.principal)));
      const wrap = el("div", { class: "row-actions" });
      const approveBtn = el("button", { class: "btn btn-small btn-primary", type: "button", "aria-label": "Approve loan " + l.id }, "Approve");
      const rejectBtn = el("button", { class: "btn-danger-ghost", type: "button", "aria-label": "Reject loan " + l.id }, "Reject");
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
        } catch (e) {
          if (e.status === 403) showOfficerTokenError("Check your bank officer token and try again.");
        } finally {
          approveBtn.disabled = false;
          rejectBtn.disabled = false;
        }
      };
      approveBtn.addEventListener("click", () => runDecision("approve"));
      rejectBtn.addEventListener("click", () => runDecision("reject"));
      wrap.appendChild(approveBtn);
      wrap.appendChild(rejectBtn);
      application.appendChild(wrap);
      officerLoans.appendChild(application);
    }
    tb.appendChild(labelTableRow(tb, tr));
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
    const fields = new FormData(form);
    const data = Object.fromEntries(fields);
    data.allowOverBudget = fields.has("allowOverBudget");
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

bindBankForm("bill-payment-form", async (d) => {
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
    if (e.status === 403) showOfficerTokenError("Check your bank officer token and try again.");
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
    `<p class="form-hint">Saved to <code>${esc(s.reportFile || "")}</code></p>
    <div class="form-actions">
      <button type="button" class="btn btn-small btn-ghost" id="download-statement">Download .txt</button>
      <button type="button" class="btn btn-small btn-ghost" id="download-statement-csv">Download .csv</button>
      <button type="button" class="btn btn-small btn-ghost" id="print-statement">Print Statement</button>
    </div>`;
  $("download-statement").addEventListener("click", () => downloadText(s.reportText, "statement-" + s.month + ".txt", "text/plain"));
  $("download-statement-csv").addEventListener("click", () => downloadText(s.reportCsv, "statement-" + s.month + ".csv", "text/csv"));
  $("print-statement").addEventListener("click", () => {
    const statement = box.cloneNode(true);
    statement.removeAttribute("id");
    statement.classList.add("statement-print-copy");
    statement.querySelector(".form-actions").remove();
    document.body.append(statement);
    document.body.classList.add("print-statement");
    try {
      window.print();
    } finally {
      statement.remove();
      document.body.classList.remove("print-statement");
    }
  });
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
  await Promise.allSettled([refreshAccounts(), refreshBudgets(), refreshPayees(), refreshLoans(), refreshGoals(), refreshAnalytics(), refreshPersistence(), refreshAssistant()]);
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
  try {
    const saved = sessionStorage.getItem("campus-tab");
    if (workspaceTabs.some(tab => tab.dataset.tab === saved)) initialTab = saved;
  } catch (_) {}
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
  renderStudentSplit(null);
  refreshAll();
});
$("retry-spending").addEventListener("click", refreshAnalytics);
const bankingWorkflows = document.querySelectorAll("[data-banking-target]");
const bankingPanels = document.querySelectorAll("[data-banking-task]");
for (const button of bankingWorkflows) {
  button.addEventListener("click", () => {
    for (const workflow of bankingWorkflows) workflow.setAttribute("aria-pressed", workflow === button);
    for (const panel of bankingPanels) panel.hidden = panel.dataset.bankingTask !== button.dataset.bankingTarget;
  });
}
const cashAction = $("cash-form").elements.action;
cashAction.addEventListener("change", () => {
  const isWithdrawal = cashAction.value === "withdraw";
  $("cash-budget-override").hidden = !isWithdrawal;
  $("cash-form").elements.allowOverBudget.disabled = !isWithdrawal;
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
function transactionParams() {
  const query = new URLSearchParams({month: $("ledger-month").value});
  Object.entries(txFilterState).forEach(([key, value]) => { if (value) query.set(key, value); });
  return query;
}

function downloadText(content, filename, type) {
  if (typeof content !== "string") return;
  const url = URL.createObjectURL(new Blob([content], {type: type + ";charset=utf-8"}));
  const link = el("a", {href: url, download: filename});
  link.click();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

function renderStudentSplit(split) {
  const target = $("student-split");
  target.replaceChildren();
  if (!split) return;
  const parts = [["Needs", split.needs], ["Wants", split.wants], ["Savings", split.savings]];
  const heading = el("div", {class:"student-split-heading"});
  heading.append(el("h3", null, "50 / 30 / 20 benchmark"),
    el("span", {class:"form-hint"}, split.hasIncome ? (split.onTrack ? "On track" : "Review split") : "No income recorded"));
  target.append(heading);
  const bar = el("div", {class: "student-split-bar", role: "img", "aria-label": "Targets: 50% needs, 30% wants, 20% savings"});
  const legend = el("ul", {class: "student-split-legend"});
  for (const [label, part] of parts) {
    const segment = el("span", {class: "split-" + label.toLowerCase()});
    segment.style.flexGrow = part.targetPct;
    bar.append(segment);
    const row = el("li");
    const actualPct = Number(part.actualPct).toLocaleString("en-MY", {maximumFractionDigits: 2});
    const comparison = split.hasIncome ? actualPct + "% · target " + part.targetPct + "%" : "target " + part.targetPct + "%";
    row.append(el("strong", null, label + " " + comparison),
      el("span", null, fmtRM(part.actual) + " / " + fmtRM(part.targetAmount)));
    legend.append(row);
  }
  target.append(bar, legend);
}

function renderRelief(relief) {
  const target = $("relief-tracker");
  target.replaceChildren();
  if (!relief) return;
  const bar = el("progress", {max: 100, value: relief.lifestyle.progressPct, "aria-label":"Lifestyle tagging progress"});
  const guide = el("button", {type:"button", class:"text-action", "data-neo-guide":"lhdn_tax_reliefs.md"}, "Open local LHDN guide");
  target.append(el("h3", null, "LHDN lifestyle tracker"),
    el("div", {class:"relief-tally"}, fmtRM(relief.lifestyle.tagged) + " / " + fmtRM(relief.lifestyle.cap)),
    bar, el("p", {class:"form-hint"}, relief.year + " tagged expenses · verify the rules for your assessment year"),
    el("p", {class:"form-hint"}, "Sports " + fmtRM(relief.sports.tagged) + " / " + fmtRM(relief.sports.cap)
      + " · SSPN tagged " + fmtRM(relief.sspnTagged)), guide);
}

function renderStudySummary(study) {
  const target = $("study-quick-summary");
  target.replaceChildren();
  if (!study) {
    target.append(el("span", null, "No active study loan"), simulatorButton());
    return;
  }
  target.append(el("span", {class:"type-pill status-ACTIVE"}, "ACTIVE"),
    el("strong", null, fmtRM(study.outstanding)),
    el("span", {class:"form-hint"}, "Outstanding · " + study.annualRatePct + "% Ujrah · " + fmtRM(study.monthlyInstalment) + "/mo"),
    simulatorButton(study));
}

function simulatorButton(loan) {
  const button = el("button", {type:"button", class:"text-action"}, "Open simulator");
  button.addEventListener("click", () => {
    openNeoBank("loans");
    $("ptptn-details").open = true;
    if (loan) {
      const fields = $("ptptn-form").elements;
      fields.principal.value = loan.principal;
      fields.termMonths.value = loan.termMonths;
      fields.outstanding.value = loan.outstanding;
      $("ptptn-result").replaceChildren();
    }
    $("ptptn-details").scrollIntoView({block:"start"});
    $("ptptn-form").elements.completionDate.focus({preventScroll:true});
  });
  return button;
}

function syncTabungAccounts() {
  const target = $("tabung-account");
  const previous = target.value;
  target.replaceChildren(el("option", {value:""}, "Choose a savings account"));
  for (const account of accountsCache) {
    if (account.type === "SAVINGS") target.append(el("option", {value:account.id}, account.name));
  }
  if (Array.from(target.options).some(option => option.value === previous)) target.value = previous;
}

/* ---------------- Safe to spend after bills ---------------- */
let billsSummaryCache = null;
// Monotonic token: only the newest safe-to-spend-bills response may paint the headline,
// so a slower /api/analytics/summary reply can never overwrite the correct figure.
let billsSummaryRequest = 0;
let billsCache = [];
let billPayTarget = null;
let billLinkTarget = null;
let billShortfallConfirmed = null;
let billShortfallSave = null;

async function refreshBillsSummary() {
  const request = ++billsSummaryRequest;
  try {
    const summary = await api("GET", "/api/analytics/safe-to-spend-bills");
    if (request !== billsSummaryRequest) return; // a newer request superseded this response
    billsSummaryCache = summary;
    renderBillsSummary();
  } catch (e) {
    if (request !== billsSummaryRequest) return;
    clearBillsSummary();
  }
}

function renderBillsSummary() {
  const s = billsSummaryCache;
  if (!s) return clearBillsSummary();
  // The headline is Java's bill-adjusted daily amount (bills reserved through month end
  // plus overdue carry-forward), not the pre-bill safeDailySpend from /api/analytics/summary.
  const budgeted = s.budgetCount > 0;
  $("safe-to-spend-label").textContent = budgeted ? "Within your budgets today" : "Available after bills today";
  $("stat-safe-daily").textContent = fmtRM(s.plannedDailySpend ?? s.dailySpend) + "/day";
  const sub = $("safe-bills-sub");
  if (Number(s.unpaidTotal) > 0) {
    sub.classList.remove("hidden");
    const details = [fmtRM(s.unpaidTotal) + " in unpaid bills"];
    if (Number(s.overdueTotal) > 0) details.push(fmtRM(s.overdueTotal) + " overdue");
    if (Number(s.shortfall) > 0) details.unshift(fmtRM(s.shortfall) + " short of covering your bills");
    sub.textContent = details.join(" · ");
  } else {
    sub.classList.add("hidden");
  }
  $("safe-to-spend").title = fmtRM(s.spendableFunds) + " available · " + fmtRM(s.unpaidTotal)
    + " unpaid bills · as of " + s.asOf;
  $("stat-safe-remaining").textContent = " · " + (budgeted
    ? fmtRM(s.budgetRemaining) + " left across " + s.budgetCount + (s.budgetCount === 1 ? " category" : " categories")
    : "No monthly budgets") + " · " + s.daysRemaining + " days left";
}

function clearBillsSummary() {
  billsSummaryCache = null;
  $("safe-bills-sub").classList.add("hidden");
  $("stat-safe-daily").textContent = "—";
  $("stat-safe-remaining").textContent = "";
}

$("btn-view-bills").addEventListener("click", async () => {
  const panel = $("bills-panel");
  const open = panel.classList.toggle("hidden");
  $("btn-view-bills").setAttribute("aria-expanded", String(!open));
  if (!open) {
    await refreshBillsList();
  }
});

async function refreshBillsList() {
  try {
    billsCache = await api("GET", "/api/bills?month=" + ($("ledger-month").value || localToday().slice(0,7)));
    renderBillsTable();
    renderBillsSummary();
  } catch (e) {
    $("bills-tbody").innerHTML = '<tr><td colspan="5" class="empty-cell">Bills unavailable <button type="button" id="retry-bills" class="btn btn-ghost btn-small">Retry</button></td></tr>';
    $("retry-bills").addEventListener("click", refreshBillsList);
  }
}

function renderBillsTable() {
  const tb = $("bills-tbody");
  tb.innerHTML = "";
  if (!billsCache.length) {
    tb.innerHTML = '<tr><td colspan="5" class="empty-cell">No bills scheduled.</td></tr>';
    $("bills-summary").textContent = "";
    return;
  }
  let unpaid = 0, overdue = 0;
  for (const b of billsCache) {
    const tr = document.createElement("tr");
    const name = document.createElement("td");
    name.textContent = b.name + (b.monthly ? " (monthly)" : "");
    const due = document.createElement("td");
    due.textContent = new Date(b.dueDate + "T12:00:00").toLocaleDateString("en-MY", {day:"numeric", month:"short"});
    if (b.overdue) {
      const tag = el("span", {class:"overdue-tag"}, "Overdue");
      due.append(" ", tag);
    }
    const remaining = document.createElement("td");
    remaining.textContent = "RM " + fmtRM(b.unpaid);
    const paid = document.createElement("td");
    paid.textContent = "RM " + fmtRM(b.paid);
    if (Number(b.paid) > 0 && Number(b.unpaid) === 0) {
      paid.append(" ", el("span", {class:"paid-tag"}, "Paid"));
    }
    const actions = document.createElement("td");
    actions.className = "bills-actions";
    const editBtn = el("button", {type:"button", class:"btn btn-ghost btn-small"}, "Edit");
    editBtn.addEventListener("click", () => openBillEdit(b));
    actions.append(editBtn, " ");
    if (Number(b.unpaid) > 0) {
      const payBtn = el("button", {type:"button", class:"btn btn-primary btn-small"}, "Record payment");
      payBtn.addEventListener("click", () => openBillPay(b));
      const linkBtn = el("button", {type:"button", class:"btn btn-ghost btn-small"}, "Link existing expense");
      linkBtn.addEventListener("click", () => openBillLink(b));
      actions.append(payBtn, " ", linkBtn);
    }
    tr.append(name, due, remaining, paid, actions);
    tb.appendChild(tr);
    unpaid += Number(b.unpaid);
    if (b.overdue) overdue += Number(b.unpaid);
  }
  $("bills-summary").textContent = "Unpaid " + fmtRM(String(unpaid))
    + (overdue > 0 ? " · overdue " + fmtRM(String(overdue)) : "");
}

/* ---------- bill scheduling form ---------- */
$("btn-add-bill").addEventListener("click", () => {
  const form = $("bill-form");
  form.dataset.mode = "create";
  form.reset();
  form.elements.dueDate.value = localToday();
  $("bill-form-title").textContent = "Add bill";
  form.classList.remove("hidden");
  form.elements.name.focus();
});
$("bill-form-cancel").addEventListener("click", () => $("bill-form").classList.add("hidden"));
$("bill-form").addEventListener("submit", async event => {
  event.preventDefault();
  const data = Object.fromEntries(new FormData($("bill-form")).entries());
  try {
    await api("POST", "/api/bills", {
      name: data.name,
      amount: data.amount,
      dueDate: data.dueDate,
      monthly: data.monthly === "on"
    });
    $("bill-form").classList.add("hidden");
    hideExceptionBanner();
    await refreshBillsList();
    await refreshBillsSummary();
    await refreshAnalytics();
  } catch (e) {
    showExceptionBanner(e.payload ? e.payload.error : "BillError", e.status || 0, e.message);
  }
});

/* ---------- bill edit: this month only / this month onward ---------- */
let billEditTarget = null;
function openBillEdit(bill) {
  billEditTarget = bill;
  const form = $("bill-edit-form");
  form.reset();
  form.elements.name.value = bill.name;
  form.elements.amount.value = Number(bill.amount).toFixed(2);
  $("bill-edit-context").textContent = bill.name + " · " + bill.month
    + " · currently " + fmtRM(bill.amount) + (bill.monthly ? " monthly" : " one-time")
    + (Number(bill.paid) > 0 ? " · " + fmtRM(bill.paid) + " already paid this month" : "");
  $("bill-edit-error").textContent = "";
  $("bill-edit-onward").disabled = !bill.monthly;
  if (!bill.monthly) $("bill-edit-this-month").checked = true;
  $("bill-edit-dialog").showModal();
  form.elements.name.focus();
}
$("bill-edit-close").addEventListener("click", () => $("bill-edit-dialog").close());
$("bill-edit-cancel").addEventListener("click", () => $("bill-edit-dialog").close());
$("bill-edit-form").addEventListener("submit", async event => {
  event.preventDefault();
  if (!billEditTarget) return;
  const data = Object.fromEntries(new FormData($("bill-edit-form")).entries());
  const submit = $("bill-edit-submit");
  submit.disabled = true;
  try {
    await api("PUT", "/api/bills/" + encodeURIComponent(billEditTarget.billId), {
      scope: data.scope,
      month: billEditTarget.month,
      amount: data.amount,
      name: data.name
    });
    $("bill-edit-dialog").close();
    hideExceptionBanner();
    await refreshBillsList();
    await refreshBillsSummary();
    await refreshAnalytics();
  } catch (e) {
    $("bill-edit-error").textContent = (e.payload ? e.payload.error + " · HTTP " + e.status + ": " : "") + e.message;
  } finally {
    submit.disabled = false;
  }
});

/* ---------- record payment (posts the expense + allocations together) ---------- */
function openBillPay(bill) {
  billPayTarget = bill;
  const form = $("bill-pay-form");
  form.reset();
  $("bill-pay-context").textContent = bill.name + " · due " + bill.dueDate
    + " · remaining " + fmtRM(bill.unpaid);
  $("bill-pay-amount").value = Number(bill.unpaid).toFixed(2);
  $("bill-pay-error").textContent = "";
  const select = $("bill-pay-account");
  select.innerHTML = "";
  for (const account of accountsCache) {
    if (account.type === "SAVINGS" || account.type === "STUDENT_EWALLET") {
      select.append(el("option", {value:account.id}, account.name + " (RM" + fmtRM(account.balance) + ")"));
    }
  }
  form.elements.date.value = localToday();
  $("bill-pay-dialog").showModal();
  $("bill-pay-amount").focus();
}
$("bill-pay-close").addEventListener("click", () => $("bill-pay-dialog").close());
$("bill-pay-cancel").addEventListener("click", () => $("bill-pay-dialog").close());
$("bill-pay-form").addEventListener("submit", async event => {
  event.preventDefault();
  if (!billPayTarget) return;
  const data = Object.fromEntries(new FormData($("bill-pay-form")).entries());
  const submit = $("bill-pay-submit");
  submit.disabled = true;
  try {
    await api("POST", "/api/bills/" + encodeURIComponent(billPayTarget.billId) + "/record-payment", {
      accountId: data.accountId,
      amount: data.amount,
      billId: billPayTarget.billId,
      billMonth: billPayTarget.month,
      date: data.date,
      description: "Bill payment · " + billPayTarget.name
    });
    $("bill-pay-dialog").close();
    hideExceptionBanner();
    await refreshBillsList();
    await refreshBillsSummary();
    await refreshAll();
  } catch (e) {
    $("bill-pay-error").textContent = (e.payload ? e.payload.error + " · HTTP " + e.status + ": " : "") + e.message;
  } finally {
    submit.disabled = false;
  }
});

/* ---------- link existing expense (no additional debit) ---------- */
let billLinkCandidates = [];
let billLinkAllocations = [];
async function openBillLink(bill) {
  billLinkTarget = bill;
  const form = $("bill-link-form");
  form.reset();
  $("bill-link-context").textContent = "Allocate an existing expense toward unpaid bills. "
    + "Linking never debits the account again.";
  $("bill-link-error").textContent = "";
  $("bill-link-review").textContent = "";
  // Candidate occurrences: every unpaid bill due through this month or overdue.
  let occurrences = [];
  try {
    occurrences = await api("GET", "/api/bills");
  } catch (e) {}
  billLinkCandidates = occurrences.filter(o => Number(o.unpaid) > 0);
  // Candidate expenses: this month's expenses (any category except bank operations).
  const month = $("ledger-month").value || localToday().slice(0,7);
  let expenses = [];
  try {
    expenses = await api("GET", "/api/transactions?type=EXPENSE&month=" + month);
  } catch (e) {}
  const select = $("bill-link-expense");
  select.innerHTML = "";
  let count = 0;
  for (const tx of expenses) {
    if (tx.category === "Loan Repayment" || tx.category === "Loan Disbursement"
        || tx.category === "Savings Interest") continue;
    select.append(el("option", {value: tx.id}, fmtRM(tx.amount) + " · " + (tx.description || tx.category) + " · " + tx.date));
    count++;
  }
  if (!count) select.innerHTML = '<option value="">(no expenses this month)</option>';
  select.onchange = () => {
    // Keep the pre-selected target allocation when the student changes the expense.
    if (!billLinkAllocations.length && billLinkCandidates.length) {
      billLinkAllocations = [{ bill: billLinkCandidates[0], amount: "" }];
    }
    renderBillLinkAllocations();
  };
  // Pre-select the target occurrence.
  const target = billLinkCandidates.find(o => o.billId === bill.billId && o.month === bill.month);
  if (target) {
    billLinkAllocations = [{ bill: target, amount: "" }];
  } else {
    billLinkAllocations = [];
  }
  renderBillLinkAllocations();
  $("bill-link-dialog").showModal();
  select.focus();
}
function renderBillLinkAllocations() {
  const container = $("bill-link-allocations");
  container.innerHTML = "";
  const txId = $("bill-link-expense").value;
  if (!txId || !billLinkCandidates.length) return;
  for (let i = 0; i < billLinkAllocations.length; i++) {
    const alloc = billLinkAllocations[i];
    const row = document.createElement("div");
    row.className = "bill-link-alloc-row";
    const billSelect = el("select", {class:"alloc-bill-select", "aria-label": "Bill occurrence " + (i + 1)});
    for (const o of billLinkCandidates) {
      const option = el("option", {value: o.billId + "|" + o.month},
        o.name + " · " + o.month + " · unpaid " + fmtRM(o.unpaid));
      if (alloc.bill && o.billId === alloc.bill.billId && o.month === alloc.bill.month) option.selected = true;
      billSelect.append(option);
    }
    billSelect.addEventListener("change", () => {
      const key = billSelect.value.split("|");
      alloc.bill = billLinkCandidates.find(o => o.billId === key[0] && o.month === key[1]);
      updateBillLinkReview();
    });
    const amountInput = el("input", {type:"number", step:"0.01", min:"0.01", required: true,
      "aria-label": "Amount toward occurrence " + (i + 1), placeholder: fmtRM(alloc.bill ? alloc.bill.unpaid : "0.00")});
    amountInput.value = alloc.amount;
    amountInput.addEventListener("input", () => {
      alloc.amount = amountInput.value;
      updateBillLinkReview();
    });
    const removeBtn = el("button", {type:"button", class:"btn btn-ghost btn-small", "aria-label": "Remove allocation " + (i + 1)}, "Remove");
    removeBtn.addEventListener("click", () => {
      billLinkAllocations.splice(i, 1);
      renderBillLinkAllocations();
    });
    row.append(billSelect, amountInput, removeBtn);
    container.append(row);
  }
  const addBtn = el("button", {type:"button", class:"btn btn-ghost btn-small", id:"bill-link-add"}, "+ Another bill");
  addBtn.addEventListener("click", () => {
    const unused = billLinkCandidates.find(o =>
      !billLinkAllocations.some(a => a.bill && a.bill.billId === o.billId && a.bill.month === o.month));
    billLinkAllocations.push({ bill: unused || null, amount: "" });
    renderBillLinkAllocations();
  });
  container.append(addBtn);
  updateBillLinkReview();
}
function updateBillLinkReview() {
  const review = $("bill-link-review");
  let total = 0;
  const parts = [];
  for (const alloc of billLinkAllocations) {
    const value = Number(alloc.amount || 0);
    total += value;
    if (alloc.bill) parts.push(fmtRM(value || 0) + " toward " + alloc.bill.name + " " + alloc.bill.month);
  }
  review.textContent = parts.length
    ? "Split review: " + parts.join(" · ") + " — total " + fmtRM(total)
    : "";
}
$("bill-link-close").addEventListener("click", () => $("bill-link-dialog").close());
$("bill-link-cancel").addEventListener("click", () => $("bill-link-dialog").close());
$("bill-link-form").addEventListener("submit", async event => {
  event.preventDefault();
  if (!billLinkTarget) return;
  const txId = $("bill-link-expense").value;
  if (!txId) { $("bill-link-error").textContent = "Choose an expense first."; return; }
  const rows = $("bill-link-allocations").querySelectorAll(".bill-link-alloc-row");
  if (!rows.length) { $("bill-link-error").textContent = "Add at least one allocation."; return; }
  const body = { transactionId: txId };
  let index = 0;
  for (const alloc of billLinkAllocations) {
    if (!alloc.bill || !alloc.amount || Number(alloc.amount) <= 0) {
      $("bill-link-error").textContent = "Every allocation needs a bill and a positive amount.";
      return;
    }
    body["allocationBill" + index] = alloc.bill.billId;
    body["allocationMonth" + index] = alloc.bill.month;
    body["allocationAmount" + index] = Number(alloc.amount).toFixed(2);
    index++;
  }
  const submit = $("bill-link-submit");
  submit.disabled = true;
  try {
    await api("POST", "/api/bills/" + encodeURIComponent(billLinkAllocations[0].bill.billId) + "/link-expense", body);
    $("bill-link-dialog").close();
    hideExceptionBanner();
    await refreshBillsList();
    await refreshBillsSummary();
    await refreshAnalytics();
  } catch (e) {
    $("bill-link-error").textContent = (e.payload ? e.payload.error + " · HTTP " + e.status + ": " : "") + e.message;
  } finally {
    submit.disabled = false;
  }
});

/* ---------- bill shortfall warning on ordinary expenses ---------- */
$("bill-shortfall-back").addEventListener("click", () => {
  billShortfallConfirmed = null;
  $("bill-shortfall-warning").classList.add("hidden");
});
$("bill-shortfall-save").addEventListener("click", () => {

  $("bill-shortfall-warning").classList.add("hidden");
  if (billShortfallSave) {
    const fn = billShortfallSave;
    billShortfallSave = null;
    fn();
  }
});

function showBillShortfallWarning(preview) {
  const box = $("bill-shortfall-warning");
  $("bill-shortfall-text").textContent =
    "Saving this expense would leave you " + fmtRM(preview.projectedShortfall)
    + " short of covering your unpaid bills. Save anyway?";
  box.classList.remove("hidden");
  $("bill-shortfall-back").focus();
}

async function refreshGoals() {
  try {
    const goals = await api("GET", "/api/goals");
    $("tabung-goals").replaceChildren();
    $("tabung-actions").replaceChildren();
    if (!goals.length) $("tabung-goals").append(el("p", {class:"form-hint"}, "No savings goals yet."));
    for (const goal of goals) renderGoal(goal);
  } catch (_) {}
}

function renderGoal(goal) {
  const tile = el("div", {class:"tabung-goal"});
  const ring = svgNodeNSHelper(44, 44);
  ring.setAttribute("aria-label", goal.progressPct + "% saved");
  ring.setAttribute("role", "img");
  ring.append(svgNode("circle", {cx:22, cy:22, r:17, fill:"none", stroke:"var(--border)", "stroke-width":5}),
    svgNode("circle", {cx:22, cy:22, r:17, fill:"none", stroke:"var(--accent-pop)", "stroke-width":5,
      pathLength:100, "stroke-dasharray":goal.progressPct + " 100", transform:"rotate(-90 22 22)", "stroke-linecap":"round"}));
  const label = el("div");
  label.append(el("strong", null, goal.name), el("span", null, fmtRM(goal.saved) + " / " + fmtRM(goal.target)),
    el("small", null, "Due " + goal.deadline));
  tile.append(ring, label);
  $("tabung-goals").append(tile);
  const form = el("form", {class:"tabung-contribute"});
  const amount = el("input", {name:"amount", type:"number", min:"0.01", step:"0.01", required:"", "aria-label":"Amount for " + goal.name, placeholder:"RM"});
  const add = el("button", {type:"submit", class:"btn btn-primary btn-small"}, "Contribute");
  const remove = el("button", {type:"button", class:"btn btn-ghost btn-small"}, "Remove");
  form.append(el("strong", null, goal.name), amount, add, remove);
  const path = "/api/goals/" + encodeURIComponent(goal.id);
  form.addEventListener("submit", event => {
    event.preventDefault();
    saveGoalAction(form, "POST", path + "/contribute", {amount:amount.value});
  });
  remove.addEventListener("click", () => {
    if (confirm("Remove " + goal.name + " and release its reserved money?")) saveGoalAction(form, "DELETE", path);
  });
  $("tabung-actions").append(form);
}

async function saveGoalAction(form, method, path, body) {
  if (form.dataset.pending) return;
  form.dataset.pending = "true";
  const controls = form.querySelectorAll("button, input, select");
  controls.forEach(control => { control.disabled = true; });
  try {
    await api(method, path, body);
    hideExceptionBanner();
    if (form.id === "tabung-form") form.reset();
    await Promise.all([refreshGoals(), refreshAnalytics(), refreshPersistence()]);
  } catch (_) {} finally {
    delete form.dataset.pending;
    controls.forEach(control => { control.disabled = false; });
  }
}

function openNeoBank(task) {
  selectTab("viz");
  const button = Array.from(bankingWorkflows).find(button => button.dataset.bankingTarget === task);
  if (!button) return;
  button.click();
  button.focus({preventScroll:true});
  button.scrollIntoView({block:"center"});
}

function proposalButton(proposal) {
  const button = el("button", {type:"button", class:"btn btn-ghost btn-small assistant-budget-review"},
    proposal.kind === "createBudget" ? "Apply " + proposal.category + " budget" : "Review " + proposal.category + " budget");
  button.addEventListener("click", () => {
    if (proposal.kind === "reviewBudget") {
      reviewBudgetContext(proposal);
      return;
    }
    selectTab("viz");
    $("btn-add-budget").click();
    const form = $("budget-form");
    form.elements.id.value = "B-" + crypto.randomUUID();
    form.elements.category.value = proposal.category;
    form.elements.month.value = proposal.month;
    form.elements.monthlyLimit.value = proposal.monthlyLimit;
    form.elements.alertThresholdPct.value = proposal.alertThresholdPct;
    $("budget-review-context").hidden = false;
    $("budget-review-context").classList.remove("hidden");
    $("budget-review-context").textContent = "Draft from current category spending. Review the amount and save when ready.";
    form.scrollIntoView({block:"center"});
    form.elements.monthlyLimit.focus({preventScroll:true});
  });
  return button;
}

function renderCopilot(answer, citations, proposal) {
  const target = $("copilot-preview");
  const paragraph = el("div", {class:"copilot-answer"});
  paragraph.innerHTML = renderMarkdown(answer);
  target.replaceChildren(paragraph);
  if (citations?.length) {
    const source = $("knowledge-citations").cloneNode(true);
    source.removeAttribute("id");
    target.append(source);
  }
  if (proposal) target.append(proposalButton(proposal));
}

$("open-copilot").addEventListener("click", () => {
  selectTab("ai");
  $("ai-chat-input").focus();
});
$("copilot-form").addEventListener("submit", event => {
  event.preventDefault();
  const input = $("copilot-input");
  const prompt = input.value.trim();
  if (!prompt) return;
  input.value = "";
  selectTab("ai");
  sendChat(prompt, null);
});
$("hero-scan-feed").addEventListener("click", openReviewedFeed);
$("bank-transfer-shortcut").addEventListener("click", event => {
  selectTab("viz");
  openReceipt(event, true, "TRANSFER");
});
document.querySelectorAll("[data-neo-bank]").forEach(button => {
  button.addEventListener("click", () => openNeoBank(button.dataset.neoBank));
});
document.querySelectorAll("[data-neo-open]").forEach(button => {
  button.addEventListener("click", () => {
    selectTab("viz");
    const target = $(button.dataset.neoOpen);
    if (target.tagName === "DETAILS") target.open = true;
    target.scrollIntoView({block:"center"});
    (target.querySelector("summary") || target).focus({preventScroll:true});
  });
});
$("export-ledger").addEventListener("click", async () => {
  const params = transactionParams();
  params.set("format", "csv");
  try {
    const result = await api("GET", "/api/transactions?" + params.toString());
    downloadText(result.csv, "transactions-" + params.get("month") + ".csv", "text/csv");
  } catch (_) {}
});
$("tabung-form").addEventListener("submit", event => {
  event.preventDefault();
  const form = event.currentTarget;
  saveGoalAction(form, "POST", "/api/goals", Object.fromEntries(new FormData(form)));
});
$("ptptn-form").addEventListener("submit", async event => {
  event.preventDefault();
  const form = event.currentTarget;
  const params = new URLSearchParams(new FormData(form));
  $("ptptn-result").textContent = "Calculating…";
  try {
    const result = await api("GET", "/api/loans/ptptn-preview?" + params.toString());
    const data = [
      ["12-month mark from loan end", result.repaymentStarts], ["Total Ujrah", fmtRM(result.fee)],
      ["Total scheduled", fmtRM(result.total)], ["Monthly instalment", fmtRM(result.monthly)],
      ["Settlement balance", fmtRM(result.settlementBalance)], ["Hypothetical 10% discount", fmtRM(result.settlement10)],
      ["Hypothetical 15% discount", fmtRM(result.settlement15)]
    ];
    const figures = el("dl", {class:"ptptn-figures"});
    for (const [label, value] of data) figures.append(el("dt", null, label), el("dd", null, value));
    $("ptptn-result").replaceChildren(figures);
  } catch (error) { $("ptptn-result").textContent = error.message; }
});
document.addEventListener("click", async event => {
  const button = event.target.closest("[data-neo-guide]");
  if (!button || $("neo-guide").open) return;
  const dialog = $("neo-guide");
  const body = $("neo-guide-body");
  $("neo-guide-title").textContent = "Knowledge guide";
  body.textContent = "Loading…";
  dialog.showModal();
  try {
    const doc = await api("GET", "/api/knowledge/document?filename=" + encodeURIComponent(button.dataset.neoGuide));
    $("neo-guide-title").textContent = doc.title || "Knowledge guide";
    body.replaceChildren();
    for (const section of doc.sections || []) {
      const details = el("details");
      details.append(el("summary", null, section.section), el("p", null, section.snippet));
      details.addEventListener("toggle", async () => {
        if (!details.open || details.dataset.loaded) return;
        details.dataset.loaded = "true";
        try {
          const full = await api("GET", "/api/knowledge/document?" + new URLSearchParams({filename:doc.filename, section:section.section}));
          details.lastElementChild.innerHTML = renderMarkdown(full.body || section.snippet);
        } catch (_) { delete details.dataset.loaded; }
      });
      body.append(details);
    }
  } catch (error) { body.textContent = error.message; }
});
boot();
setInterval(refreshAnalytics, 30000); // auto-refresh Tab 2 charts
setInterval(refreshPersistence, 30000);
