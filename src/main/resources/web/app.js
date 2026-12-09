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

/* Inline SVG icons for chat tool calls (decorative, hidden from the a11y tree). */
const ICONS = {
  warn: '<svg viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M10.29 3.86L1.82 18a2 2 0 0 0 1.71 3h16.94a2 2 0 0 0 1.71-3L13.71 3.86a2 2 0 0 0-3.42 0z"/><line x1="12" y1="9" x2="12" y2="13"/><line x1="12" y1="17" x2="12.01" y2="17"/></svg>',
  bulb: '<svg viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M9 18h6"/><path d="M10 22h4"/><path d="M15.09 14c.18-.98.65-1.74 1.41-2.5A4.65 4.65 0 0 0 18 8 6 6 0 0 0 6 8c0 1 .23 2.23 1.5 3.5A4.65 4.65 0 0 1 8.91 14h6.18z"/></svg>',
  gear: '<svg viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><circle cx="12" cy="12" r="3"/><path d="M19.4 15a1.65 1.65 0 0 0 .33 1.82l.06.06a2 2 0 0 1-2.83 2.83l-.06-.06a1.65 1.65 0 0 0-1.82-.33 1.65 1.65 0 0 0-1 1.51V21a2 2 0 0 1-4 0v-.09A1.65 1.65 0 0 0 9 19.4a1.65 1.65 0 0 0-1.82.33l-.06.06a2 2 0 0 1-2.83-2.83l.06-.06a1.65 1.65 0 0 0 .33-1.82 1.65 1.65 0 0 0-1.51-1H3a2 2 0 0 1 0-4h.09A1.65 1.65 0 0 0 4.6 9a1.65 1.65 0 0 0-.33-1.82l-.06-.06a2 2 0 0 1 2.83-2.83l.06.06a1.65 1.65 0 0 0 1.82.33H9a1.65 1.65 0 0 0 1-1.51V3a2 2 0 0 1 4 0v.09a1.65 1.65 0 0 0 1 1.51 1.65 1.65 0 0 0 1.82-.33l.06-.06a2 2 0 0 1 2.83 2.83l-.06.06a1.65 1.65 0 0 0-.33 1.82V9a1.65 1.65 0 0 0 1.51 1H21a2 2 0 0 1 0 4h-.09a1.65 1.65 0 0 0-1.51 1z"/></svg>',
  external: '<svg class="source-ext" viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M18 13v6a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h6"/><path d="M15 3h6v6"/><path d="M10 14L21 3"/></svg>',
  brain: '<svg viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M12 5a3 3 0 1 0-5.997.125 4 4 0 0 0-2.526 5.77 4 4 0 0 0 .556 6.588A4 4 0 1 0 12 18Z"/><path d="M12 5a3 3 0 1 1 5.997.125 4 4 0 0 1 2.526 5.77 4 4 0 0 1-.556 6.588A4 4 0 1 1 12 18Z"/><path d="M12 5v13"/></svg>'
};
const icon = (name) => ICONS[name] || "";

/* Shared icon sprite (same-origin icons.svg). Decorative: pair with an aria-label on the control. */
const ico = (name, cls) => '<svg class="i' + (cls ? " " + cls : "") + '" aria-hidden="true"><use href="icons.svg#i-' + name + '"/></svg>';

const MONTH_NAMES = ["January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December"];
const MONTH_SHORT = MONTH_NAMES.map((m) => m.slice(0, 3));
const WEEKDAY_SHORT = ["Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"];
const parseISODate = (iso) => {
  const p = String(iso || "").slice(0, 10).split("-").map(Number);
  return p.length === 3 && p.every(Number.isFinite) ? new Date(p[0], p[1] - 1, p[2]) : null;
};
const fmtDayHeader = (iso) => {
  const d = parseISODate(iso);
  return d ? WEEKDAY_SHORT[d.getDay()] + " " + d.getDate() + " " + MONTH_SHORT[d.getMonth()] : String(iso || "");
};
const fmtDay = (iso) => {
  const d = parseISODate(iso);
  return d ? d.getDate() + " " + MONTH_SHORT[d.getMonth()] + " " + d.getFullYear() : String(iso || "");
};
const fmtStamp = (value) => {
  const d = value ? new Date(value) : null;
  if (!d || isNaN(d.getTime())) return "";
  return d.getDate() + " " + MONTH_SHORT[d.getMonth()] + " " + d.getFullYear() + ", " +
    String(d.getHours()).padStart(2, "0") + ":" + String(d.getMinutes()).padStart(2, "0");
};
/* Signed money for balances that can be negative: "RM 42.10" or "-RM 42.10". */
const fmtSigned = (n) => (Number(n) < 0 ? "-" : "") + fmtRM(Math.abs(Number(n)));
const prettyType = (t) => {
  const s = String(t || "Account").toLowerCase().replace(/_/g, " ");
  return s.charAt(0).toUpperCase() + s.slice(1);
};
const PROXY_LABEL = { MOBILE: "Mobile", NRIC: "NRIC", ACCOUNT: "Account" };

/* Category palette key and icon (display only; categories are free text on the server). */
function catKey(category, type) {
  if (type === "INCOME") return "income";
  if (type === "TRANSFER") return "transfer";
  const c = String(category || "").trim().toLowerCase();
  if (/^(food|meals?|dining|groceries)/.test(c)) return "food";
  if (/^(bills?|utilit)/.test(c)) return "bills";
  if (/^(transport|travel|commute)/.test(c)) return "transport";
  if (/^(entertainment|games?|leisure|fun)/.test(c)) return "ent";
  return "other";
}
const CAT_ICONS = { food: "utensils", bills: "bolt", transport: "bus", ent: "movie", income: "arrow-down-left", transfer: "arrows-left-right", other: "tag" };
const catIcon = (key) => CAT_ICONS[key] || "tag";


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

function fieldHost(field) {
  const wrap = field.closest(".field-prefix");
  return wrap ? wrap.parentElement : field.parentElement;
}

function showFieldError(field) {
  clearFieldError(field);
  const host = fieldHost(field);
  if (!host) return;
  const msg = el("p", { class: "field-error", role: "alert" }, fieldMessage(field));
  field.setAttribute("aria-invalid", "true");
  host.appendChild(msg);
}

function clearFieldError(field) {
  field.removeAttribute("aria-invalid");
  const host = fieldHost(field);
  if (!host) return;
  const existing = host.querySelectorAll(":scope > .field-error");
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
  return linkTransactionIds(html);
}

/* Transaction IDs in an answer (seed IDs like T008, or generated UUIDs) become buttons that open
   the entry in History, so an answer can be traced back to the ledger. Runs on escaped HTML and
   skips tags, links and code blocks. The click is handled once, on the chat log, via revealTransaction. */
const TX_ID_PATTERN = /\b(T\d{3,}|(?:T-)?[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})\b/g;
function linkTransactionIds(html) {
  let skip = 0;
  return html.split(/(<[^>]+>)/).map((part) => {
    if (part.charAt(0) === "<") {
      if (/^<(a|pre)\b/i.test(part)) skip++;
      else if (/^<\/(a|pre)>/i.test(part)) skip = Math.max(0, skip - 1);
      return part;
    }
    return skip ? part : part.replace(TX_ID_PATTERN,
      '<button type="button" class="tx-ref" data-tx-id="$1" title="Show $1 in History">$1</button>');
  }).join("");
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
  const title = [className || "Error", status ? "HTTP " + status : ""].filter(Boolean).join(" · ");
  $("exception-banner-text").innerHTML = `<strong class="exc-banner__title">${esc(title)}</strong>${esc(message)}`;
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
    const counts = ["account", "transaction", "budget", "loan", "payee", "savedBill", "link"]
      .filter((k) => s[k + "s"] != null)
      .map((k) => {
        const one = k === "savedBill" ? "saved bill" : (k === "link" ? "linked account" : k);
        const many = k === "savedBill" ? "saved bills" : (k === "link" ? "linked accounts" : one + "s");
        return s[k + "s"] + " " + (Number(s[k + "s"]) === 1 ? one : many);
      });
    const saved = fmtStamp(s.lastSave || s.lastSaveTime);
    const loaded = fmtStamp(s.lastLoad);
    const head = saved ? "Saved " + saved : (loaded ? "Loaded " + loaded : "Not saved yet");
    t.textContent = [head].concat(counts).join(" · ") + (s.lastSaveError ? " · lastSaveError: " + s.lastSaveError : "");
    t.title = t.textContent;
    const sum = $("persistence-summary");
    sum.textContent = s.lastSaveError ? "Save failed" : head;
    sum.title = t.textContent;
    bar.classList.toggle("err", !!s.lastSaveError);
    bar.classList.toggle("ok", !s.lastSaveError);
  } catch (e) {
    t.textContent = "Persistence: unavailable (backend offline?)";
    const sum = $("persistence-summary");
    sum.textContent = "Backend offline";
    sum.title = t.textContent;
    bar.classList.add("err");
    bar.classList.remove("ok");
  }
}
$("btn-reload-data").addEventListener("click", async () => {
  try {
    await api("POST", "/api/system/reload", {});
    hideExceptionBanner();
    await refreshAll();
  } catch (e) { /* banner already shown by api() */ }
});

/* Sidebar status chip: the button opens a small panel with the full counts and Reload. */
function setPersistencePanel(open) {
  $("persistence-panel").hidden = !open;
  $("persistence-toggle").setAttribute("aria-expanded", open ? "true" : "false");
}
$("persistence-toggle").addEventListener("click", () => setPersistencePanel($("persistence-panel").hidden));
document.addEventListener("click", (event) => {
  if (!$("persistence-panel").hidden && !event.target.closest("#persistence-bar")) setPersistencePanel(false);
});
document.addEventListener("keydown", (event) => {
  if (event.key === "Escape" && !$("persistence-panel").hidden) { setPersistencePanel(false); $("persistence-toggle").focus(); }
});

/* ---------------- tabs & pages ---------------- */
/* Phone layout breakpoint; keep in step with the "Phone layout" section of styles.css. */
const PHONE_QUERY = "(max-width: 760px)";
function isPhoneLayout() { return window.matchMedia(PHONE_QUERY).matches; }
/* Phones: mark body.keyboard-open while the on-screen keyboard is up (a text field has focus and
   the viewport has shrunk), so the bottom bar can step aside. styles.css reads the class. */
(function watchPhoneKeyboard() {
  let fullHeight = 0, lastWidth = 0;
  const textField = (n) => n && (n.tagName === "TEXTAREA" || (n.tagName === "INPUT" && !/^(checkbox|radio|button|submit|reset|range|color|file)$/i.test(n.type)));
  function update() {
    const h = window.visualViewport ? window.visualViewport.height : window.innerHeight;
    if (window.innerWidth !== lastWidth) { lastWidth = window.innerWidth; fullHeight = h; }
    fullHeight = Math.max(fullHeight, h);
    const open = isPhoneLayout() && textField(document.activeElement) && h < fullHeight - 120;
    document.body.classList.toggle("keyboard-open", open);
  }
  (window.visualViewport || window).addEventListener("resize", update);
  window.addEventListener("resize", update);
  document.addEventListener("focusin", () => setTimeout(update, 300));
  document.addEventListener("focusout", () => setTimeout(update, 300));
  update();
})();
/* Composer focus: on phones move focus to the Chat tab instead, so the keyboard opens only on a tap. */
/* On phones the assistant is a full sheet over the page: when the person picks a page (bar tab,
   More menu item, a transaction link), close the sheet so that page shows. Not called on restore. */
function closeAssistantSheetOnPhone() {
  if (isPhoneLayout() && !$("assistant-window").hidden) closeAssistant({ noFocus: true });
}
function focusComposer() { $(isPhoneLayout() ? "atab-chat" : "ai-chat-input").focus(); }
const TAB_ORDER = ["viz", "banking", "history"];
const PAGE_KEYS = ["viz", "banking", "history", "accounts", "insights", "demos"];
const MENU_ITEMS = ["menu-accounts", "menu-budgets", "menu-insights", "menu-loans", "menu-officer", "menu-demos"];
const DESTS = {
  overview: { tab: "viz", label: "Overview" },
  transactions: { tab: "history", label: "Transactions" },
  accounts: { tab: "accounts", label: "Accounts" },
  budgets: { tab: "accounts", label: "Budgets" },
  payments: { tab: "banking", label: "Payments", task: "cash" },
  insights: { tab: "insights", label: "Insights" },
  loans: { tab: "banking", label: "Loans", task: "loans" },
  officer: { tab: "banking", label: "Bank officer", task: "officer" },
  demos: { tab: "demos", label: "Demo tools" }
};
const TAB_DEST = { viz: "overview", history: "transactions", accounts: "accounts", banking: "payments", insights: "insights", demos: "demos" };
const TASK_DEST = { cash: "payments", bills: "payments", payees: "payments", duitnow: "payments", loans: "loans", loanapply: "loans", loanpay: "loans", officer: "officer" };
const BAR_TAB = { overview: "viz", payments: "banking", transactions: "history" };
let goingTo = false;
/* Marks which page each navigation control points at: the sidebar link, the bar tab,
   the More menu item, the title of the shared Accounts/Budgets page. */
function markDest(dest) {
  document.body.dataset.dest = dest;
  document.querySelectorAll(".side-link").forEach((b) => {
    if (b.dataset.dest === dest) b.setAttribute("aria-current", "page");
    else b.removeAttribute("aria-current");
  });
  const shownTask = (() => { const t = $("banking-task").value; return t === "payees" ? "duitnow" : t; })();
  document.querySelectorAll(".side-sublink").forEach((b) => {
    if (DESTS[dest].tab === "banking" && b.dataset.dest === dest && b.dataset.task === shownTask) b.setAttribute("aria-current", "true");
    else b.removeAttribute("aria-current");
  });
  document.querySelectorAll(".tab-btn").forEach((b) => {
    const on = b.dataset.tab === BAR_TAB[dest];
    b.classList.toggle("active", on);
    b.setAttribute("aria-selected", on ? "true" : "false");
    b.tabIndex = on ? 0 : (BAR_TAB[dest] ? -1 : (b.id === "tab-btn-viz" ? 0 : -1));
  });
  const moreBtn = $("btn-more");
  if (moreBtn) moreBtn.classList.toggle("is-active", !BAR_TAB[dest]);
  document.querySelectorAll(".more-menu__item").forEach((item) => {
    if (item.dataset.dest === dest) item.setAttribute("aria-current", "page");
    else item.removeAttribute("aria-current");
  });
  if (DESTS[dest].tab === "banking") {
    $("banking-page-title").textContent = DESTS[dest].label;
  }
  if (dest === "accounts" || dest === "budgets") {
    $("accounts-page-title").textContent = dest === "accounts" ? "Accounts" : "Budgets";
    $("accounts-page-sub").textContent = dest === "accounts"
      ? "Open or close accounts and see what each one holds."
      : "Monthly limits by category. Each one repeats every month until a newer one for the same category starts.";
  }
  document.title = DESTS[dest].label + " · Campus Ledger";
  try { sessionStorage.setItem("campus-dest", dest); } catch (_) {}
  if (DESTS[dest].tab === "banking") { try { sessionStorage.setItem("campus-task", $("banking-task").value); } catch (_) {} }
}
function goTo(dest, opts) {
  const d = DESTS[dest] ? dest : "overview";
  const def = DESTS[d];
  goingTo = true;
  try {
    selectTab(def.tab);
    if (def.task && TASK_DEST[$("banking-task").value] !== d) setBankingTask(def.task);
  } finally {
    goingTo = false;
  }
  markDest(d);
  if (!(opts && opts.keepAssistant)) closeAssistantSheetOnPhone();
  if (!(opts && opts.noFocus)) {
    const h1 = document.querySelector("#tab-" + def.tab + " h1");
    if (h1) h1.focus();
  }
}
document.querySelectorAll(".tab-btn").forEach((btn) => {
  btn.addEventListener("click", () => { goTo(btn.dataset.dest, { noFocus: true }); });
  btn.addEventListener("keydown", (event) => {
    if (!["ArrowLeft", "ArrowRight", "Home", "End"].includes(event.key)) return;
    event.preventDefault();
    const n = TAB_ORDER.length;
    const i = TAB_ORDER.indexOf(btn.dataset.tab);
    const next = event.key === "Home" ? 0
      : event.key === "End" ? n - 1
      : event.key === "ArrowRight" ? (i + 1) % n
      : (i - 1 + n) % n;
    const name = TAB_ORDER[next];
    goTo(TAB_DEST[name], { noFocus: true, keepAssistant: true });
    $("tab-btn-" + name).focus();
  });
});

/* Selects any of the six pages. The three tab buttons stay a tablist; a menu page
   leaves no tab selected but keeps Overview reachable in the roving order. */
function selectTab(name) {
  const page = PAGE_KEYS.includes(name) ? name : "viz";
  if (page !== "banking") { clearScheduledBillPayment(); closeAddBill(); }
  // A new page starts at its top on phones, like an app's tab bar.
  if (isPhoneLayout() && document.body.dataset.tab !== page) window.scrollTo({ top: 0, behavior: "instant" });
  try { sessionStorage.setItem("campus-tab", page); } catch (_) {}
  document.body.dataset.tab = page;
  document.querySelectorAll(".tab-panel").forEach((p) => {
    p.classList.toggle("active", p.id === "tab-" + page);
    p.hidden = p.id !== "tab-" + page;
  });
  // Deferred so the persona code's `let personaActive` is initialised when selectTab runs early.
  setTimeout(() => {
    if (page === "insights") reportDemoSeen("insights");
    if (page === "demos" && personaActive) refreshDirector();
  }, 0);
  if (!goingTo) markDest(page === "banking" ? (TASK_DEST[$("banking-task").value] || "payments") : TAB_DEST[page]);
}

/* ---------- three-dot more menu ---------- */
let moreOpen = false;
function menuItems() { return MENU_ITEMS.map((id) => $(id)); }
function menuFocus(dir) {
  const items = menuItems();
  const i = items.indexOf(document.activeElement);
  const next = i < 0 ? (dir > 0 ? 0 : items.length - 1)
    : dir > 0 ? (i + 1) % items.length : (i - 1 + items.length) % items.length;
  items[next].focus();
}
function setMoreMenu(open) {
  moreOpen = open;
  $("more-menu").hidden = !open;
  $("btn-more").setAttribute("aria-expanded", open ? "true" : "false");
}
function closeMoreMenu(returnFocus) {
  if (!moreOpen) return;
  setMoreMenu(false);
  if (returnFocus) $("btn-more").focus();
}
function chooseMoreItem(item) {
  setMoreMenu(false);
  goTo(item.dataset.dest);
}
const moreBtn = $("btn-more");
moreBtn.addEventListener("click", () => {
  if (moreOpen) { closeMoreMenu(true); return; }
  setMoreMenu(true);
  menuFocus(1);
});
document.querySelectorAll(".side-link").forEach((b) => b.addEventListener("click", () => goTo(b.dataset.dest)));
document.querySelectorAll(".side-sublink").forEach((b) => b.addEventListener("click", () => { goTo(b.dataset.dest); setBankingTask(b.dataset.task); }));
document.querySelector(".sidebar__brand").addEventListener("click", (e) => { e.preventDefault(); goTo("overview"); });
moreBtn.addEventListener("keydown", (event) => {
  if (event.key === "ArrowDown" || event.key === "ArrowUp") {
    event.preventDefault();
    if (!moreOpen) { setMoreMenu(true); menuFocus(event.key === "ArrowDown" ? 1 : -1); }
  }
});
$("more-menu").addEventListener("keydown", (event) => {
  if (!moreOpen) return;
  if (event.key === "ArrowDown" || event.key === "ArrowUp") { event.preventDefault(); menuFocus(event.key === "ArrowDown" ? 1 : -1); }
  else if (event.key === "Home") { event.preventDefault(); menuItems()[0].focus(); }
  else if (event.key === "End") { event.preventDefault(); menuItems()[menuItems().length - 1].focus(); }
  else if (event.key === "Escape") { event.preventDefault(); closeMoreMenu(true); }
  else if (event.key === "Tab") { setMoreMenu(false); }
});
const appbarMoreWrap = document.querySelector(".appbar__more");
if (appbarMoreWrap) {
  appbarMoreWrap.addEventListener("focusout", (event) => {
    if (event.relatedTarget && !appbarMoreWrap.contains(event.relatedTarget)) setMoreMenu(false);
  });
}
document.querySelectorAll(".more-menu__item").forEach((item) => {
  item.addEventListener("click", () => chooseMoreItem(item));
});
document.addEventListener("click", (event) => {
  if (!moreOpen) return;
  if (event.target.closest(".appbar__more")) return;
  setMoreMenu(false);
});

/* ---------- cross-page links ---------- */
$("btn-goto-accounts").addEventListener("click", () => goTo("accounts"));
$("btn-goto-history").addEventListener("click", () => goTo("transactions"));

/* ============================================================
   TAB 1 — Assistant (minimal AI-chat layout + notices sidebar)
   ============================================================ */
const chatLog = $("chat-log");
/* A transaction ID in an answer opens that entry in History (on phones this also closes the sheet). */
chatLog.addEventListener("click", (event) => {
  const ref = event.target.closest(".tx-ref");
  if (ref) revealTransaction(ref.dataset.txId);
});
const chatEmpty = $("chat-empty");

/* Empty state shows the heading, composer and suggestion tiles; any message replaces it. */
function syncEmptyState() {
  const empty = !chatLog.querySelector(".chat-msg");
  chatEmpty.hidden = !empty;
  if (typeof updateComposerPlaceholder === "function") updateComposerPlaceholder();
}
/* True when the chat log is pinned near its bottom; measured BEFORE the DOM grows. */
function isNearBottom() {
  return chatLog.scrollHeight - chatLog.scrollTop - chatLog.clientHeight <= 80;
}
/* Follows the stream only when the chat panel is on screen and the reader was already pinned. */
function scrollChatToEnd(force, pinned) {
  if ($("assistant-window").hidden || $("apanel-chat").hidden) return;
  if (!force && !pinned) return;
  chatLog.scrollTop = chatLog.scrollHeight;
}

function pushMsg(role, html, pageLabel) {
  const wrap = el("div", { class: "chat-msg " + role });
  if (role === "user" && pageLabel) {
    const from = el("div", { class: "msg-from" });
    from.innerHTML = ico("file-text") + "<span>Asked from " + esc(pageLabel) + "</span>";
    wrap.appendChild(from);
  }
  const body = el("div", { class: "msg-body" });
  body.innerHTML = html;
  wrap.appendChild(body);
  chatLog.appendChild(wrap);
  syncEmptyState();
  return wrap;
}

/* ---------- tool rows (shared by the folded turn line and the sidebar) ---------- */
function toolParts(a) {
  const full = String(a.tool || a.name || "tool");
  const m = full.match(/^mcp__(.+?)__(.+)$/);
  return m ? { server: m[1], name: m[2] } : { server: a.server || "", name: full };
}
const fmtDur = (ms) => (typeof ms === "number" && ms >= 0 ? (ms / 1000).toFixed(1) + "s" : "");
function toolState(a) {
  const s = a.status || (a.isError ? "error" : "done");
  if (s === "running") return "running";
  return s === "error" || a.isError ? "failed" : "done";
}
const TOOL_ICON = { done: "circle-check", running: "loader", failed: "circle-x" };
const TOOL_STATE_LABEL = { done: "Done", running: "Running", failed: "Failed" };
function toolRowHtml(a) {
  const st = toolState(a);
  const p = toolParts(a);
  const full = String(a.tool || a.name || p.name);
  const dur = fmtDur(a.durationMs);
  return '<span class="tool-st tool-st--' + st + '">' + ico(TOOL_ICON[st], st === "running" ? "i-spin" : "") +
    '<span class="sr-only">' + TOOL_STATE_LABEL[st] + '</span></span>' +
    '<span class="tool-main"><span class="tool-name ellipsis" title="' + esc(full) + '">' + esc(p.name) + '</span>' +
    (p.server ? '<span class="tool-server ellipsis" title="' + esc(p.server) + '">' + esc(p.server) + '</span>' : "") + '</span>' +
    '<span class="tool-dur num">' + (st === "running" ? "running" : esc(dur)) + '</span>';
}
const normTools = (actions) => (actions || []).filter(Boolean).map((a) => (typeof a === "string" ? { tool: a } : a));

/* Pretty-print a tool's args/result for display only (JSON text is re-indented; anything else shows as sent). */
function prettyJson(v) {
  if (v == null || v === "") return "";
  if (typeof v !== "string") {
    try { return JSON.stringify(v, null, 2); } catch (_) { return String(v); }
  }
  try { return JSON.stringify(JSON.parse(v), null, 2); } catch (_) { return v; }
}
/* One tool row in the expanded fold: a <details> with the args and result when there are any. */
function toolDetailHtml(a, idx) {
  const args = prettyJson(a.args);
  const result = prettyJson(a.result);
  const hasArgs = args && args !== "{}";
  if (!hasArgs && !result) return '<li class="tool-row">' + toolRowHtml(a) + '</li>';
  const key = String(a.toolCallId || idx);
  return '<li class="tool-item"><details class="tool-det" data-key="' + esc(key) + '">' +
    '<summary class="tool-row">' + toolRowHtml(a) + ico("chevron-down", "tool-chev") + '</summary><div class="tool-det__body">' +
    (hasArgs ? '<p class="fold-label">Arguments</p><pre class="tool-pre">' + esc(args) + '</pre>' : "") +
    (result ? '<p class="fold-label">Result</p><pre class="tool-pre">' + esc(result) + '</pre>' : "") +
    '</div></details></li>';
}

function renderToolActions(actions) {
  const ul = $("mcp-activity");
  ul.innerHTML = "";
  const list = normTools(actions);
  setCount("tool-count", list.length);
  if (!list.length) {
    ul.appendChild(el("li", { class: "side-empty" }, "No tools used yet."));
    return;
  }
  list.forEach((a) => {
    const li = el("li", { class: "tool-row" });
    li.innerHTML = toolRowHtml(a);
    ul.appendChild(li);
  });
}

function setCount(id, n) {
  const b = $(id);
  b.textContent = String(n);
  b.hidden = !n;
}

/* ---------- mode badge ---------- */
function setModeBadge(mode, live) {
  const cleaned = String(mode || "").replace(/\bRAG\b/gi, "Knowledge").trim();
  const label = live === true ? "Live" : cleaned || (live === false ? "Offline" : "unknown");
  const cls = live === true ? "mode-live" : live === false ? "mode-offline" : "mode-unknown";
  ["ai-mode-badge"].forEach((id) => {
    const badge = $(id);
    if (!badge) return;
    badge.className = "mode-badge mode-badge--ink " + cls;
    const lab = badge.querySelector(".mode-label");
    if (lab) lab.textContent = label;
    badge.title = cleaned || "AI engine mode";
  });
}

/* ---------- AI service error panel (backend fails fast; AI errors surface here) ---------- */
const AI_SETUP_HINT = "To fix this, set <code>ILMU_API_KEY</code> to your ilmu.ai key in <code>.env</code> (Docker Compose) or in <code>config.txt</code> (running Java directly), then restart the server.";
let aiKeyConfigured = null;
const AI_FAILURE_HINT = "The AI service failed for this request. Check that the <code>pi</code> CLI is installed and see the server log, then try again.";
function isKeyMissingMessage(message) { return /ILMU_API_KEY is not configured/i.test(String(message || "")); }
function showAiErrorPanel(errName, message) {
  const body = $("ai-error-panel-body");
  const name = errName ? '<code class="ai-error-code">' + esc(errName) + '</code> ' : "";
  body.innerHTML = '<p>' + name + esc(message || "The AI service could not be reached.") + '</p><p>' + ((aiKeyConfigured === false || isKeyMissingMessage(message)) ? AI_SETUP_HINT : AI_FAILURE_HINT) + '</p>';
  $("ai-error-panel").hidden = false;
}
function hideAiErrorPanel() { $("ai-error-panel").hidden = true; }

/* ---------- sources (citations arrive as "source|title|url" strings or objects) ---------- */
function parseCitations(citations) {
  return (citations || []).filter(Boolean).map((c) => {
    if (typeof c === "string") {
      const p = c.split("|").map((s) => s.trim());
      if (p.length >= 2) return { name: p[1] || p[0], sub: p[0], url: p[2] || "" };
      return { name: c, sub: "", url: "" };
    }
    const sub = [c.source || c.file || c.filename || "", c.section || ""].filter(Boolean).join(" · ");
    return { name: c.title || c.passage || c.source || "knowledge", sub, url: String(c.url || c.link || "") };
  });
}

function renderCitations(sources) {
  const ol = $("knowledge-citations");
  ol.innerHTML = "";
  setCount("source-count", sources.length);
  if (!sources.length) {
    ol.appendChild(el("li", { class: "side-empty" }, "Sources appear after an answer that cites the guides."));
    return;
  }
  sources.forEach((s, i) => {
    const li = el("li", { class: "source-row", id: "source-" + (i + 1) });
    const nameHtml = /^https?:\/\//i.test(s.url || "")
      ? '<span class="source-name"><a class="source-link" href="' + esc(s.url) + '" target="_blank" rel="noopener noreferrer" title="' + esc(s.url) + '"><span class="ellipsis">' + esc(s.name) + '</span>' + icon("external") + '</a></span>'
      : '<span class="source-name ellipsis" title="' + esc(s.name) + '">' + esc(s.name) + '</span>';
    li.innerHTML = '<span class="source-n num">' + (i + 1) + '</span><span class="source-main">' +
      nameHtml +
      (s.sub ? '<span class="source-sub ellipsis muted" title="' + esc(s.sub) + '">' + esc(s.sub) + '</span>' : "") + '</span>';
    ol.appendChild(li);
  });
}

/* Inline [n] markers become superscripts; with no inline positions, markers follow the last paragraph. */
function withCiteMarkers(html, raw, sources) {
  if (!sources.length) return html;
  if (/\[\d{1,2}\]/.test(raw)) {
    return html.replace(/\[(\d{1,2})\](?!\()/g, (m, n) => (+n >= 1 && +n <= sources.length
      ? '<sup class="cite" title="' + esc(sources[+n - 1].name) + '">[' + n + ']</sup>' : m));
  }
  const marks = sources.map((s, i) => '<sup class="cite" title="' + esc(s.name) + '">[' + (i + 1) + ']</sup>').join(" ");
  return html + '<p class="cite-line">' + marks + '</p>';
}

/* ---------- one assistant turn: folded activity line, unboxed answer, action row ---------- */
function newAssistantTurn() {
  const wrap = el("div", { class: "chat-msg assistant" });
  const fold = el("div", { class: "turn-fold" });
  const btn = el("button", { type: "button", class: "fold-btn", "aria-expanded": "false" });
  btn.innerHTML = '<span class="fold-ico"></span><span class="fold-text"></span>' + ico("chevron-down", "fold-chev");
  const panel = el("div", { class: "fold-body" });
  panel.hidden = true;
  btn.addEventListener("click", () => {
    const open = panel.hidden;
    panel.hidden = !open;
    btn.setAttribute("aria-expanded", open ? "true" : "false");
  });
  fold.appendChild(btn);
  fold.appendChild(panel);
  const body = el("div", { class: "msg-body" });
  wrap.appendChild(fold);
  wrap.appendChild(body);
  chatLog.appendChild(wrap);
  syncEmptyState();
  return { wrap, fold, btn, panel, body };
}

function renderFold(t, s) {
  const tools = normTools(s.tools);
  const n = tools.length;
  const plural = n === 1 ? "tool" : "tools";
  const running = tools.find((a) => toolState(a) === "running");
  let text = "";
  let state = "";
  if (s.failed) {
    state = "failed";
    text = "Request failed" + (n ? " · " + n + " " + plural + " used" : "");
  } else if (s.streaming) {
    state = "running";
    if (running) {
      const nm = toolParts(running).name;
      text = /^(search_knowledge|get_document)$/.test(nm) ? "Searching the guides…" : nm + "…";
    } else {
      text = n ? "Used " + n + " " + plural + "…" : (s.writing ? "Writing answer…" : "Thinking…");
    }
  } else {
    const parts = [];
    if (n) parts.push("Used " + n + " " + plural);
    if (n || s.thinking) parts.push("thought for " + s.secs + "s");
    text = parts.join(" · ");
  }
  t.fold.hidden = !text;
  t.fold.dataset.state = state;
  t.btn.querySelector(".fold-ico").innerHTML = state ? ico(state === "failed" ? "circle-x" : "loader", state === "running" ? "i-spin" : "") : "";
  t.btn.querySelector(".fold-text").textContent = text;
  let inner = "";
  if (n) inner += '<ul class="tool-list">' + tools.map((a, i) => toolDetailHtml(a, i)).join("") + '</ul>';
  if (s.thinking) inner += '<p class="fold-label">Thinking</p><pre class="fold-thinking">' + esc(s.thinking) + '</pre>';
  // The fold re-renders while streaming; keep any tool rows the reader already opened.
  const openKeys = Array.from(t.panel.querySelectorAll("details[open]")).map((d) => d.dataset.key);
  t.panel.innerHTML = inner;
  t.panel.querySelectorAll("details.tool-det").forEach((d) => { if (openKeys.indexOf(d.dataset.key) >= 0) d.open = true; });
}

function prevUserPrompt(wrap) {
  let n = wrap.previousElementSibling;
  while (n) {
    if (n.classList.contains("user")) return n.dataset.prompt || "";
    n = n.previousElementSibling;
  }
  return "";
}

function addMsgActions(wrap, raw) {
  const old = wrap.querySelector(".msg-actions");
  if (old) old.remove();
  const row = el("div", { class: "msg-actions" });
  if (raw) {
    const copy = el("button", { type: "button", class: "icon-btn", "aria-label": "Copy answer", title: "Copy answer" });
    copy.innerHTML = ico("copy");
    copy.addEventListener("click", async () => {
      try {
        await navigator.clipboard.writeText(raw);
        copy.innerHTML = ico("check");
        copy.setAttribute("aria-label", "Copied");
        setTimeout(() => { copy.innerHTML = ico("copy"); copy.setAttribute("aria-label", "Copy answer"); }, 1500);
      } catch (_) { /* clipboard blocked: nothing to do */ }
    });
    row.appendChild(copy);
  }
  const regen = el("button", { type: "button", class: "icon-btn", "aria-label": "Regenerate answer", title: "Regenerate answer" });
  regen.innerHTML = ico("refresh");
  regen.addEventListener("click", () => {
    const p = prevUserPrompt(wrap);
    if (p) sendChat(p);
  });
  row.appendChild(regen);
  wrap.appendChild(row);
}

/* ---------- chat persistence: up to 10 named conversations (sessionStorage) ---------- */
const CHATS_KEY = "campus-chats";
const ACTIVE_CHAT_KEY = "campus-chat-active";
const OLD_CHAT_KEY = "campus-chat";
const MAX_CONVERSATIONS = 10;
const MAX_CHAT_HISTORY = 24;
let chatHistory = [];      // items of the active conversation: {role, content, page}
let activeChatId = "";     // "" while no conversation has been saved yet

function currentPageLabel() {
  const k = document.body.dataset.tab || "viz";
  return (PAGE_PRESETS[k] || PAGE_PRESETS.viz).label;
}
function chatTitleOf(items) {
  const first = (items || []).find((m) => m && m.role === "user");
  const t = String(first ? first.content : "").trim();
  return t.length > 60 ? t.slice(0, 59) + "\u2026" : (t || "New chat");
}
function loadStoredChats() {
  let list = [];
  try { const raw = sessionStorage.getItem(CHATS_KEY); const p = raw ? JSON.parse(raw) : null; if (Array.isArray(p)) list = p; } catch (_) {}
  return list.filter((c) => c && typeof c === "object" && Array.isArray(c.items));
}
function storeChats(list) {
  try {
    let trimmed = list.slice(0, MAX_CONVERSATIONS);
    while (true) {
      try {
        if (trimmed.length) sessionStorage.setItem(CHATS_KEY, JSON.stringify(trimmed));
        else sessionStorage.removeItem(CHATS_KEY);
        return;
      } catch (_) {
        if (!trimmed.length) return;
        trimmed = trimmed.slice(0, trimmed.length - 1);
      }
    }
  } catch (_) {}
}
function setActiveChatId(id) {
  activeChatId = id || "";
  try {
    if (activeChatId) sessionStorage.setItem(ACTIVE_CHAT_KEY, activeChatId);
    else sessionStorage.removeItem(ACTIVE_CHAT_KEY);
  } catch (_) {}
}
/* Saves the current conversation (if it has messages) and keeps the list newest-first. */
function saveCurrentChat() {
  if (!chatHistory.length) return;
  const list = loadStoredChats();
  const id = activeChatId || ("chat-" + Date.now() + "-" + Math.floor(Math.random() * 1e6));
  const idx = list.findIndex((c) => c.id === id);
  const entry = {
    id,
    title: chatTitleOf(chatHistory),
    page: currentPageLabel(),
    updated: Date.now(),
    items: chatHistory.map((m) => ({ role: m.role, content: m.content, page: m.page || "" }))
  };
  if (idx >= 0) list[idx] = entry; else list.unshift(entry);
  list.sort((a, b) => (b.updated || 0) - (a.updated || 0));
  storeChats(list);
  setActiveChatId(id);
}
function saveChatHistory() { saveCurrentChat(); } // kept name: called after each turn

function renderChatItems(items) {
  chatLog.querySelectorAll(".chat-msg").forEach((n) => n.remove());
  (items || []).forEach((m) => {
    const wrap = pushMsg(m.role, m.role === "user" ? esc(m.content) : renderMarkdown(m.content), m.page || "");
    wrap.classList.add("restored");
    if (m.role === "user") wrap.dataset.prompt = m.content;
    else addMsgActions(wrap, m.content);
  });
  syncEmptyState();
  chatLog.scrollTop = chatLog.scrollHeight;
}

/* Loads the active conversation, migrating a legacy single-chat key once. */
function restoreChatHistory() {
  migrateOldChatKey();
  let list = loadStoredChats();
  let activeId = "";
  try { activeId = sessionStorage.getItem(ACTIVE_CHAT_KEY) || ""; } catch (_) {}
  let entry = list.find((c) => c.id === activeId);
  if (!entry) return;
  activeChatId = entry.id;
  chatHistory = entry.items.map((m) => ({ role: m.role, content: m.content, page: m.page || "" }));
  renderChatItems(chatHistory);
}
function migrateOldChatKey() {
  let raw = null;
  try { raw = sessionStorage.getItem(OLD_CHAT_KEY); } catch (_) { return; }
  if (raw == null) return;
  try { sessionStorage.removeItem(OLD_CHAT_KEY); } catch (_) {}
  let items = null;
  try {
    const parsed = JSON.parse(raw);
    if (Array.isArray(parsed) && parsed.every((m) => m && typeof m === "object" &&
        (m.role === "user" || m.role === "assistant") && typeof m.content === "string")) {
      items = parsed.slice(-MAX_CHAT_HISTORY);
    }
  } catch (_) {}
  if (!items || !items.length) return;
  const list = loadStoredChats();
  const entry = { id: "chat-migrated", title: chatTitleOf(items), page: "", updated: Date.now(), items };
  list.unshift(entry);
  storeChats(list);
  setActiveChatId(entry.id);
}
/* ---------- sending ---------- */
async function sendChat(prompt) {
  const input = $("ai-chat-input");
  const send = $("ai-chat-send");
  if (send.disabled) return; // one stream at a time: extra sends are ignored, not queued
  input.value = "";
  autosizeComposer();
  send.disabled = true;
  $("btn-new-chat").disabled = true;
  $("btn-chat-history").disabled = true;
  closeChatHistoryMenu();
  const askedPersona = personaActive;
  const pageLabel = currentPageLabel();
  const userMsg = pushMsg("user", esc(prompt), pageLabel);
  userMsg.dataset.prompt = prompt;
  const turn = newAssistantTurn();
  scrollChatToEnd(true);

  const liveTools = [];
  let liveThinking = "";
  let liveText = "";
  let donePayload = null;
  let streamError = null;
  const t0 = Date.now();
  let tText = 0;
  const secs = () => Math.max(1, Math.round(((tText || Date.now()) - t0) / 1000));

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

  const renderLive = (streaming, failed) => {
    const pinned = isNearBottom();
    renderFold(turn, { tools: liveTools, thinking: liveThinking, streaming, failed, secs: secs(), writing: !!liveText });
    turn.body.innerHTML = liveText
      ? renderMarkdown(liveText) + (streaming ? '<span class="stream-cursor" aria-hidden="true">▍</span>' : "")
      : "";
    scrollChatToEnd(false, pinned);
  };

  try {
    renderToolActions([]);
    renderCitations([]);
    renderLive(true, false);
    const res = await fetch(API_BASE + "/api/ai/chat/stream", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ prompt: prompt, history: chatHistory.map(({ role, content }) => ({ role, content })) })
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
        streamError = payload;
        const keyMissing = isKeyMissingMessage(payload.message);
        if (keyMissing) aiKeyConfigured = false;
        showExceptionBanner(payload.error || "AIServiceException", keyMissing ? 503 : 502, payload.message || "AI service error.");
        showAiErrorPanel(payload.error, payload.message || "");
        setModeBadge(aiKeyConfigured === false ? "API key missing" : "AI error", false);
      } else if (evType === "thinking_delta") {
        liveThinking += payload.delta || "";
        renderLive(true, false);
      } else if (evType === "tool_start") {
        upsertTool(payload, "running");
        renderLive(true, false);
      } else if (evType === "tool_update") {
        upsertTool(payload, "running");
        renderLive(true, false);
      } else if (evType === "tool_end") {
        upsertTool(payload, payload.isError ? "error" : "done");
        renderLive(true, false);
      } else if (evType === "text_delta") {
        if (!tText) tText = Date.now();
        liveText += payload.delta || "";
        renderLive(true, false);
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
    if (streamError) {
      const aiErr = new Error(streamError.message || "AI service error.");
      aiErr.aiPanelShown = true;
      throw aiErr;
    }
    if (!donePayload) throw new Error("The answer stream ended early.");
    if (donePayload.error) {
      showExceptionBanner(donePayload.error, 503, "The AI service returned an error for this request.");
      showAiErrorPanel(donePayload.error, "The AI service returned an error for this request.");
      const aiErr = new Error(donePayload.error);
      aiErr.aiPanelShown = true;
      throw aiErr;
    }

    const r = donePayload;
    const live = /live/i.test(r.mode || "");
    if (r.mode) setModeBadge(r.mode, live);
    const finalTools = (r.toolActions && r.toolActions.length) ? r.toolActions : liveTools;
    const finalAnswer = (r.answer && (!liveText || !live)) ? r.answer : (liveText || r.answer || "(empty answer)");
    const sources = parseCitations(r.citations);
    let finalHtml = withCiteMarkers(renderMarkdown(finalAnswer), finalAnswer, sources);
    if (r.savingsTips && r.savingsTips.length) {
      finalHtml += '<p class="tips-head"><strong>Savings tips</strong></p>' +
        renderMarkdown(r.savingsTips.map((t) => "- " + t).join("\n"));
    }
    const pinnedAtEnd = isNearBottom();
    turn.body.innerHTML = finalHtml;
    if (r.meta) turn.body.appendChild(el("p", null, r.meta));
    renderFold(turn, { tools: finalTools, thinking: liveThinking, streaming: false, failed: false, secs: secs() });
    addMsgActions(turn.wrap, finalAnswer);
    renderCitations(sources);
    renderToolActions(finalTools);
    hideExceptionBanner();
    hideAiErrorPanel();
    if (askedPersona && askedPersona === personaActive) reportDemoSeen("assistant");
    chatHistory.push({ role: "user", content: prompt, page: pageLabel });
    chatHistory.push({ role: "assistant", content: finalAnswer });
    while (chatHistory.length > MAX_CHAT_HISTORY) {
      chatHistory.shift();
    }
    saveChatHistory();
    scrollChatToEnd(false, pinnedAtEnd);
    await refreshAll();
  } catch (e) {
    // Partial text stays; the folded line ends in a failed state; the banner (if any) is already up.
    const running = liveTools.map((a) => (toolState(a) === "running" ? { ...a, status: "error", isError: true } : a));
    renderFold(turn, { tools: running, thinking: liveThinking, streaming: false, failed: true, secs: secs() });
    renderToolActions(running);
    if (liveText) turn.body.innerHTML = renderMarkdown(liveText);
    else turn.body.innerHTML = (e && e.aiPanelShown) ? '<p class="msg-think">The assistant could not answer. See the red panel above for how to fix it.</p>' : '<p class="msg-think">Request failed. See the error banner above.</p>';
    addMsgActions(turn.wrap, liveText);
  } finally {
    send.disabled = false;
    $("btn-new-chat").disabled = false;
    $("btn-chat-history").disabled = false;
    if (!$("assistant-window").hidden && !$("apanel-chat").hidden && !isPhoneLayout()) input.focus();
  }
}

/* New chat: keep the current conversation in the past-chats list, then start an empty one. */
function newChat() {
  if ($("ai-chat-send").disabled) return; // a stream is still running
  saveCurrentChat();
  chatLog.querySelectorAll(".chat-msg").forEach((n) => n.remove());
  chatHistory = [];
  setActiveChatId("");
  renderCitations([]);
  renderToolActions([]);
  if (aiKeyConfigured !== false) hideAiErrorPanel();
  syncEmptyState();
  renderChatHistoryMenu();
  focusComposer();
}
$("btn-new-chat").addEventListener("click", newChat);

/* ---------- composer: Enter sends, Shift+Enter adds a line, textarea grows, counter from 400 ---------- */
function autosizeComposer() {
  const input = $("ai-chat-input");
  input.style.height = "auto";
  input.style.height = Math.min(input.scrollHeight, 160) + "px";
  const n = input.value.length;
  const c = $("ai-char-count");
  c.classList.toggle("hidden", n < 400);
  c.textContent = n + " / 500";
}
$("ai-chat-input").addEventListener("input", autosizeComposer);
$("ai-chat-input").addEventListener("keydown", (ev) => {
  if (ev.key === "Enter" && !ev.shiftKey && !ev.isComposing) {
    ev.preventDefault();
    $("ai-chat-form").requestSubmit();
  }
});
$("ai-chat-form").addEventListener("submit", (ev) => {
  ev.preventDefault();
  const v = $("ai-chat-input").value.trim();
  if (v) sendChat(v);
});
document.addEventListener("click", (ev) => {
  const tile = ev.target.closest && ev.target.closest("#quick-chips .suggest-tile[data-prompt]");
  if (tile) sendChat(tile.dataset.prompt);
});

/* ============================================================
   Assistant floating window: launcher, hint, open/close,
   page-aware presets, view tabs and the past-chats menu
   ============================================================ */
const assistantWindow = $("assistant-window");
const HINT_KEY = "campus-assistant-hint";
const OPEN_KEY = "campus-assistant-open";

/* Page-aware presets: three suggestions per page, keyed by document.body.dataset.tab. */
const PRESET_503020 = ["coin", "Am I on track with 50/30/20?", "Am I on track with the 50/30/20 budgeting rule this month? Show category breakdown."];
const PRESET_PTPTN = ["building-bank", "How does PTPTN repayment work?", "How does PTPTN repayment work? Search the Malaysian finance knowledge base, explain when repayment starts, and cite the passage you used."];
const PRESET_LHDN = ["receipt", "Which LHDN reliefs apply to me?", "Which LHDN lifestyle tax reliefs might apply to a Malaysian student? Cite the local material you use."];
const PRESET_UNUSUAL = ["alert-triangle", "Anything unusual this month?", "Is any spending category more than 2x its average this month? Run the anomaly check and explain why."];
const PRESET_FOOD = ["utensils", "How is my food budget doing?", "Audit my food budget and flag any anomalous expenses above twice the category average."];
const PRESET_FOOD_AUDIT = ["utensils", "Audit my food spending", "Audit my food budget and flag any anomalous expenses above twice the category average."];
const PAGE_PRESETS = {
  viz: { label: "Overview", tiles: [PRESET_FOOD, PRESET_503020, PRESET_UNUSUAL] },
  banking: { label: "Transfer", tiles: [
    ["send", "How does DuitNow work?", "How do DuitNow QR and FPX transfers work with Malaysian e-wallets? Cite the local guide you use."],
    PRESET_PTPTN,
    ["arrows-shuffle", "Sync the DuitNow and TNG feed", "Sync the DuitNow / TNG e-wallet feed via MCP and tell me what changed."]
  ] },
  history: { label: "History", tiles: [
    ["search", "What did I spend most on?", "Which spending category is highest this month? Show category breakdown."],
    PRESET_UNUSUAL,
    PRESET_FOOD_AUDIT
  ] },
  accounts: { label: "Accounts", tiles: [
    ["wallet", "Which budget is closest to its limit?", "Which of my budgets is closest to its limit this month? Show category breakdown."],
    ["arrows-shuffle", "Sync my connected accounts", "Sync all my connected banks and e-wallets via MCP and tell me what changed."],
    ["building-bank", "Where are my savings protected?", "How does PIDM deposit protection work for my savings? Cite the local guide you use."]
  ] },
  insights: { label: "Insights", tiles: [
    ["coin", "Explain my cash flow", "Explain my cash flow this month using the 50/30/20 budgeting framework. Show category breakdown."],
    PRESET_UNUSUAL,
    PRESET_LHDN
  ] },
  demos: { label: "Demos", tiles: [PRESET_PTPTN, PRESET_503020, PRESET_LHDN] }
};

function pagePreset() {
  return PAGE_PRESETS[document.body.dataset.tab] || PAGE_PRESETS.viz;
}
/* Rebuilds the suggestion list for the current page (only while the log is empty). */
function renderPagePresets() {
  const preset = pagePreset();
  const label = $("page-suggest-label");
  const grid = $("quick-chips");
  if (label) {
    label.innerHTML = ico("file-text") + "<span>Suggestions for <b>" + esc(preset.label) + "</b></span>";
  }
  if (!grid) return;
  grid.innerHTML = "";
  preset.tiles.forEach(([ic, text, prompt]) => {
    const btn = el("button", { type: "button", class: "suggest-tile", "data-prompt": prompt, title: text });
    btn.innerHTML = ico(ic) + '<span class="suggest-tile__label ellipsis">' + esc(text) + "</span>" + ico("chevron-right", "suggest-tile__chev");
    grid.appendChild(btn);
  });
}
function updateComposerPlaceholder() {
  const input = $("ai-chat-input");
  if (!input) return;
  const hasChat = !!chatLog.querySelector(".chat-msg");
  const preset = pagePreset();
  input.placeholder = hasChat ? "Reply" : "Ask about " + preset.label.toLowerCase() + " or anything else";
}

/* ---------- open / close ---------- */
function assistantWindowOpen() {
  return !assistantWindow.hidden;
}
function openAssistant(opts) {
  if (assistantWindowOpen()) return;
  assistantWindow.hidden = false;
  document.body.classList.add("assistant-sheet-open");
  hideAssistantHint(true);
  renderPagePresets();
  updateComposerPlaceholder();
  syncAssistantLauncher();
  try { sessionStorage.setItem(OPEN_KEY, "1"); } catch (_) {}
  // Phones: focus the sheet, not the composer, so the keyboard only opens when the person taps it.
  if (!(opts && opts.noFocus)) focusComposer();
}
function closeAssistant(opts) {
  if (!assistantWindowOpen()) return;
  assistantWindow.hidden = true;
  document.body.classList.remove("assistant-sheet-open");
  closeChatHistoryMenu();
  syncAssistantLauncher();
  try { sessionStorage.removeItem(OPEN_KEY); } catch (_) {}
  if (opts && opts.noFocus) return;
  // On phones the bar hides while a text field has focus, so release the field before focusing the bar.
  if (isPhoneLayout() && document.activeElement && document.activeElement.blur) document.activeElement.blur();
  $(isPhoneLayout() ? "nav-assistant" : "btn-assistant").focus();
}
function syncAssistantLauncher() {
  const btn = $("btn-assistant");
  const open = assistantWindowOpen();
  btn.setAttribute("aria-expanded", open ? "true" : "false");
  const navBtn = $("nav-assistant");
  if (navBtn) navBtn.setAttribute("aria-expanded", open ? "true" : "false");
  const navBadge = $("nav-assistant-badge");
  if (navBadge) navBadge.classList.toggle("hidden", open || !navBadge.textContent || navBadge.textContent === "0");
  btn.querySelector(".assistant-fab__label").textContent = open ? "Close" : "Assistant";
  btn.querySelector(".assistant-fab__ico").innerHTML = '<svg class="i" aria-hidden="true"><use href="icons.svg#i-' + (open ? "x" : "sparkle") + '"/></svg>';
  const badge = $("assistant-unread-badge");
  if (badge) badge.classList.toggle("hidden", open || !badge.textContent || badge.textContent === "0");
  requestAnimationFrame(() => tuckHint());
}
$("btn-assistant").addEventListener("click", () => {
  if (assistantWindowOpen()) closeAssistant(); else openAssistant();
});
/* Phone bottom bar: the Assistant item opens and closes the same window. */
$("nav-assistant").addEventListener("click", () => {
  if (assistantWindowOpen()) closeAssistant(); else openAssistant();
});
$("btn-assistant-close").addEventListener("click", closeAssistant);
document.addEventListener("keydown", (ev) => {
  if (ev.key !== "Escape") return;
  const pc = $("preview-card"); if (pc && pc.contains(document.activeElement)) { closePreview(); selectAssistantView("notices", true); return; }
  if (!$("chat-history-menu").hidden) { closeChatHistoryMenu(); $("btn-chat-history").focus(); return; }
  if (assistantWindowOpen() && assistantWindow.contains(document.activeElement)) closeAssistant();
});

/* ---------- hint bubble ---------- */
function hideAssistantHint(persist) {
  const hint = $("assistant-hint");
  if (hint) hint.hidden = true;
  if (persist) { try { localStorage.setItem(HINT_KEY, "off"); } catch (_) {} }
}
$("assistant-hint-close").addEventListener("click", () => hideAssistantHint(true));
function maybeShowAssistantHint() {
  const hint = $("assistant-hint");
  if (!hint) return;
  let off = false;
  try { off = localStorage.getItem(HINT_KEY) === "off"; } catch (_) {}
  let open = false;
  try { open = sessionStorage.getItem(OPEN_KEY) === "1"; } catch (_) {}
  hint.hidden = off || open;
}
maybeShowAssistantHint();

/* Keep the launcher off page text: the hint hides and the pill shrinks to its icon
   while they would cover visible text (or, for the hint, the persistence status). */
let fabFullWidth = 0;
function isLauncherPart(node) {
  return !!(node.closest && (node.closest(".assistant-launcher") || node.closest("#assistant-window")));
}
function pointOnContent(x, y) {
  const stack = document.elementsFromPoint(x, y);
  const top = stack.find((n) => !isLauncherPart(n));
  if (!top || top === document.documentElement || top === document.body) return false;
  if (top.closest("img, canvas, input, select, textarea, button")) return true;
  if (top.closest("svg") && top.tagName.toLowerCase() !== "svg") return true;
  for (const child of top.childNodes) {
    if (child.nodeType !== 3 || !child.textContent.trim()) continue;
    const range = document.createRange();
    range.selectNodeContents(child);
    for (const r of range.getClientRects()) {
      if (x >= r.left - 2 && x <= r.right + 2 && y >= r.top - 2 && y <= r.bottom + 2) return true;
    }
  }
  return false;
}
function rectOnContent(left, top, right, bottom) {
  const cols = 5, rows = 3;
  for (let i = 0; i < cols; i++) {
    for (let j = 0; j < rows; j++) {
      const x = left + 4 + (right - left - 8) * (i / (cols - 1));
      const y = top + 4 + (bottom - top - 8) * (j / (rows - 1));
      if (x < 0 || y < 0 || x >= window.innerWidth || y >= window.innerHeight) continue;
      if (pointOnContent(x, y)) return true;
    }
  }
  return false;
}
function tuckHint() {
  const hintEl = $("assistant-hint");
  const barEl = $("persistence-bar");
  const fab = $("btn-assistant");
  const fr = fab ? fab.getBoundingClientRect() : null;
  if (fr && fr.width > 0) {
    if (!fab.classList.contains("is-compact")) fabFullWidth = fr.width;
    const width = fabFullWidth || fr.width;
    const compact = rectOnContent(fr.right - width, fr.top, fr.right, fr.bottom);
    fab.classList.toggle("is-compact", compact);
    fab.title = compact ? fab.querySelector(".assistant-fab__label").textContent : "";
  }
  if (!hintEl || !barEl) return;
  if (hintEl.hidden) { hintEl.classList.remove("is-tucked"); return; }
  hintEl.classList.remove("is-tucked");
  const a = hintEl.getBoundingClientRect();
  const b = barEl.getBoundingClientRect();
  const overBar = a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom;
  hintEl.classList.toggle("is-tucked", overBar || rectOnContent(a.left, a.top, a.right, a.bottom));
}
let tuckFrame = 0;
function scheduleTuck() {
  if (tuckFrame) return;
  tuckFrame = requestAnimationFrame(() => { tuckFrame = 0; tuckHint(); });
}
window.addEventListener("scroll", scheduleTuck, { passive: true });
window.addEventListener("resize", scheduleTuck, { passive: true });
if (typeof ResizeObserver === "function") new ResizeObserver(() => scheduleTuck()).observe(document.body);
scheduleTuck();

/* ---------- view tabs (Chat / Notices / Sources / Tools) ---------- */
const VIEW_ORDER = ["chat", "notices", "sources", "tools"];
function selectAssistantView(name, focus) {
  if (!VIEW_ORDER.includes(name)) return;
  VIEW_ORDER.forEach((v) => {
    const tab = $("atab-" + v);
    const panel = $("apanel-" + v);
    if (!tab || !panel) return;
    const on = v === name;
    tab.classList.toggle("active", on);
    tab.setAttribute("aria-selected", on ? "true" : "false");
    tab.tabIndex = on ? 0 : -1;
    panel.hidden = !on;
  });
  if (focus) $("atab-" + name).focus();
}
VIEW_ORDER.forEach((v) => {
  const tab = $("atab-" + v);
  if (!tab) return;
  tab.addEventListener("click", () => selectAssistantView(v));
  tab.addEventListener("keydown", (ev) => {
    if (!["ArrowLeft", "ArrowRight", "Home", "End"].includes(ev.key)) return;
    ev.preventDefault();
    const n = VIEW_ORDER.length;
    const i = VIEW_ORDER.indexOf(v);
    const next = ev.key === "Home" ? 0
      : ev.key === "End" ? n - 1
      : ev.key === "ArrowRight" ? (i + 1) % n
      : (i - 1 + n) % n;
    selectAssistantView(VIEW_ORDER[next], true);
  });
});

/* ---------- past chats menu ---------- */
function renderChatHistoryMenu() {
  const menu = $("chat-history-menu");
  if (!menu) return;
  menu.innerHTML = "";
  const list = loadStoredChats();
  if (!list.length) {
    menu.appendChild(el("div", { class: "chat-history-empty side-empty" }, "No earlier chats"));
    return;
  }
  list.forEach((c) => {
    const row = el("button", { type: "button", class: "chat-history-row", role: "menuitem", title: c.title || "" });
    if (c.id === activeChatId) row.classList.add("is-active");
    row.appendChild(el("span", { class: "chat-history-row__title ellipsis" }, c.title || "New chat"));
    row.addEventListener("click", () => {
      loadConversation(c.id);
      closeChatHistoryMenu();
      focusComposer();
    });
    menu.appendChild(row);
  });
}
function toggleChatHistoryMenu() {
  const menu = $("chat-history-menu");
  if (!menu) return;
  if (menu.hidden) {
    renderChatHistoryMenu();
    menu.hidden = false;
    $("btn-chat-history").setAttribute("aria-expanded", "true");
    const first = menu.querySelector("button");
    if (first) first.focus();
  } else {
    closeChatHistoryMenu();
  }
}
function closeChatHistoryMenu() {
  const menu = $("chat-history-menu");
  if (!menu || menu.hidden) return;
  menu.hidden = true;
  $("btn-chat-history").setAttribute("aria-expanded", "false");
}
$("btn-chat-history").addEventListener("click", toggleChatHistoryMenu);
document.addEventListener("click", (ev) => {
  const menu = $("chat-history-menu");
  if (!menu || menu.hidden) return;
  if (!menu.contains(ev.target) && ev.target !== $("btn-chat-history") && !$("btn-chat-history").contains(ev.target)) closeChatHistoryMenu();
});
/* Loads a stored conversation into the log (blocked while a stream runs). */
function loadConversation(id) {
  if ($("ai-chat-send").disabled) return; // a stream is still running
  const entry = loadStoredChats().find((c) => c.id === id);
  if (!entry) return;
  saveCurrentChat();
  activeChatId = entry.id;
  setActiveChatId(entry.id);
  chatHistory = entry.items.map((m) => ({ role: m.role, content: m.content, page: m.page || "" }));
  renderChatItems(chatHistory);
  renderChatHistoryMenu();
}

/* Page switch while the window is open: refresh presets + placeholder. */
const selectTabInner = selectTab;
selectTab = function (name) {
  selectTabInner(name);
  renderPagePresets();
  updateComposerPlaceholder();
  tuckHint();
};
/* ============================================================
   Proactive assistant — inbox, unread badge, what-if previews
   (thin client: all decisions and math live in the Java backend)
   ============================================================ */
let assistantFeedCache = [];

function updateUnreadBadge(unread) {
  const badge = $("assistant-unread-badge");
  if (!badge) return;
  badge.textContent = unread > 9 ? "9+" : String(unread);
  badge.classList.toggle("hidden", !unread || assistantWindowOpen());
  badge.setAttribute("aria-label", unread + " unread assistant messages");
  const navBadge = $("nav-assistant-badge");
  if (navBadge) {
    navBadge.textContent = badge.textContent;
    navBadge.classList.toggle("hidden", !unread || assistantWindowOpen());
    $("nav-assistant").setAttribute("aria-label", unread ? "Assistant, " + unread + " unread" : "Assistant");
  }
}

const NOTICE_KINDS = {
  BUDGET_ALERT: { pill: "pill--near", label: "near limit" },
  OVER_BUDGET: { pill: "pill--over", label: "over" },
  UNUSUAL_EXPENSE: { pill: "pill--unusual", label: "unusual spending" },
  WEEKLY_REVIEW: { pill: "pill--ok", label: "weekly" },
  MONTHLY_REVIEW: { pill: "pill--ok", label: "monthly" }
};

const noticeTxCache = {};
/* The stored notice has no description or amount; fetch the entry once to show "description · amount · date". */
function fillNoticeSubject(node, m) {
  if (!m.transactionId) return;
  const apply = (tx) => {
    if (!tx) return;
    const parts = [tx.description, tx.amount != null ? fmtRM(tx.amount) : "", tx.date ? fmtDay(tx.date) : ""].filter(Boolean);
    if (parts.length) { node.textContent = parts.join(" · "); node.title = node.textContent; node.hidden = false; }
  };
  if (noticeTxCache[m.transactionId] !== undefined) { apply(noticeTxCache[m.transactionId]); return; }
  fetch(API_BASE + "/api/transactions/" + encodeURIComponent(m.transactionId))
    .then((r) => (r.ok ? r.json() : null))
    .catch(() => null)
    .then((tx) => { noticeTxCache[m.transactionId] = tx; apply(tx); });
}

function getNoticeTx(txId) {
  if (noticeTxCache[txId] !== undefined) return Promise.resolve(noticeTxCache[txId]);
  return fetch(API_BASE + "/api/transactions/" + encodeURIComponent(txId))
    .then((r) => (r.ok ? r.json() : null))
    .catch(() => null)
    .then((tx) => { noticeTxCache[txId] = tx; return tx; });
}

function renderAssistantInbox(feed) {
  assistantFeedCache = feed.messages || [];
  paintFlagged();
  const ul = $("assistant-inbox");
  ul.innerHTML = "";
  setCount("notice-count", feed.unread || 0);
  $("btn-mark-all-read").hidden = !(feed.unread > 0);
  if (!assistantFeedCache.length) {
    ul.appendChild(el("li", { class: "side-empty" }, "No notices. Budgets and unusual spending show up here."));
    return;
  }
  assistantFeedCache.forEach((m) => {
    const d = m.data || {};
    const kind = NOTICE_KINDS[m.kind] || { pill: "pill--ok", label: "notice" };
    const isReview = m.kind === "WEEKLY_REVIEW" || m.kind === "MONTHLY_REVIEW";
    const key = catKey(d.category);
    const li = document.createElement("li");
    li.className = "notice " + (isReview || !d.category ? "notice--neutral" : "cat-" + key) + (m.read ? " is-read" : " is-unread");
    li.dataset.kind = m.kind || "";
    li.dataset.noticeId = m.id == null ? "" : String(m.id);
    li.tabIndex = -1;

    const head = el("div", { class: "notice__head" });
    const circle = el("span", { class: "icon-circle icon-circle--24", "aria-hidden": "true" });
    circle.innerHTML = ico(isReview ? "file-text" : (d.category ? catIcon(key) : "tag"));
    head.appendChild(circle);
    const title = el("span", { class: "notice__title", title: m.title || "" }, m.title || "");
    head.appendChild(title);
    li.appendChild(head);

    let subject = "";
    if (d.category && d.limit) subject = d.category + " · " + fmtRM(d.spent) + " of " + fmtRM(d.limit);
    else if (d.category) subject = d.category;
    if (m.createdAt && !isReview) subject += (subject ? " · " : "") + fmtDay(String(m.createdAt).slice(0, 10));
    const subj = el("div", { class: "notice__subject" }, subject);
    if (!subject) subj.hidden = true;
    li.appendChild(subj);
    if (!isReview) fillNoticeSubject(subj, m);

    const pills = el("div", { class: "notice__pills" });
    pills.appendChild(el("span", { class: "pill " + kind.pill }, kind.label));
    if (!m.read) pills.appendChild(el("span", { class: "notice__new" }, "new"));
    li.appendChild(pills);

    const body = el("p", { class: "notice__msg" });
    body.textContent = m.body || "";
    li.appendChild(body);

    const actions = el("div", { class: "notice__actions" });
    if (m.transactionId) {
      const view = el("button", { type: "button", class: "link-btn" }, "View entry");
      view.addEventListener("click", () => revealTransaction(m.transactionId));
      actions.appendChild(view);
    }
    if (d.category && d.limit && !d.over) {
      const whatIf = el("button", { type: "button", class: "link-btn" }, "What if");
      whatIf.addEventListener("click", () => openPreview(m));
      actions.appendChild(whatIf);
    }
    if (!m.read) {
      const read = el("button", { type: "button", class: "link-btn" }, "Mark read");
      read.addEventListener("click", async () => {
        try { await api("POST", "/api/assistant/messages/" + encodeURIComponent(m.id) + "/read"); await refreshAssistant(); } catch (_) {}
      });
      actions.appendChild(read);
    }
    const dismiss = el("button", { type: "button", class: "link-btn" }, "Dismiss");
    dismiss.addEventListener("click", async () => {
      try { await api("POST", "/api/assistant/messages/" + encodeURIComponent(m.id) + "/dismiss"); await refreshAssistant(); } catch (_) {}
    });
    actions.appendChild(dismiss);
    li.appendChild(actions);
    ul.appendChild(li);
  });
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

/* Reviews settings (opt-in). Each switch saves on change; saving never calls the live model. */
$("btn-assistant-settings").addEventListener("click", () => {
  const form = $("assistant-settings-form");
  form.classList.toggle("hidden");
  const open = !form.classList.contains("hidden");
  $("btn-assistant-settings").setAttribute("aria-expanded", open ? "true" : "false");
  if (open) $("pref-weekly").focus();
});
async function saveReviewPrefs() {
  const hint = $("assistant-settings-hint");
  try {
    await api("PUT", "/api/assistant/settings", {
      weeklyReview: $("pref-weekly").checked, monthlyReview: $("pref-monthly").checked,
    });
    hint.textContent = "Saved. Reviews appear after each period closes.";
  } catch (e) {
    hint.textContent = "Could not save preferences.";
  }
  await refreshAssistant();
}
$("assistant-settings-form").addEventListener("submit", (ev) => ev.preventDefault());
$("pref-weekly").addEventListener("change", saveReviewPrefs);
$("pref-monthly").addEventListener("change", saveReviewPrefs);

$("btn-mark-all-read").addEventListener("click", async () => {
  try { await api("POST", "/api/assistant/read-all"); await refreshAssistant(); } catch (_) {}
});

/* Jump to a transaction even when current filters hide it. */
async function revealTransaction(txId) {
  closeAssistantSheetOnPhone();
  $("tx-filter-form").reset();
  try { const tx = await api("GET", "/api/transactions/" + encodeURIComponent(txId));
    $("ledger-month").value = (tx.date || "").slice(0, 7);
  } catch (_) { /* month select stays on current value */ }
  $("tx-filter-q").value = txId;
  txFilterState = { accountId: "", category: "", type: "", q: txId, sortBy: "date", order: "desc" };
  updateMonthHeading();
  selectTab("history");
  await refreshAll();
  const row = document.querySelector('#transactions-tbody [data-transaction-id="' + CSS.escape(txId) + '"]');
  if (row) {
    row.classList.add("saved-row");
    row.scrollIntoView({ block: "center" });
    setTimeout(() => row.classList.remove("saved-row"), 4000);
  }
}

/* What-if preview, shown in the Notices panel (same endpoint as before). */
function openPreview(message) {
  const d = message.data || {};
  const cat = d.category || "this category";
  closePreview();
  const card = el("section", { id: "preview-card", class: "preview-card", "aria-labelledby": "preview-title" });
  card.innerHTML =
    '<div class="preview-head"><h3 id="preview-title" class="preview-title"></h3>' +
    '<button type="button" class="icon-btn icon-btn--sm" id="preview-close" aria-label="Close preview" title="Close preview">' + ico("x") + '</button></div>' +
    '<form id="preview-form" class="preview-form">' +
    '<label class="sr-only" for="preview-amount">Extra amount in RM</label>' +
    '<div class="field-prefix"><span aria-hidden="true">RM</span>' +
    '<input id="preview-amount" name="amount" type="number" inputmode="decimal" step="0.01" min="0.01" required placeholder="50.00"></div>' +
    '<button type="submit" class="btn btn--ink">Preview</button></form>' +
    '<div id="preview-result" class="preview-result" role="status"></div>' +
    '<p class="preview-note muted">Preview only. Nothing is saved.</p>';
  $("preview-slot").appendChild(card);
  const form = $("preview-form");
  const titleEl = $("preview-title");
  const setTitle = () => {
    const v = form.elements.amount.value;
    titleEl.textContent = "What if you spend " + (v ? "RM " + v + " " : "") + "more on " + cat + "?";
  };
  setTitle();
  form.elements.amount.addEventListener("input", setTitle);
  form.addEventListener("submit", async (ev) => {
    ev.preventDefault();
    const result = $("preview-result");
    result.classList.remove("preview-over");
    result.textContent = "Calculating…";
    try {
      const r = await api("POST", "/api/assistant/preview", { category: d.category, month: d.month, amount: form.elements.amount.value });
      const rows = [];
      if (Number.isFinite(Number(r.spentAfter)) && Number.isFinite(Number(r.limit))) {
        rows.push([cat + " after", fmtRM(r.spentAfter) + " of " + fmtRM(r.limit)]);
        if (r.overBudget) rows.push(["Over budget by", fmtRM(Math.abs(Number(r.remainingAfter)))]);
        else rows.push(["Still left", fmtRM(r.remainingAfter)]);
        if (!r.overBudget && r.dailyAllowance != null && r.daysRemaining) {
          rows.push(["Per day", fmtRM(r.dailyAllowance) + " for " + r.daysRemaining + (r.daysRemaining === 1 ? " day" : " days")]);
        }
      }
      result.innerHTML = rows.length
        ? rows.map((x) => '<div class="preview-row"><span>' + esc(x[0]) + '</span><span class="num">' + esc(x[1]) + '</span></div>').join("")
        : esc(r.message || "Computed.");
      result.classList.toggle("preview-over", !!r.overBudget);
    } catch (e) {
      result.textContent = "Could not preview: " + (e.message || "error");
      result.classList.add("preview-over");
    }
  });
  $("preview-close").addEventListener("click", closePreview);
  selectAssistantView("notices");
  card.scrollIntoView({ block: "nearest" });
  form.elements.amount.focus();
}
function closePreview() {
  const existing = $("preview-card");
  if (existing) existing.remove();
}
document.addEventListener("keydown", (ev) => {
  if (ev.key === "Escape") { const pc = $("preview-card"); if (pc && pc.contains(document.activeElement)) closePreview(); }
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
    const bell = el("span", { class: "notice-icon" });
    bell.innerHTML = ico("bell");
    notice.appendChild(bell);
    notice.appendChild(document.createTextNode(" " + (match.title || "Assistant alert") + " " + (match.data && match.data.daily ? "RM" + match.data.remaining + " left · RM" + match.data.daily + "/day " : "")));
    const open = el("button", { class: "btn btn-ghost btn-small" }, "Open");
    open.addEventListener("click", () => {
      openAssistant();
      selectAssistantView("notices", true);
      const row = Array.from(document.querySelectorAll("#assistant-inbox .notice"))
        .find((n) => n.dataset.noticeId === String(match.id));
      if (row) {
        row.scrollIntoView({ block: "center" });
        row.focus({ preventScroll: true });
      }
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
const INK = () => cssVar("--ink", "#1A1F2E");
const INK_DIM = () => cssVar("--muted", "#6B6658");
const RULE = () => cssVar("--hairline", "#E4E0D6");
const POS_INK = () => cssVar("--income", "#1E6B45");
const NEG_INK = () => cssVar("--danger", "#B23A28");
const catColor = (key) => cssVar("--cat-" + key + "-fg", "#6B6658");
const COMP_VARS = { SAVINGS: "--comp-savings", STUDENT_EWALLET: "--comp-ewallet", STABLECOIN: "--comp-usdt" };
const COMP_LABELS = { SAVINGS: "Savings", STUDENT_EWALLET: "E-wallet", STABLECOIN: "USDT" };
const compColor = (type) => cssVar(COMP_VARS[type] || "--comp-other", "#7A7468");
const compLabel = (type) => COMP_LABELS[type] || prettyType(type);
const shortLabel = (s, n) => { const t = String(s || "?"); return t.length > n ? t.slice(0, n - 1) + "…" : t; };

function clearSvg(svg) { while (svg.firstChild) svg.removeChild(svg.firstChild); }

/* Horizontal bar chart: category spending, in category colours */
const spentCategories = (categories) => (categories || []).filter((c) => (+c.spent || 0) > 0);

function drawCategoryChart(svg, categories) {
  clearSvg(svg);
  const W = 400, H = 230, L = 104, R = 86, T = 8, B = 8;
  const items = spentCategories(categories).slice(0, 8);
  const max = Math.max(1, ...items.map((c) => +c.spent || 0));
  const rowH = items.length ? (H - T - B) / items.length : 20;
  const barMax = W - L - R;
  if (!items.length) {
    svg.appendChild(svgNode("text", { x: W / 2, y: H / 2, fill: INK_DIM(), "font-size": "14", "text-anchor": "middle" })).textContent = "No expense data";
    return;
  }
  items.forEach((c, i) => {
    const y = T + i * rowH;
    const w = Math.max(2, ((+c.spent || 0) / max) * barMax);
    const key = catKey(c.category, "EXPENSE");
    svg.appendChild(svgNode("rect", { x: L, y: y + rowH * 0.2, width: w, height: rowH * 0.6, rx: 3, fill: catColor(key) }));
    const label = svgNode("text", { x: L - 8, y: y + rowH * 0.62, fill: INK(), "font-size": "13", "text-anchor": "end" });
    label.textContent = shortLabel(c.category, 14);
    label.appendChild(svgNode("title", {})).textContent = c.category || "";
    svg.appendChild(label);
    const val = svgNode("text", { x: L + w + 6, y: y + rowH * 0.62, fill: INK_DIM(), "font-size": "12.5" });
    val.textContent = fmtRM(+c.spent || 0);
    svg.appendChild(val);
  });
}

/* Grouped bar chart: monthly income vs expense */
function drawCashflowChart(svg, months) {
  clearSvg(svg);
  const W = 400, H = 230, L = 46, R = 8, T = 12, B = 28;
  const items = (months || []).slice(-6);
  const legend = $("chart-cashflow-legend");
  legend.innerHTML = '<li><span class="sw" style="background:' + POS_INK() + '"></span>Income</li><li><span class="sw" style="background:' + NEG_INK() + '"></span>Expenses</li>';
  svg.setAttribute("aria-label", "Monthly income versus expense chart. " + items.map((m) =>
    m.month + ": income " + fmtRM(m.income) + ", expenses " + fmtRM(m.expense)).join("; "));
  const max = Math.max(1, ...items.flatMap((m) => [+m.income || 0, +m.expense || 0]));
  const plotW = W - L - R, plotH = H - T - B;
  for (let g = 0; g <= 4; g++) {
    const y = T + plotH - (g / 4) * plotH;
    svg.appendChild(svgNode("line", { x1: L, y1: y, x2: W - R, y2: y, stroke: RULE(), "stroke-width": "0.8" }));
    const t = svgNode("text", { x: L - 6, y: y + 4, fill: INK_DIM(), "font-size": "11.5", "text-anchor": "end" });
    t.textContent = Math.round((g / 4) * max);
    svg.appendChild(t);
  }
  if (!items.length) {
    svg.appendChild(svgNode("text", { x: W / 2, y: H / 2, fill: INK_DIM(), "font-size": "14", "text-anchor": "middle" })).textContent = "No monthly data";
    return;
  }
  const slot = plotW / items.length;
  items.forEach((m, i) => {
    const cx = L + slot * i + slot / 2;
    const bw = Math.min(22, slot * 0.34);
    const ih = ((+m.income || 0) / max) * plotH;
    const eh = ((+m.expense || 0) / max) * plotH;
    svg.appendChild(svgNode("rect", { x: cx - bw - 2, y: T + plotH - ih, width: bw, height: ih, rx: 2, fill: POS_INK() }));
    svg.appendChild(svgNode("rect", { x: cx + 2, y: T + plotH - eh, width: bw, height: eh, rx: 2, fill: NEG_INK(), "fill-opacity": "0.85" }));
    const mm = Number(String(m.month || "").slice(5, 7));
    const lab = svgNode("text", { x: cx, y: H - 8, fill: INK_DIM(), "font-size": "12.5", "text-anchor": "middle" });
    lab.textContent = MONTH_SHORT[mm - 1] || String(m.month || "?");
    svg.appendChild(lab);
  });
}

/* Account distribution: one stacked bar plus a row per account type */
function drawAccountChart(svg, dist) {
  clearSvg(svg);
  const legend = $("chart-accounts-legend");
  legend.innerHTML = "";
  const rows = (dist || []).map((d) => ({ type: d.type, count: d.count, balance: Number(d.balance) || 0 }));
  const total = rows.reduce((a, r) => a + (r.balance > 0 ? r.balance : 0), 0);
  const W = 800, gap = 3;
  if (!rows.length || !(total > 0)) {
    svg.appendChild(svgNode("text", { x: 0, y: 18, fill: INK_DIM(), "font-size": "16" })).textContent = "No account balances";
  } else {
    const shown = rows.filter((r) => r.balance > 0);
    const usable = W - gap * (shown.length - 1);
    let x = 0;
    shown.forEach((r) => {
      const w = Math.max(4, (r.balance / total) * usable);
      svg.appendChild(svgNode("rect", { x, y: 2, width: w, height: 24, rx: 4, fill: compColor(r.type) }));
      x += w + gap;
    });
  }
  rows.forEach((r) => {
    const li = document.createElement("li");
    const count = r.count != null ? " · " + r.count + (Number(r.count) === 1 ? " account" : " accounts") : "";
    li.innerHTML = '<span><span class="sw" style="background:' + compColor(r.type) + '"></span> ' + esc(compLabel(r.type)) + esc(count) +
      '</span><span class="num">' + esc(fmtSigned(r.balance)) + " · " + pctLabel(r.balance, total) + "</span>";
    legend.appendChild(li);
  });
}

function pctLabel(balance, total) {
  if (!(balance > 0) || !(total > 0)) return "0%";
  const p = (balance / total) * 100;
  return p < 1 ? "<1%" : Math.round(p) + "%";
}

/* Hero: net worth figure ("-RM" for negative), composition bar and legend */
function renderNetWorth(value) {
  const fig = $("nw-figure");
  if (value == null || value === "" || isNaN(Number(value))) {
    fig.classList.remove("nw-figure--neg");
    fig.innerHTML = '<span class="nw-whole">Unavailable</span>';
    return;
  }
  const n = Number(value);
  const neg = n < 0;
  const parts = Math.abs(n).toFixed(2).split(".");
  fig.classList.toggle("nw-figure--neg", neg);
  fig.innerHTML = '<span class="nw-whole">' + (neg ? "\u2212" : "") + "RM " + Number(parts[0]).toLocaleString("en-MY") +
    '</span><span class="nw-cents">.' + parts[1] + "</span>";
}

function renderComposition(dist) {
  const bar = $("comp-bar");
  const legend = $("comp-legend");
  bar.innerHTML = "";
  legend.innerHTML = "";
  const rows = (dist || []).map((d) => ({ type: d.type, balance: Number(d.balance) || 0 }));
  const total = rows.reduce((a, r) => a + (r.balance > 0 ? r.balance : 0), 0);
  rows.forEach((r) => {
    if (r.balance > 0 && total > 0) {
      const seg = document.createElement("span");
      seg.className = "comp-bar__seg";
      seg.style.flex = String(r.balance);
      seg.style.background = compColor(r.type);
      bar.appendChild(seg);
    }
    const item = document.createElement("div");
    item.className = "comp-legend__item";
    const label = compLabel(r.type) + " \u00b7 " + pctLabel(r.balance, total);
    item.innerHTML = '<div class="comp-legend__label" title="' + esc(label) + '"><span class="comp-dot" style="background:' + compColor(r.type) +
      '" aria-hidden="true"></span><span class="ellipsis">' + esc(label) + '</span></div><div class="comp-legend__val num" title="' + esc(fmtSigned(r.balance)) + '">' + esc(fmtSigned(r.balance)) + "</div>";
    legend.appendChild(item);
  });
  bar.setAttribute("aria-label", rows.length
    ? "Balance split: " + rows.map((r) => compLabel(r.type) + " " + pctLabel(r.balance, total)).join(", ")
    : "No accounts yet");
  if (!rows.length) legend.innerHTML = '<p class="comp-empty">Add an account to see how your balance splits.</p>';
}

/* Hero: In and Out bars share one scale (the larger of the two) */
function renderFlow(income, expense) {
  const i = Math.max(0, Number(income) || 0), o = Math.max(0, Number(expense) || 0);
  const max = Math.max(i, o);
  $("stat-income").textContent = fmtRM(i);
  $("stat-expense").textContent = fmtRM(o);
  $("flow-in-bar").style.width = max ? (i / max) * 100 + "%" : "0%";
  $("flow-out-bar").style.width = max ? (o / max) * 100 + "%" : "0%";
}

/* Hero: largest flagged entry of the selected month; hidden when none */
let flaggedMonthItems = [];
let flaggedPaintSeq = 0;

function renderFlagged(anomalies) {
  flaggedMonthItems = anomalies || [];
  paintFlagged();
}

function showFlaggedRow(btn, id, name, amount, date) {
  const money = fmtRM(amount) + (date ? " · " + fmtDay(String(date).slice(0, 10)) : "");
  btn.innerHTML = ico("alert-triangle") + '<span class="flagged-link__title ellipsis" title="' + esc(name) + '">' + esc(name) +
    '</span><span class="num">' + esc(money) + '</span><span class="flagged-link__tag">unusual</span>' + ico("chevron-right");
  btn.setAttribute("aria-label", "Unusual entry: " + name + ", " + money + ". Show it in the transactions list.");
  btn.onclick = () => revealTransaction(id);
  btn.classList.remove("hidden");
}

function hideFlaggedRow(btn) {
  btn.classList.add("hidden");
  btn.onclick = null;
  btn.innerHTML = "";
}

/* Month's flagged entries first; otherwise the newest unread "unusual spending" notice already loaded for the Assistant. */
function paintFlagged() {
  const btn = $("flagged-entry");
  const seq = ++flaggedPaintSeq;
  const items = flaggedMonthItems.filter((a) => a && a.id);
  if (items.length) {
    const top = items.reduce((a, b) => (Number(b.amount) > Number(a.amount) ? b : a));
    showFlaggedRow(btn, top.id, top.description || top.category || "Entry", top.amount, top.date);
    return;
  }
  const notice = (assistantFeedCache || [])
    .filter((m) => m && m.kind === "UNUSUAL_EXPENSE" && !m.read && m.transactionId)
    .reduce((a, b) => (a && String(a.createdAt || "") >= String(b.createdAt || "") ? a : b), null);
  if (!notice) { hideFlaggedRow(btn); return; }
  const apply = (tx) => {
    if (seq !== flaggedPaintSeq) return; // superseded by a newer paint
    if (!tx) { hideFlaggedRow(btn); return; } // the entry no longer exists
    showFlaggedRow(btn, notice.transactionId, tx.description || tx.category || "Entry", tx.amount, tx.date);
  };
  if (noticeTxCache[notice.transactionId] !== undefined) apply(noticeTxCache[notice.transactionId]);
  else getNoticeTx(notice.transactionId).then(apply);
}

/* Days left in the selected month: current month counts today; past months show none; future months show all */
function monthInfo(ym) {
  const [y, m] = String(ym).split("-").map(Number);
  const dim = new Date(y, m, 0).getDate();
  const now = currentMonthYM();
  if (ym === now) return { kind: "current", days: dim - new Date().getDate() + 1 };
  if (ym > now) return { kind: "future", days: dim };
  return { kind: "past", days: 0 };
}

function budgetCard(b, info) {
  const key = catKey(b.category, "EXPENSE");
  const pct = Number(b.burnRatePct) || 0;
  const over = !!b.overBudget;
  const thr = Number(b.alertThresholdPct);
  const hasThr = Number.isFinite(thr) && thr > 0;
  const near = !over && hasThr && pct >= thr;
  const limitC = Math.round(Number(b.monthlyLimit) * 100) || 0;
  const spentC = Math.round(Number(b.spent) * 100) || 0;
  const footText = over ? fmtRM((spentC - limitC) / 100) + " over " + fmtRM(limitC / 100)
    : fmtRM((limitC - spentC) / 100) + " of " + fmtRM(limitC / 100) + " left";
  let right = "";
  if (over) right = Math.max(1, Math.round(pct - 100)) + "% over";
  else if (info.kind !== "past" && info.days > 0) right = fmtRM((limitC - spentC) / 100 / info.days) + " a day";
  else right = Math.round(pct) + "% used";
  const stateLabel = over ? "over" : near ? "near limit" : "on track";
  const pillCls = over ? "pill--over" : near ? "pill--near" : "pill--ok";
  const width = Math.max(0, Math.min(100, pct));
  const card = el("article", { class: "budget-card cat-" + key + (near ? " budget-card--near" : "") });
  card.innerHTML =
    '<div class="budget-card__top"><div class="budget-card__left"><span class="budget-icon" aria-hidden="true">' + ico(catIcon(key)) + '</span>' +
    '<span class="budget-name ellipsis" title="' + esc(b.category) + '">' + esc(b.category) + '</span>' +
    '<span class="pill ' + pillCls + '">' + stateLabel + '</span></div>' +
    '<span class="budget-left-amt num' + (over ? " budget-left-amt--over" : "") + '">' + esc(fmtRM(spentC / 100)) + '</span></div>' +
    '<div class="budget-meter" role="progressbar" aria-valuemin="0" aria-valuemax="100" aria-valuenow="' + Math.round(width) +
    '" aria-label="' + esc(b.category) + ' budget, ' + esc(Math.round(pct)) + ' percent used, alert at ' + esc(b.alertThresholdPct) + ' percent">' +
    '<div class="budget-meter__fill' + (over ? " budget-meter__fill--over" : "") + '" style="width:' + width + '%"></div>' +
    (hasThr ? '<span class="budget-meter__tick" aria-hidden="true" style="left:' + Math.min(100, thr) + '%"></span>' : "") + '</div>' +
    '<div class="budget-card__foot num"><span>' + esc(footText) + '</span><span>' + esc(right) + '</span></div>';
  return card;
}

function openBudgetForCategory(category) {
  goTo("budgets", { noFocus: true });
  $("btn-add-budget").click();
  const form = $("budget-form");
  form.elements.category.value = category || "";
  form.elements.monthlyLimit.focus();
}

/* Budget rows: one per row, sorted over > near limit > on track. These are the threshold-coloured gauges. */
function drawGauges(container, budgets, summary) {
  container.innerHTML = "";
  const month = $("ledger-month").value;
  const info = monthInfo(month);
  $("budgets-days-left").textContent = info.kind === "past" ? ""
    : info.days + (info.days === 1 ? " day" : " days") + (info.kind === "current" ? " left" : "");
  const quiet = $("budget-quiet-slot");
  quiet.innerHTML = "";
  if (!budgets || !budgets.length) {
    const box = el("div", { class: "empty-box" });
    const msg = el("p", null, "No budgets for " + monthLabel(month) + ".");
    const add = el("button", { type: "button", class: "btn btn--ink" }, "Add one");
    add.addEventListener("click", () => openBudgetForCategory(""));
    box.append(msg, add);
    container.appendChild(box);
    return;
  }
  const rank = (b) => (b.overBudget ? 0 : Number(b.burnRatePct) >= Number(b.alertThresholdPct) ? 1 : 2);
  budgets.slice().sort((a, b) => rank(a) - rank(b) || (Number(b.burnRatePct) - Number(a.burnRatePct)))
    .forEach((b) => container.appendChild(budgetCard(b, info)));
}

/* ---------- analytics refresh ---------- */
async function refreshAnalytics() {
  const month = $("ledger-month").value;
  try {
    const s = await api("GET", "/api/analytics/summary?month=" + encodeURIComponent(month));
    if (month !== $("ledger-month").value) return null;
    $("spending-error").classList.add("hidden");
    $("gauges").classList.remove("hidden");
    const cashflow = s.monthlyCashflow || s.months || [];
    const cur = cashflow.find((m) => m.month === month) || {};
    const dist = s.accountDistribution || s.accounts || [];
    const anoms = s.flaggedAnomalies || s.anomalies || [];
    // anomaly badges: remember flagged ids so the transaction lists can mark them
    window.__flaggedTxIds = new Set(anoms.map((a) => a.transactionId || a.id).filter(Boolean));
    renderNetWorth(s.netWorth != null ? s.netWorth : s.totalBalance);
    $("safe-to-spend-per-day").textContent = s.safeToSpendPerDay == null
      ? "Unavailable" : fmtRM(s.safeToSpendPerDay) + " / day";
    renderComposition(dist);
    renderFlow(cur.income, cur.expense);
    renderFlagged(anoms);
    drawCategoryChart($("chart-category"), s.categorySpending);
    drawCashflowChart($("chart-cashflow"), cashflow);
    drawAccountChart($("chart-accounts"), dist);
    drawGauges($("gauges"), s.budgetBurnRates || s.budgets, s);
    const legend = $("chart-category-legend");
    legend.innerHTML = "";
    spentCategories(s.categorySpending).slice(0, 8).forEach((c) => {
      const li = document.createElement("li");
      li.innerHTML = '<span class="sw" style="background:' + catColor(catKey(c.category, "EXPENSE")) + '"></span>' + esc(c.category) + " \u2014 " + esc(fmtRM(c.spent));
      legend.appendChild(li);
    });
    return s;
  } catch (e) {
    if (month !== $("ledger-month").value) return null;
    $("spending-error").classList.remove("hidden");
    $("gauges").classList.add("hidden");
    renderNetWorth(null);
    $("safe-to-spend-per-day").textContent = "Unavailable";
    $("comp-bar").innerHTML = "";
    $("comp-legend").innerHTML = "";
    $("stat-income").textContent = "Unavailable";
    $("stat-expense").textContent = "Unavailable";
    $("flow-in-bar").style.width = "0%";
    $("flow-out-bar").style.width = "0%";
    renderFlagged([]);
    ["chart-category", "chart-cashflow", "chart-accounts"].forEach((id) => clearSvg($(id)));
    $("chart-category-legend").innerHTML = "";
    $("chart-cashflow-legend").innerHTML = "";
    $("chart-accounts-legend").innerHTML = "";
    return null;
  }
}

/* ---------- bills: upcoming occurrences and recurring schedule CRUD ---------- */
let billsData = { bills: [], occurrences: [], unpaidTotal: 0 };
let scheduledPaymentContext = null;

function billRecurrenceLabel(value) {
  if (value === "MONTHLY") return "Monthly";
  if (value === "ONCE") return "One time";
  return prettyType(value || "");
}

function billUnpaidAmount(occurrence) {
  const value = occurrence && occurrence.unpaidAmount != null ? occurrence.unpaidAmount : occurrence && occurrence.amount;
  const amount = Number(value);
  return Number.isFinite(amount) ? amount : 0;
}

function billCaptionMonth() {
  const now = new Date();
  return MONTH_NAMES[now.getMonth()] + " " + now.getFullYear();
}

function renderBills() {
  const month = billCaptionMonth();
  const upcoming = Array.isArray(billsData.occurrences) ? billsData.occurrences : [];
  const bills = Array.isArray(billsData.bills) ? billsData.bills : [];
  const count = $("bills-upcoming-count");
  count.textContent = String(upcoming.length);
  count.hidden = upcoming.length === 0;
  $("bills-month-label").textContent = month;
  $("bills-unpaid-total").textContent = fmtRM(billsData.unpaidTotal || 0);
  $("bills-total-caption").textContent = "Including overdue bills · " + month;

  const occurrenceList = $("bills-occurrences");
  occurrenceList.replaceChildren();
  if (!upcoming.length) {
    occurrenceList.appendChild(el("p", { class: "bills-empty" }, "No unpaid bills are scheduled yet."));
  } else {
    upcoming.forEach((occurrence) => {
      const name = String(occurrence.name || "Bill");
      const date = String(occurrence.dueDate || "");
      const recurrence = occurrence.recurrence;
      const amount = billUnpaidAmount(occurrence);
      const row = el("article", { class: "bills-row" });
      const main = el("div", { class: "bills-row__main" });
      main.appendChild(el("strong", { class: "bills-row__name" }, name));
      main.appendChild(el("div", { class: "bills-row__meta" }, fmtDay(date) + " · " + billRecurrenceLabel(recurrence)));
      const right = el("div", { class: "bills-row__right" });
      right.appendChild(el("strong", { class: "bills-row__amount num" }, fmtRM(amount)));
      const actions = el("div", { class: "bills-row__actions" });
      if (occurrence.billId != null && date) {
        const pay = el("button", {
          class: "btn btn--ink btn-small",
          type: "button",
          "aria-label": "Pay " + name + " bill, " + fmtRM(amount)
        }, "Pay a bill");
        pay.addEventListener("click", () => startScheduledBillPayment({
          billId: occurrence.billId,
          name,
          dueDate: date,
          unpaidAmount: amount
        }));
        actions.appendChild(pay);
      }
      right.appendChild(actions);
      row.appendChild(main);
      row.appendChild(right);
      occurrenceList.appendChild(row);
    });
  }

  const scheduleList = $("bills-schedules-list");
  scheduleList.replaceChildren();
  if (!bills.length) {
    scheduleList.appendChild(el("p", { class: "bills-empty" }, "No schedules yet. Add a bill to remember its next due date."));
    return;
  }
  bills.forEach((bill) => {
    const row = el("article", { class: "bills-row bills-row--schedule" });
    const main = el("div", { class: "bills-row__main" });
    main.appendChild(el("strong", { class: "bills-row__name" }, bill.name || "Bill"));
    main.appendChild(el("div", { class: "bills-row__meta" }, fmtRM(bill.amount) + " · " + billRecurrenceLabel(bill.recurrence) + " · First due " + fmtDay(bill.dueDate)));
    const actions = el("div", { class: "bills-row__actions" });
    const edit = el("button", {
      class: "btn btn-small",
      type: "button",
      "aria-label": "Edit " + (bill.name || "bill") + " schedule"
    }, "Edit");
    edit.addEventListener("click", () => openBillEditor(bill));
    const remove = el("button", {
      class: "btn btn-small btn--danger-quiet",
      type: "button",
      "aria-label": "Delete " + (bill.name || "bill") + " schedule"
    }, "Delete");
    remove.addEventListener("click", () => deleteBillSchedule(bill));
    actions.appendChild(edit);
    actions.appendChild(remove);
    row.appendChild(main);
    row.appendChild(actions);
    scheduleList.appendChild(row);
  });
}

async function refreshBills() {
  try {
    const result = await api("GET", "/api/bills");
    billsData = {
      bills: Array.isArray(result && result.bills) ? result.bills : [],
      occurrences: Array.isArray(result && result.occurrences) ? result.occurrences : [],
      unpaidTotal: Number(result && result.unpaidTotal) || 0
    };
    renderBills();
    return billsData;
  } catch (e) {
    billsData = { bills: [], occurrences: [], unpaidTotal: 0 };
    $("bills-upcoming-count").textContent = "";
    $("bills-upcoming-count").hidden = true;
    $("bills-unpaid-total").textContent = "—";
    $("bills-total-caption").textContent = "Bills unavailable";
    $("bills-occurrences").replaceChildren(el("p", { class: "bills-empty" }, "Bills are unavailable. Try again in a moment."));
    $("bills-schedules-list").replaceChildren(el("p", { class: "bills-empty" }, "Schedules are unavailable."));
    return null;
  }
}

function showBillsList(focus) {
  $("bills-list-view").hidden = false;
  $("bills-form-view").hidden = true;
  $("bills-list-actions").hidden = false;
  $("bills-dialog-title").textContent = "Upcoming bills";
  if (focus) $("btn-schedule-bill").focus();
}

function openBillEditor(bill) {
  const form = $("bills-form");
  form.reset();
  const todayMY = new Date().toLocaleDateString("sv-SE", {timeZone: "Asia/Kuala_Lumpur"});
  const firstDue = $("bill-due-date");
  firstDue.min = bill && bill.dueDate < todayMY ? bill.dueDate : todayMY;
  firstDue.oninput = () => {
    firstDue.min = bill && firstDue.value === bill.dueDate && bill.dueDate < todayMY ? bill.dueDate : todayMY;
  };
  $("bills-form-error").textContent = "";
  if (bill) {
    form.dataset.mode = "edit";
    form.dataset.editId = String(bill.id);
    $("bill-name").value = bill.name || "";
    $("bill-amount").value = Number(bill.amount).toFixed(2);
    $("bill-due-date").value = String(bill.dueDate || "").slice(0, 10);
    $("bill-recurrence").value = bill.recurrence === "ONCE" ? "ONCE" : "MONTHLY";
    $("bills-form-title").textContent = "Edit bill schedule";
    $("bills-dialog-title").textContent = "Edit bill";
    $("bills-form-submit").textContent = "Save changes";
  } else {
    form.dataset.mode = "create";
    delete form.dataset.editId;
    firstDue.value = todayMY;
    $("bills-form-title").textContent = "Schedule a bill";
    $("bills-dialog-title").textContent = "Schedule a bill";
    $("bills-form-submit").textContent = "Save schedule";
  }
  $("bills-list-view").hidden = true;
  $("bills-form-view").hidden = false;
  $("bills-list-actions").hidden = true;
  $("bill-name").focus();
}

async function deleteBillSchedule(bill) {
  const name = String(bill.name || "this bill");
  if (!confirm("Delete the " + name + " bill schedule?")) return;
  try {
    await api("DELETE", "/api/bills/" + encodeURIComponent(bill.id));
    hideExceptionBanner();
    await refreshAll();
  } catch (e) { /* banner already shown by api() */ }
}

$("btn-view-bills").addEventListener("click", async () => {
  showBillsList(false);
  if (!$("bills-dialog").open) $("bills-dialog").showModal();
  $("bills-close").focus();
  try { await refreshBills(); } catch (e) { /* refreshBills renders the unavailable state */ }
});
$("bills-close").addEventListener("click", () => $("bills-dialog").close());
$("bills-dialog").addEventListener("click", (event) => {
  if (event.target === $("bills-dialog")) $("bills-dialog").close();
});
$("bills-dialog").addEventListener("close", () => showBillsList(false));
$("btn-schedule-bill").addEventListener("click", () => openBillEditor(null));
$("bills-back").addEventListener("click", () => showBillsList(true));
$("bills-form-cancel").addEventListener("click", () => showBillsList(true));
$("bills-form").addEventListener("submit", async (event) => {
  event.preventDefault();
  const form = event.currentTarget;
  const name = $("bill-name").value.trim();
  const amount = Number($("bill-amount").value);
  const dueDate = $("bill-due-date").value;
  const recurrence = $("bill-recurrence").value;
  if (!name || !Number.isFinite(amount) || amount <= 0 || !dueDate) {
    $("bills-form-error").textContent = "Enter a bill name, positive amount, and due date.";
    return;
  }
  const editing = form.dataset.mode === "edit" && form.dataset.editId;
  const button = $("bills-form-submit");
  button.disabled = true;
  $("bills-form-error").textContent = "";
  try {
    await api(editing ? "PUT" : "POST", editing ? "/api/bills/" + encodeURIComponent(form.dataset.editId) : "/api/bills", {
      name,
      amount: amount.toFixed(2),
      dueDate,
      recurrence
    });
    hideExceptionBanner();
    await refreshAll();
    showBillsList(true);
  } catch (e) {
    $("bills-form-error").textContent = e && e.message ? e.message : "The schedule could not be saved.";
  } finally {
    button.disabled = false;
  }
});

function startScheduledBillPayment(occurrence) {
  const amount = Number(occurrence.unpaidAmount);
  if (!occurrence.billId || !occurrence.dueDate || !Number.isFinite(amount) || amount <= 0) return;
  $("bills-dialog").close();
  selectTab("banking");
  setBankingTask("bills");
  scheduledPaymentContext = {
    billId: String(occurrence.billId),
    dueDate: String(occurrence.dueDate).slice(0, 10),
    name: String(occurrence.name || "Bill"),
    unpaidAmount: amount
  };
  $("bill-scheduled-name").textContent = scheduledPaymentContext.name + " · due " + fmtDay(scheduledPaymentContext.dueDate);
  $("bill-scheduled-remaining").textContent = "Outstanding " + fmtRM(amount) + ". You can pay part or all of this amount.";
  $("bill-scheduled-context").hidden = false;
  const amountInput = $("bill-payment-amount");
  setCents(amountInput, 0);
  $("bill-scheduled-amount-help").textContent = "Amount must not exceed the outstanding " + fmtRM(amount) + ".";
  $("bill-scheduled-amount-help").hidden = false;
  amountInput.setCustomValidity("");
  setUtilityFieldsVisible(false);
  amountInput.focus();
}

function setUtilityFieldsVisible(visible) {
  $("utility-bill-fields").hidden = !visible;
  $("bill-form").querySelectorAll('input[name="savedBill"]').forEach((r) => { r.disabled = !visible; });
  if (!visible) closeAddBill();
}

function clearScheduledBillPayment() {
  if (!scheduledPaymentContext) return;
  scheduledPaymentContext = null;
  setUtilityFieldsVisible(true);
  $("bill-scheduled-context").hidden = true;
  $("bill-scheduled-name").textContent = "";
  $("bill-scheduled-remaining").textContent = "";
  $("bill-scheduled-amount-help").hidden = true;
  $("bill-payment-amount").setCustomValidity("");
  setCents($("bill-payment-amount"), 0);
}

function validateScheduledPaymentAmount() {
  if (!scheduledPaymentContext) return true;
  const amountInput = $("bill-payment-amount");
  const value = centsOf(amountInput) / 100;
  const exceeds = value > scheduledPaymentContext.unpaidAmount + 0.000001;
  amountInput.setCustomValidity(exceeds ? "Amount cannot exceed the outstanding bill amount of " + fmtRM(scheduledPaymentContext.unpaidAmount) + "." : "");
  $("bill-scheduled-amount-help").textContent = exceeds
    ? "Amount cannot exceed the outstanding " + fmtRM(scheduledPaymentContext.unpaidAmount) + "."
    : "Amount must not exceed the outstanding " + fmtRM(scheduledPaymentContext.unpaidAmount) + ".";
  return !exceeds;
}
$("bill-payment-amount").addEventListener("cents", validateScheduledPaymentAmount);
$("bill-scheduled-clear").addEventListener("click", clearScheduledBillPayment);

/* ---------- accounts CRUD ---------- */
let accountsCache = [];

/* ---------- connected banks & e-wallets (read-only mock connectors) ---------- */
let providersCache = [];
let providerByAccount = new Map();
let connectCode = null;
let connectReturnFocus = null;

/* Provider logo tile; falls back to the provider's two-letter initials when the image fails. */
function providerLogo(p, size) {
  const initials = String(p.label || "?").trim().slice(0, 2).toUpperCase();
  if (!p.logo) return '<span class="prov-logo prov-logo--' + size + '">' + esc(initials) + '</span>';
  return '<span class="prov-logo prov-logo--' + size + '">' +
    '<img src="' + esc(p.logo) + '" alt="" loading="lazy" data-initials="' + esc(initials) + '"></span>';
}
/* error does not bubble, so the listener runs in capture phase on document (same as bankLogoCheck). */
const provLogoCheck = (e) => {
  const t = e.target;
  if (!t || !t.classList || t.tagName !== "IMG" || !t.hasAttribute("data-initials")) return;
  const span = t.parentElement;
  if (!span || !span.classList.contains("prov-logo")) return;
  span.textContent = t.getAttribute("data-initials") || "";
};
document.addEventListener("error", provLogoCheck, true);

/* Display-only relative time for the last sync stamp (the timestamp itself comes from Java). */
function fmtAgo(iso) {
  if (!iso) return "Not synced yet";
  const then = Date.parse(iso);
  if (Number.isNaN(then)) return "Not synced yet";
  const sec = Math.max(0, Math.floor((Date.now() - then) / 1000));
  if (sec < 60) return "Synced just now";
  const min = Math.floor(sec / 60);
  if (min < 60) return "Synced " + min + " min ago";
  const h = Math.floor(min / 60);
  if (h < 24) return "Synced " + h + " h ago";
  const d = Math.floor(h / 24);
  return "Synced " + d + (d === 1 ? " day ago" : " days ago");
}

async function refreshProviders() {
  try {
    const r = await api("GET", "/api/providers");
    providersCache = Array.isArray(r && r.providers) ? r.providers : [];
    providerByAccount = new Map();
    providersCache.forEach((p) => {
      (p.accounts || []).forEach((acct) => {
        providerByAccount.set(acct.accountId, { code: p.code, label: p.label, logo: p.logo, status: acct.status, lastSynced: acct.lastSynced });
      });
    });
    renderProviders();
    /* E20: re-render the accounts views when accounts loaded before providers. */
    if (accountsCache && accountsCache.length) renderAccountsTable();
  } catch (e) {
    /* banner already shown by api() */
    if (!providersCache.length && $("providers-list")) $("providers-list").innerHTML = '<p class="muted">Could not load connected banks.</p>';
  }
}

function renderProviders() {
  const box = $("providers-list");
  if (!box) return;
  const linked = providersCache.filter((p) => p.status !== "NOT_CONNECTED");
  const anyConnected = providersCache.some((p) => p.status === "CONNECTED");
  const syncAll = $("btn-sync-all");
  if (syncAll) syncAll.hidden = !anyConnected;
  if (!linked.length) {
    box.innerHTML = '<p class="muted">No banks or e-wallets connected yet.</p>';
    return;
  }
  box.innerHTML = "";
  linked.forEach((p) => {
    const row = el("div", { class: "providers-row" + (p.status === "DISCONNECTED" ? " providers-row--off" : "") });
    const accounts = p.accounts || [];
    const names = accounts.map((acct) => acct.name).filter(Boolean).join(", ") || p.code;
    row.innerHTML =
      '<span class="providers-row__logo">' + providerLogo(p, 32) + '</span>' +
      '<div class="providers-row__main"><div class="providers-row__name" title="' + esc(p.label) + '">' + esc(p.label) + '</div>' +
      '<div class="providers-row__meta" title="' + esc(names) + '">' + esc(names) + '</div>' +
      '<div class="providers-row__status">' + esc(p.status === "CONNECTED" ? fmtAgo(p.lastSynced) : "Disconnected · kept as manual") + '</div></div>' +
      '<div class="providers-row__actions"></div>';
    const actions = row.querySelector(".providers-row__actions");
    if (p.status === "CONNECTED") {
      const sync = el("button", { class: "section-link", type: "button" }, "Sync");
      sync.addEventListener("click", async () => {
        try { await api("POST", "/api/providers/" + encodeURIComponent(p.code) + "/sync", {}); await refreshAll(); } catch (e) { /* banner shown */ }
      });
      const disc = el("button", { class: "section-link section-link--danger", type: "button" }, "Disconnect");
      disc.addEventListener("click", async () => {
        if (!confirm("Disconnect " + p.label + "? Its accounts and history stay in your ledger as manual accounts.")) return;
        try { await api("DELETE", "/api/providers/" + encodeURIComponent(p.code)); await refreshAll(); } catch (e) { /* banner shown */ }
      });
      actions.appendChild(sync); actions.appendChild(disc);
    } else {
      const rec = el("button", { class: "section-link", type: "button" }, "Reconnect");
      rec.addEventListener("click", () => openConnect(p.code));
      actions.appendChild(rec);
    }
    box.appendChild(row);
  });
}

$("btn-sync-all").addEventListener("click", async () => {
  try { await api("POST", "/api/providers/sync", {}); await refreshAll(); } catch (e) { /* banner shown */ }
});

/* Connect dialog: pick provider -> simulated consent -> result. Read-only; linking happens in Java. */
function connectPickButton(p) {
  const connected = p.status === "CONNECTED";
  const btn = el("button", { class: "connect-pick", type: "button" });
  if (connected) btn.setAttribute("disabled", "");
  btn.innerHTML = providerLogo(p, 40) +
    '<span class="connect-pick__label" title="' + esc(p.label) + '">' + esc(p.label) + '</span>' +
    '<span class="connect-pick__tag">' + (connected ? "Connected" : (p.status === "DISCONNECTED" ? "Reconnect" : p.kind === "BANK" ? "Bank" : "E-wallet")) + '</span>';
  if (!connected) btn.addEventListener("click", () => { connectCode = p.code; showConnectConsent(p); });
  return btn;
}

function showConnectStep(step) {
  $("connect-step-pick").hidden = step !== "pick";
  $("connect-step-consent").hidden = step !== "consent";
  $("connect-step-done").hidden = step !== "done";
}

function showConnectConsent(p) {
  $("connect-brand").innerHTML = providerLogo(p, 40) + '<span class="connect-brand__label">' + esc(p.label) + '</span>';
  $("connect-label").textContent = p.label;
  showConnectStep("consent");
}

function renderConnectGrids() {
  const banks = providersCache.filter((p) => p.kind === "BANK");
  const wallets = providersCache.filter((p) => p.kind !== "BANK");
  const gridB = $("connect-grid-bank");
  const gridE = $("connect-grid-ewallet");
  gridB.innerHTML = ""; gridE.innerHTML = "";
  banks.forEach((p) => gridB.appendChild(connectPickButton(p)));
  wallets.forEach((p) => gridE.appendChild(connectPickButton(p)));
}

function openConnect(code) {
  connectReturnFocus = document.activeElement;
  const dlg = $("connect-dialog");
  dlg.prepend($("exception-banner"));
  renderConnectGrids();
  connectCode = code || null;
  if (connectCode) {
    const p = providersCache.find((x) => x.code === connectCode);
    if (p) showConnectConsent(p); else showConnectStep("pick");
  } else {
    showConnectStep("pick");
  }
  dlg.showModal();
}

$("btn-overview-connect").addEventListener("click", () => openConnect(null));
$("btn-first-connect").addEventListener("click", () => openConnect(null));
$("btn-connect-provider").addEventListener("click", () => openConnect(null));
$("connect-back").addEventListener("click", () => showConnectStep("pick"));
$("connect-close").addEventListener("click", () => $("connect-dialog").close());
$("connect-done").addEventListener("click", () => $("connect-dialog").close());

$("connect-allow").addEventListener("click", async () => {
  if (!connectCode) return;
  const code = connectCode;
  const p = providersCache.find((x) => x.code === code);
  const btn = $("connect-allow");
  const original = btn.textContent;
  btn.disabled = true;
  btn.textContent = "Connecting…";
  try {
    const r = await api("POST", "/api/providers/" + encodeURIComponent(code) + "/link", {});
    const imported = r && Number.isFinite(r.imported) ? r.imported : 0;
    const provider = (r && r.provider) || p || { label: code };
    $("connect-done-brand").innerHTML = providerLogo(provider, 40) + '<span class="connect-brand__label">' + esc(provider.label) + '</span>';
    $("connect-done-text").textContent = "Connected " + provider.label + ". " +
      (imported > 0 ? "Imported " + imported + " transaction" + (imported === 1 ? "" : "s") + "." : "No new transactions.");
    const list = $("connect-done-accounts");
    list.innerHTML = "";
    ((provider && provider.accounts) || []).forEach((acct) => {
      const li = el("li");
      li.textContent = (acct.name || acct.accountId || "") + (acct.accountId ? " (" + acct.accountId + ")" : "");
      list.appendChild(li);
    });
    showConnectStep("done");
    await refreshAll();
  } catch (e) {
    /* banner shown; stay on the consent step (E16) */
  } finally {
    btn.disabled = false;
    btn.textContent = original;
  }
});

$("connect-dialog").addEventListener("close", () => {
  $("workspaces").prepend($("exception-banner"));
  connectCode = null;
  showConnectStep("pick");
  const visible = (n) => n && n.offsetParent !== null;
  if (connectReturnFocus && document.contains(connectReturnFocus) && visible(connectReturnFocus)) connectReturnFocus.focus();
  else if (visible($("btn-connect-provider"))) $("btn-connect-provider").focus();
  else if (visible($("btn-overview-connect"))) $("btn-overview-connect").focus();
  connectReturnFocus = null;
});
async function refreshAccounts() {
  try {
    accountsCache = await api("GET", "/api/accounts");
    $("side-account-meta").textContent = accountsCache.length + (accountsCache.length === 1 ? " account" : " accounts");
    renderAccountsTable();
    syncAccountSelects();
  } catch (e) { /* banner shown */ }
}

/* Display-only mirrors of server rules shown on the cards (the Java backend enforces them). */
const ACCOUNT_STYLE = {
  SAVINGS: { label: "Savings", cls: "savings" },
  STUDENT_EWALLET: { label: "Student e-wallet", cls: "ewallet" },
  STABLECOIN: { label: "USDT stablecoin", cls: "usdt" }
};
const EWALLET_CAP = 1500, STABLECOIN_FEE = 1, SAVINGS_RATE_PCT = 2.5;
/* Linked cards take a dark tone of their bank's colour, so cards of the same type look different. */
const PROVIDER_CARD_BG = {
  MAYBANK: "#5B5317", CIMB: "#6B1E22", PBB: "#7A1F3D", RHB: "#14505A", HLB: "#1E3550", AMBANK: "#3F1717",
  TNG: "#1F3B6E", BOOST: "#6A1F2B", SHOPEEPAY: "#7A3218", GXBANK: "#3A2560", BOOSTBANK: "#26282D", AEON: "#5C1F4A", RYT: "#23246B"
};
function cardBgFor(accountId) {
  const prov = providerByAccount.get(accountId);
  return prov && PROVIDER_CARD_BG[prov.code] ? PROVIDER_CARD_BG[prov.code] : "";
}
const fmtWhole = (n) => Number.isInteger(n) ? n.toLocaleString("en-MY")
  : n.toLocaleString("en-MY", { minimumFractionDigits: 2, maximumFractionDigits: 2 });

function accountRule(a) {
  const bal = Number(a.balance) || 0;
  if (a.type === "SAVINGS") {
    const reserve = Number(a.extraField) || 0;
    return (reserve > 0 ? "RM " + fmtWhole(reserve) + " reserve" : "No reserve") + " \u00b7 " + SAVINGS_RATE_PCT + "% p.a.";
  }
  if (a.type === "STUDENT_EWALLET") return "Cap RM " + fmtWhole(EWALLET_CAP) + " \u00b7 " + Math.max(0, Math.round((bal / EWALLET_CAP) * 100)) + "% used";
  if (a.type === "STABLECOIN") return "RM " + fmtWhole(STABLECOIN_FEE) + " fee each send";
  return a.extraField ? String(a.extraField) : "";
}

/* One bank card; shared by the Overview grid and the Demos Director panel. */
function bankCardElement(a, ruleText) {
  const st = ACCOUNT_STYLE[a.type] || { label: prettyType(a.type), cls: "usdt" };
  const rule = ruleText;
  const card = el("article", { class: "bank-card bank-card--" + st.cls, "data-id": a.id });
  const prov = providerByAccount.get(a.id);
  const bg = cardBgFor(a.id);
  if (bg) card.style.setProperty("--card-bg", bg);
  const ruleWithProv = prov ? rule + " · " + (prov.status === "CONNECTED" ? fmtAgo(prov.lastSynced) : "Disconnected") : rule;
  card.innerHTML =
    '<div class="bank-card__top"><span class="bank-card__meta">' + (prov ? '<span class="bank-card__prov" title="' + esc(prov.label) + '">' + providerLogo(prov, 20) + '</span>' : "") + '<span class="bank-card__type">' + esc(st.label) + '</span></span><span class="bank-card__id" title="' + esc(a.id) + '">' + esc(a.id) + '</span></div>' +
    '<div class="bank-card__mid"><span class="bank-card__chip" aria-hidden="true"><span></span><span></span><span></span><span></span><span></span><span></span></span>' +
    '<span class="bank-card__balance num" title="' + esc(fmtSigned(a.balance)) + '">' + esc(fmtSigned(a.balance)) + '</span></div>' +
    '<div class="bank-card__bottom"><div class="bank-card__name" title="' + esc(a.name) + '">' + esc(a.name) + '</div>' +
    '<div class="bank-card__rule" title="' + esc(ruleWithProv) + '">' + esc(ruleWithProv) + '</div></div>';
  return card;
}

function renderAccountCards() {
  const grid = $("accounts-grid");
  grid.innerHTML = "";
  grid.classList.toggle("hidden", !accountsCache.length);
  accountsCache.forEach((a) => {
    grid.appendChild(bankCardElement(a, accountRule(a)));
  });
}

function renderAccountsTable() {
  const tb = $("accounts-tbody");
  tb.innerHTML = "";
  renderAccountCards();
  $("first-account").classList.toggle("hidden", accountsCache.length > 0);
  $("btn-statement").disabled = !accountsCache.length;
  if (!accountsCache.length) {
    tb.appendChild(el("tr", null, "")).appendChild(el("td", { colspan: "6", class: "empty-cell" }, "No accounts — add one."));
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
      `<td class="amt" data-label="ID">${esc(a.id)}</td>` +
      `<td data-label="Type"><span class="type-pill type-${esc(a.type || a.recordType || "")}">${esc(a.type || a.recordType || "")}</span></td>` +
      `<td data-label="Source">${(function () { const pr = providerByAccount.get(a.id); if (!pr) return '<span class="src-cell">Manual</span>'; return '<span class="src-cell">' + providerLogo(pr, 16) + ' ' + esc(pr.label) + (pr.status === "DISCONNECTED" ? ' · disconnected' : '') + '</span>'; })()}</td>` +
      `<td data-label="Name">${esc(a.name)}</td>` +
      `<td class="amt" data-label="Balance">${fmtRM(a.balance)}</td>` +
      `<td class="row-actions"></td>`;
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
    const first = form.querySelector("input:not([type=hidden]), select");
    if (first) first.focus();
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
    form.elements.id.focus();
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
/* crypto.randomUUID exists only on secure origins (https, localhost). A phone that reaches the
   server over plain http on a LAN or emulator address (http://10.0.2.2:8080) gets this fallback. */
function newUuid() {
  if (window.crypto && typeof crypto.randomUUID === "function") return crypto.randomUUID();
  const b = crypto.getRandomValues(new Uint8Array(16));
  b[6] = (b[6] & 0x0f) | 0x40;
  b[8] = (b[8] & 0x3f) | 0x80;
  const h = Array.from(b, (x) => x.toString(16).padStart(2, "0")).join("");
  return h.slice(0, 8) + "-" + h.slice(8, 12) + "-" + h.slice(12, 16) + "-" + h.slice(16, 20) + "-" + h.slice(20);
}
function localToday() {
  const now = new Date();
  return now.getFullYear() + "-" + String(now.getMonth() + 1).padStart(2,"0") + "-" + String(now.getDate()).padStart(2,"0");
}
function openReceipt(event, advanced = false) {
  receiptOpener = event.currentTarget;
  receiptForm.reset();
  receiptForm.elements.id.value = "T-" + newUuid();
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
/* Bank statement lives in its own dialog, opened from the History head (A2/A3). */
$("btn-statement").addEventListener("click", () => {
  const dlg = $("statement-dialog");
  setMonthField($("statement-form").querySelector("[data-month-field]"), $("ledger-month").value || currentMonthYM());
  $("statement-result").innerHTML = "";
  dlg.prepend($("exception-banner"));
  dlg.showModal();
});
$("statement-close").addEventListener("click", () => $("statement-dialog").close());
$("statement-dialog").addEventListener("close", () => {
  $("workspaces").prepend($("exception-banner"));
  $("btn-statement").focus();
});

function closeReceipt() { if (!savingExpense) receipt.close(); }
$("tx-form-cancel").addEventListener("click", closeReceipt);
$("receipt-cancel").addEventListener("click", closeReceipt);
receipt.addEventListener("cancel", event => { if (savingExpense) event.preventDefault(); });
receipt.addEventListener("close", () => {
  $("workspaces").prepend($("exception-banner"));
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
    const actions = el("td", { class: "row-actions" }, "");
    const group = el("div", { class: "budget-row-actions", role: "group", "aria-label": b.category + " budget actions" });
    const edit = el("button", { type: "button" }, "Edit");
    edit.insertAdjacentHTML("afterbegin", ico("pencil"));
    edit.addEventListener("click", () => openBudgetEdit(b));
    const del = el("button", { type: "button", class: "budget-delete" }, "Delete");
    del.insertAdjacentHTML("afterbegin", ico("trash"));
    del.addEventListener("click", async () => {
      if (!confirm(`Delete budget ${b.id} (${b.category})?`)) return;
      try { await api("DELETE", "/api/budgets/" + encodeURIComponent(b.id)); await refreshAll(); } catch (e) {}
    });
    group.append(edit, del);
    actions.appendChild(group);
    tr.innerHTML =
      `<td class="amt" data-label="ID">${esc(b.id)}</td>` +
      `<td data-label="Category">${esc(b.category)}</td>` +
      `<td class="amt" data-label="Limit">${fmtRM(b.monthlyLimit ?? b.limit)}</td>` +
      `<td class="amt" data-label="Alert">${esc(b.alertThresholdPct ?? "—")}${b.alertThresholdPct != null ? "%" : ""}</td>` +
      `<td class="amt" data-label="Month">${esc(b.month || "—")}</td>` +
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

const accountName = (id) => { const a = accountsCache.find((x) => x.id === id); return a ? a.name : (id || ""); };
const monthLabel = (ym) => { const [y, m] = String(ym).split("-").map(Number); return (MONTH_NAMES[m - 1] || ym) + " " + y; };
function txAmountText(t) {
  const type = t.type || "";
  return (type === "EXPENSE" ? "-" : type === "INCOME" ? "+" : "") + fmtRM(t.amount);
}
/* Who the money went to: the target account for transfers, the stored recipient text for payments. Income has none. */
function txRecipient(t) {
  const type = t.type || "";
  if (type === "TRANSFER") return accountName(t.targetAccountId);
  if (type !== "EXPENSE") return "";
  if (t.category === "Loan Repayment") return ""; // extraField is the loan id, not a recipient
  return t.extraField || "";
}
const isUnusual = (t) => !!(t.flagged || (window.__flaggedTxIds && window.__flaggedTxIds.has(t.id)));

/* Recent transactions: selected month, newest first, grouped by day. */
async function refreshRecent() {
  const month = $("ledger-month").value;
  try {
    const list = await api("GET", "/api/transactions?" + new URLSearchParams({month, sortBy: "date", order: "desc"}).toString());
    if (month !== $("ledger-month").value) return;
    renderRecent(Array.isArray(list) ? list : (list.transactions || []), month);
  } catch (e) {
    $("recent-list").innerHTML = '<p class="muted">Recent transactions unavailable.</p>';
  }
}

function renderRecent(txs, month) {
  const box = $("recent-list");
  box.innerHTML = "";
  if (!txs.length) {
    const empty = el("div", { class: "empty-box" });
    empty.appendChild(el("p", null, "Nothing recorded in " + monthLabel(month) + " yet."));
    box.appendChild(empty);
    return;
  }
  let group = null, lastDate = null, list = null;
  txs.slice(0, 8).forEach((t) => {
    if (t.date !== lastDate) {
      lastDate = t.date;
      group = el("div", { class: "day-group" });
      group.appendChild(el("div", { class: "day-header" }, fmtDayHeader(t.date)));
      list = el("ul", { class: "tx-list" });
      group.appendChild(list);
      box.appendChild(group);
    }
    const type = t.type || "";
    const key = catKey(t.category, type);
    const title = t.description || t.category || type;
    const sub = type === "TRANSFER"
      ? accountName(t.accountId) + " \u2192 " + accountName(t.targetAccountId)
      : (t.category || "") + " \u00b7 " + accountName(t.accountId);
    const li = el("li", { class: "tx-item cat-" + key, "data-transaction-id": t.id });
    li.innerHTML =
      '<span class="icon-circle icon-circle--36" aria-hidden="true">' + ico(catIcon(key)) + '</span>' +
      '<div class="tx-body"><div class="tx-title-row"><span class="tx-title ellipsis" title="' + esc(title) + '">' + esc(title) + '</span>' +
      (isUnusual(t) ? '<span class="pill pill--unusual">unusual</span>' : '') + '</div>' +
      '<div class="tx-sub ellipsis" title="' + esc(sub) + '">' + esc(sub) + '</div></div>' +
      '<div class="tx-amt-col"><div class="tx-amt num' + (type === "INCOME" ? " tx-amt--income" : "") + '">' + esc(txAmountText(t)) + '</div></div>';
    list.appendChild(li);
  });
}

function renderTransactionsTable(txs) {
  const tb = $("transactions-tbody");
  tb.innerHTML = "";
  if (!txs.length) {
    const cell = el("td", {colspan:"6", class:"empty-cell"}, accountsCache.length ? "No entries match this view. Deposits, withdrawals, transfers and payments appear here." : "Add an account to start.");
    tb.appendChild(el("tr")).appendChild(cell);
  }
  txs.forEach(t => {
    const tr = el("tr", {"data-transaction-id":t.id, class:"tx-row"});
    const type = t.type || "";
    const key = catKey(t.category, type);
    const title = t.description || t.category || type;
    const acct = accountName(t.accountId);
    const recip = txRecipient(t);
    tr.innerHTML =
      '<td class="tx-date col-date">' + esc(fmtDay(t.date)) + '</td>' +
      '<td class="col-desc"><div class="entry-summary"><span class="ellipsis" title="' + esc(title) + '">' + esc(title) + '</span>' +
        (isUnusual(t) ? '<span class="pill pill--unusual">unusual</span>' : '') + '</div>' +
        '<details class="entry-detail"><summary>Transaction details</summary><p>' +
        esc(t.accountId) + (t.targetAccountId ? ' \u2192 ' + esc(t.targetAccountId) : '') + ' \u00b7 ' + esc(t.category) + ' \u00b7 ' + esc(type) +
        '</p><p>Reference: ' + esc(t.id) + '</p></details></td>' +
      '<td class="col-cat"><span class="cat-cell cat-' + key + '"><span class="icon-circle icon-circle--24" aria-hidden="true">' + ico(catIcon(key)) +
        '</span><span class="ellipsis" title="' + esc(t.category) + '">' + esc(t.category) + '</span></span></td>' +
      '<td class="col-acct"><span class="acct-cell">' + (function () { const pr = providerByAccount.get(t.accountId); return pr ? '<span class="acct-cell__logo">' + providerLogo(pr, 16) + '</span>' : ""; })() + '<span class="ellipsis" title="' + esc(acct) + '">' + esc(acct) + '</span></span></td>' +
      '<td class="col-recip' + (recip ? '' : ' col-recip--empty') + '"><span class="ellipsis" title="' + esc(recip) + '">' + esc(recip || "\u2014") + '</span></td>' +
      '<td class="col-amt num' + (type === "INCOME" ? ' tx-amt--income' : '') + '">' + esc(txAmountText(t)) + '</td>';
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
      const button = el("button", {class:"btn btn--ghost", type:"button"}, "View transaction");
      button.addEventListener("click", async () => {
        $("tx-filter-form").reset();
        $("ledger-month").value = savedTransaction.date.slice(0,7);
        $("tx-filter-q").value = savedTransaction.id;
        txFilterState = {accountId:"", category:"", type:"", q:savedTransaction.id, sortBy:"date", order:"desc"};
        updateMonthHeading();
        selectTab("history");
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

/* "Wrong token" helper under the token field: shown when the server answers 401/403 to an officer call. */
function showOfficerHelp(on) { $("officer-help").hidden = !on; }
function noteOfficerError(e) { if (e && (e.status === 401 || e.status === 403)) showOfficerHelp(true); }
function updateTokenNotes() {
  const has = !!$("officer-token").value.trim();
  document.querySelectorAll(".loan-card__note").forEach((n) => { n.hidden = has; });
}

/* ---------- task list (the #banking-task select stays the single source of truth) ---------- */
function setBankingTask(task) {
  const sel = $("banking-task");
  sel.value = task;
  sel.dispatchEvent(new Event("change", { bubbles: true }));
}
function applyBankingTask(task) {
  if (task !== "bills") { clearScheduledBillPayment(); closeAddBill(); }
  document.querySelectorAll("[data-banking-task]").forEach((panel) => {
    panel.hidden = panel.dataset.bankingTask !== task;
  });
  document.querySelectorAll(".bank-nav__btn").forEach((b) => {
    const on = b.dataset.task === task;
    b.classList.toggle("active", on);
    if (on) b.setAttribute("aria-current", "true"); else b.removeAttribute("aria-current");
  });
  if (!goingTo && document.body.dataset.tab === "banking" && TASK_DEST[task]) markDest(TASK_DEST[task]);
}

/* ---------- payees ---------- */
const payeeInitials = (name) => {
  const parts = String(name || "").trim().split(/\s+/).filter(Boolean);
  if (!parts.length) return "?";
  const first = Array.from(parts[0])[0] || "";
  const last = parts.length > 1 ? (Array.from(parts[parts.length - 1])[0] || "") : "";
  return (first + last).toUpperCase();
};
const payeeSub = (p) => PROXY_LABEL[p.proxyType] + " " + dnDisplay(p.proxyType, p.proxyValue || "") + (p.bankName ? " \u00b7 " + p.bankName : "");

/* Bank logo avatar: logos are bundled files under web/banks/. The two-letter initials sit
   underneath the image, so a missing file (404) or a bank with no logo just shows the initials. */
const bankAvatar = (bankName) => {
  const initials = esc(payeeInitials(bankName));
  const bank = (dnBanks || []).find((b) => b.name === bankName);
  const logo = bank && bank.logo ? String(bank.logo) : "";
  if (!logo) return '<span class="avatar avatar--bank" aria-hidden="true">' + initials + "</span>";
  return '<span class="avatar avatar--bank" aria-hidden="true">' + initials +
    '<img class="bank-logo" src="' + esc(logo) + '" alt="" loading="lazy"></span>';
};
/* error does not bubble, so the listener runs in capture phase on document. */
const bankLogoCheck = (e) => {
  const t = e.target;
  if (!t || !t.classList || !t.classList.contains("bank-logo")) return;
  t.remove();
};
document.addEventListener("error", bankLogoCheck, true);

async function refreshPayees() {
  try {
    const list = await api("GET", "/api/payees");
    payeesCache = Array.isArray(list) ? list : [];
    renderPayees();
  } catch (e) {}
}

/* ---------- saved bills (utility billers) ---------- */
let billersCache = null;
let savedBillsCache = [];
let pendingSavedBillId = "";
let savedBillJustAdded = false;
let billerPickerRendered = false;

async function ensureBillers() {
  if (billersCache) return billersCache;
  const data = await api("GET", "/api/payments/billers");
  billersCache = Array.isArray(data && data.billers) ? data.billers : [];
  return billersCache;
}

async function refreshSavedBills() {
  try {
    const list = await api("GET", "/api/saved-bills");
    savedBillsCache = Array.isArray(list) ? list : [];
  } catch (e) {
    savedBillsCache = [];
    renderSavedBills();
    return;
  }
  renderSavedBills();
}

const billerByCode = (code) => (billersCache || []).find((b) => b.code === code) || null;

/* Biller logo avatar, same markup and 404 fallback as bankAvatar: initials sit under the image. */
const billerAvatar = (label, logo) => {
  const parts = String(label || "").trim().split(/\s+/).filter(Boolean);
  const first = parts.length ? (Array.from(parts[0])[0] || "") : "";
  const second = parts.length > 1 ? (Array.from(parts[1])[0] || "") : "";
  const initials = esc(((first + second) || "?").toUpperCase());
  const src = logo ? String(logo) : "";
  if (!src) return '<span class="avatar avatar--bank" aria-hidden="true">' + initials + "</span>";
  return '<span class="avatar avatar--bank" aria-hidden="true">' + initials +
    '<img class="bank-logo" src="' + esc(src) + '" alt="" loading="lazy"></span>';
};

function renderSavedBills() {
  const wrap = $("saved-bills");
  const empty = $("saved-bills-empty");
  if (!wrap) return;
  const prev = wrap.querySelector('input[name="savedBill"]:checked');
  const prevId = prev ? String(prev.value) : "";
  const wanted = pendingSavedBillId;
  pendingSavedBillId = "";
  wrap.innerHTML = "";
  if (!savedBillsCache.length) {
    if (empty) empty.hidden = false;
    return;
  }
  if (empty) empty.hidden = true;
  let targetId = "";
  if (wanted && savedBillsCache.some((b) => String(b.id) === wanted)) targetId = wanted;
  else if (prevId && savedBillsCache.some((b) => String(b.id) === prevId)) targetId = prevId;
  else targetId = String(savedBillsCache[0].id);
  const disabled = !!scheduledPaymentContext;
  savedBillsCache.forEach((b) => {
    const id = String(b.id);
    const name = b.nickname || b.billerLabel;
    const sub = b.billerLabel + " \u00b7 " + b.accountNo;
    const row = el("div", { class: "payee-row saved-bill-row" });
    row.innerHTML =
      '<label class="payee-row__pick">' +
      '<input type="radio" name="savedBill" value="' + esc(id) + '"' + (id === targetId ? " checked" : "") + (disabled ? " disabled" : "") + '>' +
      billerAvatar(b.billerLabel, b.logo) +
      '<span class="payee-row__body">' +
      '<span class="payee-row__name ellipsis" title="' + esc(name) + '">' + esc(name) + '</span>' +
      '<span class="payee-row__sub ellipsis" title="' + esc(sub) + '">' + esc(sub) + '</span>' +
      '</span>' +
      '<span class="payee-row__check" aria-hidden="true"><svg class="i"><use href="icons.svg#i-check"/></svg></span>' +
      '</label>';
    const del = el("button", { class: "icon-btn", type: "button", "aria-label": "Delete " + name, title: "Delete " + name });
    del.setAttribute("data-delete-saved-bill", id);
    del.innerHTML = ico("trash");
    row.appendChild(del);
    wrap.appendChild(row);
  });
}

function renderBillerPicker() {
  const wrap = $("biller-picker");
  if (!wrap) return;
  wrap.innerHTML = "";
  const seen = [];
  (billersCache || []).forEach((b) => {
    if (!seen.includes(b.group)) {
      seen.push(b.group);
      wrap.appendChild(el("h3", { class: "biller-group" }, String(b.group || "")));
    }
    const row = el("label", { class: "payee-row" });
    row.innerHTML =
      '<input type="radio" name="biller" value="' + esc(b.code) + '">' +
      billerAvatar(b.label, b.logo) +
      '<span class="payee-row__body"><span class="payee-row__name">' + esc(b.label) + '</span></span>' +
      '<span class="payee-row__check" aria-hidden="true"><svg class="i"><use href="icons.svg#i-check"/></svg></span>';
    wrap.appendChild(row);
  });
}

function syncSavedBillField() {
  const form = $("saved-bill-form");
  if (!form) return;
  const picked = form.querySelector('input[name="biller"]:checked');
  const biller = picked ? billerByCode(picked.value) : null;
  const mobile = !!(biller && String(biller.kind) === "MOBILE");
  const label = $("saved-bill-account-label");
  const input = $("saved-bill-account");
  const hint = $("saved-bill-hint");
  if (label) label.textContent = mobile ? "Mobile number" : "Account number";
  if (input) input.setAttribute("inputmode", mobile ? "tel" : "numeric");
  if (hint) hint.textContent = biller ? String(biller.hint || "") : "";
}

async function openAddBill() {
  try { await ensureBillers(); } catch (e) { return; }
  if (!billerPickerRendered) { renderBillerPicker(); billerPickerRendered = true; }
  const form = $("saved-bill-form");
  if (form) form.reset();
  const first = form ? form.querySelector('input[name="biller"]') : null;
  if (first) first.checked = true;
  syncSavedBillField();
  $("bill-form").hidden = true;
  $("add-bill").hidden = false;
  if (first) first.focus();
}

function closeAddBill(focusAddBtn) {
  const add = $("add-bill");
  const form = $("saved-bill-form");
  if (form) form.reset();
  if (add) add.hidden = true;
  const billForm = $("bill-form");
  if (billForm) billForm.hidden = false;
  if (focusAddBtn) { const btn = $("btn-add-bill"); if (btn) btn.focus(); }
}

(() => {
  const wrap = $("saved-bills");
  if (wrap) {
    wrap.addEventListener("click", async (ev) => {
      const btn = ev.target && ev.target.closest ? ev.target.closest("[data-delete-saved-bill]") : null;
      if (!btn) return;
      if (!confirm("Delete this saved bill?")) return;
      btn.disabled = true;
      try {
        await api("DELETE", "/api/saved-bills/" + encodeURIComponent(btn.getAttribute("data-delete-saved-bill")));
        await refreshAll();
      } catch (e) {} finally {
        btn.disabled = false;
      }
    });
  }
  const addBtn = $("btn-add-bill");
  if (addBtn) addBtn.addEventListener("click", () => { openAddBill(); });
  const cancel = $("saved-bill-cancel");
  if (cancel) cancel.addEventListener("click", () => { closeAddBill(true); });
  const picker = $("biller-picker");
  if (picker) {
    picker.addEventListener("change", () => {
      const input = $("saved-bill-account");
      if (input) input.value = "";
      syncSavedBillField();
    });
  }
  const account = $("saved-bill-account");
  if (account) {
    account.addEventListener("input", () => {
      const form = $("saved-bill-form");
      const picked = form ? form.querySelector('input[name="biller"]:checked') : null;
      const biller = picked ? billerByCode(picked.value) : null;
      if (biller && String(biller.kind) === "MOBILE") {
        account.value = account.value.replace(/[^0-9+\- ()]/g, "").slice(0, 20);
      } else {
        let digits = account.value.replace(/\D/g, "");
        const len = biller && biller.length ? Number(biller.length) : 0;
        if (len > 0) digits = digits.slice(0, len);
        account.value = digits;
      }
    });
  }
})();

bindBankForm("saved-bill-form", async (d, form) => {
  const picked = form.querySelector('input[name="biller"]:checked');
  if (!picked) {
    showExceptionBanner("BillerMissing", 0, "Pick a biller.");
    return false;
  }
  const created = await api("POST", "/api/saved-bills", {
    biller: picked.value,
    accountNo: ($("saved-bill-account").value || "").trim(),
    nickname: (d.nickname || "").trim()
  });
  pendingSavedBillId = created && created.id ? String(created.id) : "";
  savedBillJustAdded = true;
}, { afterSubmit: () => { if (savedBillJustAdded) { savedBillJustAdded = false; closeAddBill(false); const checked = document.querySelector('#saved-bills input[name="savedBill"]:checked'); if (checked) { checked.focus(); } else { const addBtn = $("btn-add-bill"); if (addBtn) addBtn.focus(); } } } });

function renderPayees() {
  renderPayeeList();
  renderDuitnowPayees();
}

function renderPayeeList() {
  const ul = $("payees-list");
  ul.innerHTML = "";
  if (!payeesCache.length) {
    ul.appendChild(el("li", { class: "muted" }, "No payees yet."));
    return;
  }
  payeesCache.forEach((p) => {
    const li = el("li", { class: "payee-item" });
    const sub = payeeSub(p);
    li.innerHTML =
      `<span class="avatar" aria-hidden="true">${esc(payeeInitials(p.name))}</span>` +
      `<span class="payee-row__body"><span class="payee-row__name ellipsis" title="${esc(p.name)}">${esc(p.name)}</span>` +
      `<span class="payee-row__sub ellipsis" title="${esc(sub)}">${esc(sub)}</span></span>`;
    const del = el("button", { class: "icon-btn", type: "button", "aria-label": "Delete payee", title: "Delete payee " + (p.name || p.id) });
    del.innerHTML = ico("trash");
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
    li.appendChild(del);
    ul.appendChild(li);
  });
}

function renderDuitnowPayees() {
  const box = $("duitnow-payees");
  // The payee chosen for step 3 was deleted: back to step 1 (a refresh never moves focus).
  if (dn.payeeId && !payeesCache.some((p) => p.id === dn.payeeId)) dnReset({ focus: false });
  if (!payeesCache.length) {
    box.dataset.sig = "";
    box.innerHTML = '<p class="muted">No saved payees yet.</p>';
    return;
  }
  const html = payeesCache.map((p) => {
    const sub = payeeSub(p);
    return `<button type="button" class="payee-row" data-payee-id="${esc(p.id)}">` +
      `<span class="avatar" aria-hidden="true">${esc(payeeInitials(p.name))}</span>` +
      `<span class="payee-row__body"><span class="payee-row__name ellipsis" title="${esc(p.name)}">${esc(p.name)}</span>` +
      `<span class="payee-row__sub ellipsis" title="${esc(sub)}">${esc(sub)}</span></span></button>`;
  }).join("");
  if (box.dataset.sig === html) return;
  box.dataset.sig = html;
  box.innerHTML = html;
}

/* ---------- payee add form: type-aware number field and bank select (A4) ---------- */
const PAYEE_NUMBER_PLACEHOLDER = { MOBILE: "+(60) 12-345-6789", NRIC: "xxxxxx-xx-xxxx", ACCOUNT: "Account number" };
async function fillPayeeBankOptions() {
  const sel = $("payee-bank");
  if (!sel || sel.dataset.loaded) return;
  sel.dataset.loaded = "pending";
  try {
    const res = await api("GET", "/api/payments/duitnow-banks");
    if (sel.dataset.loaded !== "pending") return;
    const banks = Array.isArray(res && res.banks) ? res.banks : [];
    sel.dataset.loaded = "1";
    sel.innerHTML = ['<option value="">Choose bank</option>'].concat(
      banks.map((b) => '<option value="' + esc(b.name) + '">' + esc(b.name) + "</option>")
    ).join("");
  } catch (e) {
    /* api() already shows the banner; keep "Choose bank" so a later type switch retries. */
    if (sel.dataset.loaded === "pending") delete sel.dataset.loaded;
  }
}
function syncPayeeFormType() {
  const form = $("payee-form");
  const type = form.elements.proxyType.value;
  $("payee-number").placeholder = PAYEE_NUMBER_PLACEHOLDER[type] || "";
  const bank = $("payee-bank");
  const isAccount = type === "ACCOUNT";
  $("payee-bank-field").hidden = !isAccount;
  bank.disabled = !isAccount;
  if (isAccount) fillPayeeBankOptions();
}
$("payee-form").elements.proxyType.addEventListener("change", syncPayeeFormType);
syncPayeeFormType();

/* ---------- DuitNow FROM cards (one mini bank card per account, radios underneath) ---------- */
function renderDuitnowAccounts() {
  const box = $("duitnow-from");
  if (!accountsCache.length) {
    box.dataset.sig = "";
    box.innerHTML = '<p class="muted">No accounts yet. Add one in the Ledger tab.</p>';
    return;
  }
  const cards = accountsCache.map((a) => {
    const st = ACCOUNT_STYLE[a.type] || { label: prettyType(a.type), cls: "usdt" };
    const bg = cardBgFor(a.id);
    const fee = a.type === "STABLECOIN" ? `<span class="fee-pill">+RM ${esc(STABLECOIN_FEE)} fee</span>` : "";
    return (checked) =>
      `<label class="from-card"><input type="radio" name="accountId" value="${esc(a.id)}"${checked ? " checked" : ""}>` +
      `<span class="bank-card bank-card--${st.cls} from-card__face"${bg ? ` style="--card-bg:${bg}"` : ""}>` +
        `<span class="bank-card__top"><span class="bank-card__type">${esc(st.label)}</span><span class="bank-card__id" title="${esc(a.id)}">${esc(a.id)}</span></span>` +
        `<span class="bank-card__mid"><span class="bank-card__chip" aria-hidden="true"><span></span><span></span><span></span><span></span><span></span><span></span></span>` +
        `<span class="bank-card__balance num" title="${esc(fmtSigned(a.balance))}">${esc(fmtSigned(a.balance))}</span></span>` +
        `<span class="bank-card__bottom from-card__bottom"><span class="bank-card__name" title="${esc(a.name)}">${esc(a.name)}</span>${fee}</span>` +
      `</span>` +
      `<span class="from-card__check" aria-hidden="true">${ico("check")}</span></label>`;
  });
  const sig = cards.map((c) => c(false)).join("");
  if (box.dataset.sig === sig) return;
  const picked = box.querySelector("input:checked");
  const prev = picked ? picked.value : "";
  const keep = accountsCache.some((a) => a.id === prev) ? prev : accountsCache[0].id;
  box.dataset.sig = sig;
  box.innerHTML = accountsCache.map((a, i) => cards[i](a.id === keep)).join("");
}

/* ---------- DuitNow: three steps (type -> bank -> recipient -> amount) ---------- */
/* Money entry that fills from the right: 0.05 -> 0.52 -> 5.21. The digits live in data-cents. */
function centsOf(input) { return Number(input.dataset.cents || "0"); }
function amountOf(input) { return (centsOf(input) / 100).toFixed(2); }
function setCents(input, cents) { input.dataset.cents = cents ? String(cents) : ""; input.value = dnFormatCents(input.dataset.cents); input.dispatchEvent(new Event("cents", { bubbles: true })); }
function bindCentsInput(input) {
  input.dataset.cents = ""; input.value = "0.00";
  input.addEventListener("input", () => { const d = input.value.replace(/\D/g, "").replace(/^0+/, ""); if (d.length <= 8) input.dataset.cents = d; input.value = dnFormatCents(input.dataset.cents); input.setSelectionRange(input.value.length, input.value.length); input.dispatchEvent(new Event("cents", { bubbles: true })); });
  input.addEventListener("focus", () => input.setSelectionRange(input.value.length, input.value.length));
  input.form && input.form.addEventListener("reset", () => setTimeout(() => setCents(input, 0), 0));
}
document.querySelectorAll("input[data-cents]").forEach(bindCentsInput);
/* DuitNow's #duitnow-amount keeps its own handler (dnCents); it never gets data-cents. */

const DN_STEPS = ["type", "bank", "recipient", "amount"];
const DN_FIELD_LABEL = { MOBILE: "Mobile number", NRIC: "NRIC number", ACCOUNT: "Account number" };
const DN_MASKS = { MOBILE: "xx-xxx-xxxx", MOBILE_LONG: "xx-xxxx-xxxx", NRIC: "xxxxxx-xx-xxxx" };

let dnCheckSeq = 0;
const dn = { step: "type", payeeId: "", proxyType: "", proxyValue: "", name: "", bank: "", bankHint: "", display: "" };
let dnCents = "";
let dnBanks = null; /* null = not loaded yet; cached only on a successful fetch */
const dnAnimations = { out: null, in: null, height: null };
const dnReducedMotion = window.matchMedia && window.matchMedia("(prefers-reduced-motion: reduce)").matches;

/* Same display formatting as DuitNowDirectory.display (formatting only, the server validates). */
function dnDisplay(type, digits) {
  const d = String(digits == null ? "" : digits);
  if (type === "MOBILE") {
    const body = d.startsWith("0") ? d.slice(1) : d;
    if (body.length === 9) return "+(60)" + body.slice(0, 2) + "-" + body.slice(2, 5) + "-" + body.slice(5);
    if (body.length === 10) return "+(60)" + body.slice(0, 2) + "-" + body.slice(2, 6) + "-" + body.slice(6);
    return d;
  }
  if (type === "NRIC" && d.length === 12) return d.slice(0, 6) + "-" + d.slice(6, 8) + "-" + d.slice(8);
  return d;
}

function dnMaskFor(type, digits) {
  if (type === "MOBILE") return /^1[15]/.test(digits) ? DN_MASKS.MOBILE_LONG : DN_MASKS.MOBILE;
  if (type === "NRIC") return DN_MASKS.NRIC;
  if (type === "ACCOUNT") {
    const bank = (dnBanks || []).find((b) => b.name === dn.bank);
    return "x".repeat(bank && bank.max ? Number(bank.max) : 12);
  }
  return DN_MASKS.MOBILE;
}

/* Walks the mask: one digit per "x", a "-" only when another digit follows. Never a trailing "-". */
function applyMask(mask, digits) {
  let out = "";
  let di = 0;
  for (let i = 0; i < mask.length; i++) {
    const ch = mask[i];
    if (ch === "x") { if (di < digits.length) out += digits[di++]; }
    else if (ch === "-" && di < digits.length) out += "-";
  }
  return out;
}

/* Ghost text: typed digits (transparent) + the rest of the mask in grey. */
function renderDnGhost(mask, digits) {
  const visible = applyMask(mask, digits);
  const typed = visible.replace(/-/g, "").length;
  let pos = 0;
  for (let n = 0; pos < mask.length && n < typed; pos++) { if (mask[pos] === "x") n++; }
  const rest = mask.slice(pos);
  $("dn-number-ghost").innerHTML = '<span class="typed">' + esc(visible) + "</span>" + esc(rest);
}

function dnSyncNumberHints() {
  const type = dn.proxyType;
  $("dn-number-label-text").textContent = DN_FIELD_LABEL[type] || "Recipient number";
  $("dn-number-prefix").hidden = type !== "MOBILE";
  $("dn-number-hint").textContent =
    type === "MOBILE" ? "Malaysian mobile, without the 0"
    : type === "NRIC" ? "12 digits, the dashes fill in"
    : type === "ACCOUNT" ? (dn.bankHint || "Digits")
    : "";
}

function dnSetNumber(digits) {
  const input = $("dn-number");
  const mask = dnMaskFor(dn.proxyType, digits);
  const capped = digits.slice(0, (mask.match(/x/g) || []).length);
  input.value = applyMask(mask, capped);
  input.setSelectionRange(input.value.length, input.value.length);
  renderDnGhost(mask, capped);
  return capped;
}

function dnDigits() { return $("dn-number").value.replace(/\D/g, ""); }

function dnRenderBankChip() {
  const chip = $("dn-bank-chip");
  chip.hidden = dn.proxyType !== "ACCOUNT" || !dn.bank;
  $("dn-bank-chip-avatar").innerHTML = dn.bank ? bankAvatar(dn.bank) : "";
  $("dn-bank-chip-name").textContent = dn.bank || "";
  $("dn-bank-chip-hint").textContent = dn.bankHint || "";
}

function dnGo(step, opts) {
  dnCheckSeq++;
  const focus = !!(opts && opts.focus);
  const animate = !!(opts && opts.animate);
  const form = $("duitnow-form");
  const oldStep = dn.step;
  const oldIdx = DN_STEPS.indexOf(oldStep);
  const newIdx = DN_STEPS.indexOf(step);
  const dir = newIdx > oldIdx ? 1 : -1;
  const outgoing = form.querySelector('[data-dn-step="' + oldStep + '"]');
  const incoming = form.querySelector('[data-dn-step="' + step + '"]');
  if (oldStep === step) {
    if (focus && incoming) dnFocusStep(step);
    return;
  }
  dn.step = step;
  const viewport = form.querySelector(".dn-viewport");
  /* Read the current height before cancelling: a rapid second click starts from the mid-slide height. */
  const oldH = viewport ? viewport.offsetHeight : 0;
  /* Cancel any running slide so two steps can never be shown at once. */
  if (dnAnimations.height) { try { dnAnimations.height.cancel(); } catch (e) {} dnAnimations.height = null; }
  if (dnAnimations.out) { try { dnAnimations.out.cancel(); } catch (e) {} dnAnimations.out = null; }
  if (dnAnimations.in) { try { dnAnimations.in.cancel(); } catch (e) {} dnAnimations.in = null; }
  if (viewport && viewport.style.height) viewport.style.height = "";
  /* A cancelled slide never fires onfinish, so hide every step that is not part of this move. */
  form.querySelectorAll("[data-dn-step]").forEach((s) => { if (s !== outgoing && s !== incoming) s.hidden = true; });

  /* Dots update instantly; the header itself never moves (A7). */
  const dotStep = step === "bank" ? "recipient" : step;
  const dotIdx = DN_STEPS.indexOf(dotStep);
  document.querySelectorAll("#duitnow-form [data-dn-dot]").forEach((li) => {
    const n = DN_STEPS.indexOf(li.dataset.dnDot);
    li.classList.toggle("is-current", li.dataset.dnDot === dotStep);
    li.classList.toggle("is-done", n > -1 && n < dotIdx);
  });
  if (step === "amount") { renderDnRecipient(); syncDuitnowAmount(); }

  const finishOut = () => { if (outgoing) outgoing.hidden = true; };
  const clearWill = (el) => { if (el) el.style.willChange = ""; };
  if (outgoing) {
    if (animate && outgoing.animate && !dnReducedMotion) {
      outgoing.style.willChange = "transform, filter, opacity";
      const anim = outgoing.animate(
        [{ transform: "translateX(0)", filter: "blur(0)", opacity: 1 }, { transform: "translateX(" + (-dir * 24) + "%)", filter: "blur(4px)", opacity: 0 }],
        { duration: 260, easing: "cubic-bezier(.4,0,.6,1)", fill: "forwards" }
      );
      anim.onfinish = () => { finishOut(); try { anim.cancel(); } catch (e) {} clearWill(outgoing); if (dnAnimations.out === anim) dnAnimations.out = null; };
      anim.oncancel = () => { clearWill(outgoing); if (dnAnimations.out === anim) dnAnimations.out = null; };
      dnAnimations.out = anim;
    } else if (animate && outgoing.animate) {
      const anim = outgoing.animate([{ opacity: 1 }, { opacity: 0 }], { duration: 120, fill: "forwards" });
      anim.onfinish = () => { finishOut(); try { anim.cancel(); } catch (e) {} if (dnAnimations.out === anim) dnAnimations.out = null; };
      dnAnimations.out = anim;
    } else {
      finishOut();
    }
  }
  if (incoming) {
    incoming.hidden = false;
    if (animate && incoming.animate && !dnReducedMotion) {
      incoming.style.willChange = "transform, filter, opacity";
      const anim = incoming.animate(
        [{ transform: "translateX(" + dir * 24 + "%)", filter: "blur(4px)", opacity: 0 }, { transform: "translateX(0)", filter: "blur(0)", opacity: 1 }],
        { duration: 420, delay: 60, easing: "cubic-bezier(.22,1,.36,1)", fill: "backwards" }
      );
      anim.onfinish = () => { clearWill(incoming); if (dnAnimations.in === anim) dnAnimations.in = null; };
      anim.oncancel = () => { clearWill(incoming); if (dnAnimations.in === anim) dnAnimations.in = null; };
      dnAnimations.in = anim;
    } else if (animate && incoming.animate) {
      const anim = incoming.animate([{ opacity: 0 }, { opacity: 1 }], { duration: 120 });
      anim.onfinish = () => { if (dnAnimations.in === anim) dnAnimations.in = null; };
      dnAnimations.in = anim;
    }
  }
  /* The viewport height eases to the incoming step height so the content below does not jump. */
  if (viewport && animate && !dnReducedMotion && typeof viewport.animate === "function") {
    const newH = incoming ? incoming.offsetHeight + 16 : oldH; /* +16: .dn-viewport padding is 8px each side. */
    const heightAnim = viewport.animate(
      [{ height: oldH + "px" }, { height: newH + "px" }],
      { duration: 420, easing: "cubic-bezier(.22,1,.36,1)" }
    );
    const clearHeight = () => { viewport.style.height = ""; if (dnAnimations.height === heightAnim) dnAnimations.height = null; };
    heightAnim.onfinish = () => { clearHeight(); };
    heightAnim.oncancel = () => { clearHeight(); };
    dnAnimations.height = heightAnim;
  }
  if (focus && incoming) dnFocusStep(step);
}

function dnFocusStep(step) {
  const form = $("duitnow-form");
  const first =
    step === "type" ? form.querySelector(".dn-type")
    : step === "bank" ? $("dn-bank-q")
    : step === "recipient" ? $("dn-number")
    : $("duitnow-amount");
  if (first) first.focus({ preventScroll: true });
  const vp = form.querySelector(".dn-viewport");
  if (vp) { vp.scrollLeft = 0; vp.scrollTop = 0; }
}

async function ensureDnBanks() {
  const box = $("dn-banks");
  if (dnBanks) { renderDnBanks(); return; }
  box.innerHTML = '<p class="muted">Loading banks...</p>';
  $("dn-bank-empty").hidden = true;
  try {
    const res = await api("GET", "/api/payments/duitnow-banks");
    dnBanks = Array.isArray(res && res.banks) ? res.banks : [];
    renderDnBanks();
  } catch (e) {
    /* api() already showed the banner; fail fast and offer a retry (A8). */
    box.innerHTML = '<p class="muted">Could not load banks.</p><button type="button" class="bank-link" data-dn-retry-banks>Try again</button>';
  }
}

function renderDnBanks() {
  const box = $("dn-banks");
  const html = (dnBanks || []).map((b) =>
    '<button type="button" class="payee-row dn-bank" data-bank="' + esc(b.name) + '" data-max="' + esc(b.max) + '" data-hint="' + esc(b.hint) + '">' +
    bankAvatar(b.name) +
    '<span class="payee-row__body"><span class="payee-row__name ellipsis" title="' + esc(b.name) + '">' + esc(b.name) + "</span>" +
    '<span class="payee-row__sub">' + esc(b.hint || "") + "</span></span></button>"
  ).join("");
  box.innerHTML = html;
  dnFilterBanks();
}

function dnFilterBanks() {
  const q = $("dn-bank-q").value.trim().toLowerCase();
  let shown = 0;
  $("dn-banks").querySelectorAll(".dn-bank").forEach((row) => {
    const hit = !q || row.dataset.bank.toLowerCase().includes(q);
    row.hidden = !hit;
    if (hit) shown++;
  });
  const empty = $("dn-bank-empty");
  empty.textContent = 'No bank matches "' + $("dn-bank-q").value.trim() + '".';
  empty.hidden = shown > 0;
}

function dnClearStep2() {
  dnSetNumber("");
  $("dn-name").value = "";
  $("dn-bank-q").value = "";
  dnFilterBanks();
  $("dn-step2-error").hidden = true;
  $("dn-step2-error").textContent = "";
}

function dnReset(opts) {
  dn.payeeId = ""; dn.proxyType = ""; dn.proxyValue = ""; dn.name = ""; dn.bank = ""; dn.bankHint = ""; dn.display = "";
  dnCents = "";
  dnClearStep2();
  dnRenderBankChip();
  dnSyncNumberHints();
  syncDuitnowAmount();
  dnGo("type", opts);
}

function renderDnRecipient() {
  const sub = (PROXY_LABEL[dn.proxyType] || "") + " " + (dn.display || dnDisplay(dn.proxyType, dn.proxyValue) || dn.proxyValue) + (dn.bank ? " · " + dn.bank : "");
  const avatar = dn.proxyType === "ACCOUNT" && dnBanks && dnBanks.some((b) => b.name === dn.bank) ? bankAvatar(dn.bank) : '<span class="avatar" aria-hidden="true">' + esc(payeeInitials(dn.name)) + "</span>";
  $("dn-recipient").innerHTML =
    avatar +
    '<span class="payee-row__body"><span class="dn-recipient__name ellipsis" title="' + esc(dn.name) + '">' + esc(dn.name) + "</span>" +
    '<span class="payee-row__sub ellipsis" title="' + esc(sub) + '">' + esc(sub) + "</span></span>";
}

function dnFormatCents(c) {
  return (Number(c || "0") / 100).toLocaleString("en-MY", { minimumFractionDigits: 2, maximumFractionDigits: 2 });
}

/* Writes the Touch 'n Go style amount, the button label and the enabled state from dnCents. */
function syncDuitnowAmount() {
  const input = $("duitnow-amount");
  const shown = dnFormatCents(dnCents);
  if (input.value !== shown) input.value = shown;
  input.style.width = Math.max(4, input.value.length + 1) + "ch";
  const cents = Number(dnCents || "0");
  $("duitnow-submit-label").textContent = cents > 0 ? "Send " + fmtRM(cents / 100) : "Send DuitNow";
  $("duitnow-submit").disabled = !cents;
}

function dnPickType(type) {
  const changed = dn.proxyType !== type || !!dn.payeeId;
  dn.proxyType = type;
  if (changed) dnClearStep2();
  dn.payeeId = "";
  dn.display = "";
  if (type !== "ACCOUNT") { dn.bank = ""; dn.bankHint = ""; }
  dnRenderBankChip();
  dnSyncNumberHints();
  dnSetNumber(dnDigits());
  if (type === "ACCOUNT") ensureDnBanks();
  dnGo(type === "ACCOUNT" ? "bank" : "recipient", { focus: true, animate: true });
}

async function dnPickPayee(id) {
  const p = payeesCache.find((x) => x.id === id);
  if (!p) return;
  dn.payeeId = p.id;
  dn.proxyType = p.proxyType;
  dn.proxyValue = p.proxyValue || "";
  dn.name = p.name || "";
  dn.bank = p.bankName || "";
  dn.display = dnDisplay(p.proxyType, p.proxyValue || "");
  dnCheckSeq++;
  dnSetNumber("");
  $("dn-name").value = "";
  dnGo("amount", { focus: true, animate: true });
  if (p.proxyType === "ACCOUNT" && !dnBanks) {
    try {
      await ensureDnBanks();
      if (dn.step === "amount") { renderDnRecipient(); dnRenderBankChip(); }
    } catch (e) { /* api() already showed the banner; the initials stay. */ }
  }
}

async function dnContinue() {
  const err = $("dn-step2-error");
  const digits = dnDigits();
  if (!$("dn-name").value.trim()) {
    err.textContent = "Enter the recipient's name.";
    err.hidden = false;
    $("dn-name").focus();
    return;
  }
  err.hidden = true;
  err.textContent = "";
  const btn = $("dn-next");
  btn.disabled = true;
  $("dn-number").readOnly = true;
  $("dn-name").readOnly = true;
  const seq = ++dnCheckSeq;
  try {
    const body = { proxyType: dn.proxyType, proxyValue: digits };
    if (dn.proxyType === "ACCOUNT") body.bankName = dn.bank;
    const r = await api("POST", "/api/payments/duitnow-check", body);
    if (seq !== dnCheckSeq || dn.step !== "recipient") return;
    if (dnDigits() !== digits) return;
    dn.payeeId = "";
    dn.name = $("dn-name").value.trim();
    dn.proxyValue = r.proxyValue;
    dn.display = r.display;
    if (dn.proxyType === "ACCOUNT") { dn.bank = r.bankName; dnRenderBankChip(); }
    dnGo("amount", { focus: true, animate: true });
  } catch (e) {
    if (seq !== dnCheckSeq || dn.step !== "recipient") return;
    /* The server rejected the number; show its message here, not in the banner. */
    hideExceptionBanner();
    err.textContent = (e && e.message) || "That number is not valid.";
    err.hidden = false;
  } finally {
    btn.disabled = false;
    $("dn-number").readOnly = false;
    $("dn-name").readOnly = false;
  }
}

(function initDuitnowFlow() {
  const form = $("duitnow-form");

  form.addEventListener("click", (ev) => {
    const tile = ev.target.closest("[data-dn-type]");
    if (tile) { dnPickType(tile.dataset.dnType); return; }
    const retry = ev.target.closest("[data-dn-retry-banks]");
    if (retry) { ensureDnBanks(); return; }
    const bankRow = ev.target.closest(".dn-bank[data-bank]");
    if (bankRow && !bankRow.hidden && dn.step === "bank") {
      dn.bank = bankRow.dataset.bank;
      dn.bankHint = bankRow.dataset.hint || "";
      dnRenderBankChip();
      dnSyncNumberHints();
      /* A shorter bank throws away digits that no longer fit; otherwise redraw the mask at the new length. */
      dnSetNumber(dnDigits().length > Number(bankRow.dataset.max || 12) ? "" : dnDigits());
      dnGo("recipient", { focus: true, animate: true });
      return;
    }
    const changeBank = ev.target.closest("[data-dn-change-bank]");
    if (changeBank) { dnGo("bank", { focus: true, animate: true }); ensureDnBanks(); return; }
    const row = ev.target.closest("[data-payee-id]");
    if (row) { dnPickPayee(row.dataset.payeeId); return; }
    const back = ev.target.closest("[data-dn-back]");
    if (back) {
      let target = back.dataset.dnBack;
      if (dn.step === "recipient" && dn.proxyType === "ACCOUNT" && !dn.payeeId) target = "bank";
      if (dn.step === "amount" && dn.payeeId) target = "type";
      dnGo(target, { focus: true, animate: true });
    }
  });
  $("dn-next").addEventListener("click", dnContinue);

  const number = $("dn-number");
  number.addEventListener("input", () => {
    let digits = number.value.replace(/\D/g, "");
    if (dn.proxyType === "MOBILE") {
      if (digits.startsWith("0")) digits = digits.slice(1);
      if (digits.startsWith("60")) digits = digits.slice(2);
    }
    digits = dnSetNumber(digits);
    const stored = dn.proxyType === "MOBILE" ? "0" + digits : digits;
    const match = payeesCache.find((p) => p.proxyType === dn.proxyType && p.proxyValue === stored);
    if (match && !$("dn-name").value.trim()) $("dn-name").value = match.name || "";
  });
  $("dn-bank-q").addEventListener("input", dnFilterBanks);

  /* Enter must never submit the form from the type and bank steps. */
  form.querySelector('[data-dn-step="type"]').addEventListener("keydown", (ev) => {
    if (ev.key === "Enter" && !ev.target.closest("button")) ev.preventDefault();
  });
  form.querySelector('[data-dn-step="bank"]').addEventListener("keydown", (ev) => {
    if (ev.key !== "Enter" || ev.target !== $("dn-bank-q")) return;
    ev.preventDefault();
    const first = [...form.querySelectorAll('[data-dn-step="bank"] .dn-bank[data-bank]')].find((b) => !b.hidden);
    if (first) first.click();
  });
  form.querySelector('[data-dn-step="recipient"]').addEventListener("keydown", (ev) => {
    if (ev.key !== "Enter") return;
    if (ev.target.closest("button")) return;
    ev.preventDefault();
    if (ev.target === number || ev.target === $("dn-name")) $("dn-next").click();
  });

  /* Touch 'n Go amount entry: digits shift in from the right, 0.05 -> 0.52 -> 5.21. */
  const amount = $("duitnow-amount");
  amount.addEventListener("input", () => {
    const d = amount.value.replace(/\D/g, "").replace(/^0+/, "");
    if (d.length <= 8) dnCents = d;
    syncDuitnowAmount();
    amount.setSelectionRange(amount.value.length, amount.value.length);
  });
  amount.addEventListener("focus", () => amount.setSelectionRange(amount.value.length, amount.value.length));
})();

/* ---------- loans: right-hand column, pay-instalment select ---------- */
async function refreshLoans() {
  try {
    const list = await api("GET", "/api/loans");
    loansCache = Array.isArray(list) ? list : [];
    renderLoansColumn();
  } catch (e) {}
}

function renderBankingViews() {
  renderDuitnowAccounts();
  renderLoansColumn();
}

/* Applies the checked pay option to the amount field: monthly/full fill and lock it, other frees it. */
function syncLoanPayOption() {
  const amount = $("loan-pay-amount");
  const opts = $("loan-pay-opts");
  const cardsBox = $("loan-pay-cards");
  const picked = cardsBox ? cardsBox.querySelector('input[name="loanId"]:checked') : null;
  const loan = picked ? loansCache.find((l) => l.status === "ACTIVE" && l.id === picked.value) : null;
  const monthlyEl = $("loan-pay-opt-monthly");
  const fullEl = $("loan-pay-opt-full");
  const radios = opts ? Array.from(opts.querySelectorAll('input[name="payOpt"]')) : [];
  const checkedOpt = radios.find((r) => r.checked) || null;
  if (!loan) {
    radios.forEach((r) => { r.disabled = true; });
    if (monthlyEl) monthlyEl.textContent = "RM 0.00";
    if (fullEl) fullEl.textContent = "RM 0.00";
    setCents(amount, 0);
    amount.readOnly = true;
    $("loan-pay-amount-field").hidden = true;
    updateLoanPaySummary();
    return;
  }
  radios.forEach((r) => { r.disabled = false; });
  const outstanding = Number(loan.outstanding);
  const monthly = Math.min(Number(loan.monthlyInstalment), outstanding); /* Last payment: pay what is left. */
  if (monthlyEl) monthlyEl.textContent = fmtRM(monthly);
  if (fullEl) fullEl.textContent = fmtRM(outstanding);
  if (!checkedOpt || checkedOpt.value === "monthly") {
    setCents(amount, Math.round(monthly * 100));
    amount.readOnly = true;
  } else if (checkedOpt.value === "full") {
    setCents(amount, Math.round(outstanding * 100));
    amount.readOnly = true;
  } else {
    if (amount.readOnly) setCents(amount, 0); /* Switching INTO other from monthly/full. */
    amount.readOnly = false;
  }
  $("loan-pay-amount-field").hidden = !(loan && checkedOpt && checkedOpt.value === "other");
  updateLoanPaySummary();
}

/* Footer line and button label for Pay instalment; display only, the server does the paying. */
function updateLoanPaySummary() {
  const sum = $("loan-pay-summary"), btn = $("loan-pay-submit");
  if (!sum || !btn) return;
  const picked = $("loan-pay-cards").querySelector('input[name="loanId"]:checked');
  const loan = picked ? loansCache.find((l) => l.status === "ACTIVE" && l.id === picked.value) : null;
  const cents = centsOf($("loan-pay-amount"));
  if (!loan) { sum.textContent = "Pick a loan to pay."; btn.textContent = "Pay"; return; }
  if (!cents) { sum.textContent = "Enter an amount to pay."; btn.textContent = "Pay"; return; }
  sum.innerHTML = "<strong>" + esc(fmtRM(cents / 100)) + "</strong> from " + esc(accountName(loan.accountId));
  btn.textContent = "Pay " + fmtRM(cents / 100);
}

function openLoanPayment(loanId) {
  setBankingTask("loanpay");
  const radio = Array.from(document.querySelectorAll('#loan-pay-cards input[name="loanId"]')).find((r) => r.value === loanId);
  if (radio) radio.checked = true;
  const monthlyOpt = $("loan-pay-opts").querySelector('input[name="payOpt"][value="monthly"]');
  if (monthlyOpt) monthlyOpt.checked = true;
  syncLoanPayOption();
  const other = $("loan-pay-opts") && $("loan-pay-opts").querySelector('input[name="payOpt"]:checked');
  if (!other || other.value !== "other") $("loan-pay-submit").focus(); else $("loan-pay-amount").focus();
}

function renderLoanPayCards() {
  const box = $("loan-pay-cards");
  const checked = box.querySelector('input[name="loanId"]:checked');
  const prev = checked ? checked.value : "";
  const active = loansCache.filter((l) => l.status === "ACTIVE");
  const pending = loansCache.filter((l) => l.status === "PENDING");
  let html = "";
  active.forEach((l) => {
    const name = prettyType(l.loanType) + " loan";
    const monthly = fmtRM(l.monthlyInstalment) + " a month \u00b7 from " + accountName(l.accountId);
    html +=
      '<label class="loan-pick__card"><input type="radio" name="loanId" value="' + esc(l.id) + '"' +
      (l.id === prev ? " checked" : "") + ">" +
      '<span class="loan-pick__head"><span class="loan-pick__name ellipsis" title="' + esc(name) + '">' + esc(name) + '</span><span class="loan-pick__id">' + esc(l.id) + '</span></span>' +
      '<span class="loan-pick__amt num">' + esc(fmtRM(l.outstanding)) + '</span><span class="loan-pick__lbl">left to pay</span>' +
      '<span class="loan-pick__meta" title="' + esc(monthly) + '">' + esc(monthly) + "</span>" +
      '<span class="loan-pick__check" aria-hidden="true">' + ico("check") + "</span></label>";
  });
  pending.forEach((l) => {
    const name = prettyType(l.loanType) + " loan";
    const monthly = fmtRM(l.monthlyInstalment) + " a month \u00b7 from " + accountName(l.accountId);
    html +=
      '<div class="loan-pick__card is-disabled" aria-disabled="true">' +
      '<span class="loan-pick__head"><span class="loan-pick__name ellipsis" title="' + esc(name) + '">' + esc(name) + '</span><span class="loan-pick__id">' + esc(l.id) + '</span></span>' +
      '<span class="loan-pick__amt num">' + esc(fmtRM(l.outstanding)) + '</span><span class="loan-pick__lbl">left to pay</span>' +
      '<span class="loan-pick__meta" title="' + esc(monthly) + '">' + esc(monthly) + "</span>" +
      '<span class="loan-pick__badge">Waiting for officer approval</span></div>';
  });
  if (!active.length && !pending.length) {
    html = '<p class="muted">No unfinished loans.</p>' +
      '<button type="button" class="bank-link" data-goto="loanapply">Apply for a loan</button>';
  }
  /* A single active loan is checked by default so Pay is one click. */
  if (active.length === 1 && !box.querySelector('input[name="loanId"]:checked')) html = html.replace('value="' + esc(active[0].id) + '"', 'value="' + esc(active[0].id) + '" checked');
  if (box.dataset.sig === html) { syncLoanPayOption(); return; }
  box.dataset.sig = html;
  box.innerHTML = html;
  syncLoanPayOption();
}

function renderLoansColumn() {
  const box = $("loans-list");
  box.innerHTML = "";
  if (!loansCache.length) {
    box.appendChild(el("p", { class: "muted" }, "No loans yet."));
    box.appendChild(el("button", { class: "bank-link", type: "button", "data-goto": "loanapply" }, "Apply for a loan"));
  } else {
    loansCache.forEach((l) => box.appendChild(buildLoanCard(l)));
  }
  renderLoanPayCards();
  updateTokenNotes();
}

function buildLoanCard(l) {
  const status = String(l.status || "");
  const pending = status === "PENDING";
  const active = status === "ACTIVE";
  const showBar = active || status === "PAID";
  const name = prettyType(l.loanType) + " loan";
  const total = Number(l.principal) + Number(l.totalInterest || 0);
  const repaidPct = total > 0 ? Math.max(0, Math.min(100, ((total - Number(l.outstanding)) / total) * 100)) : 0;
  const pillCls = pending ? "loan-pill loan-pill--pending" : active ? "loan-pill status-ACTIVE" : "loan-pill";
  const card = el("article", { class: "loan-card" + (pending ? " loan-card--pending" : "") });
  const terms = (l.annualRatePct || "") + "% \u00b7 " + (l.termMonths || "") + " months \u00b7 from " + accountName(l.accountId);
  card.innerHTML =
    `<div class="loan-card__head"><div class="loan-card__id"><div class="loan-card__name ellipsis" title="${esc(name)}">${esc(name)}</div>` +
    `<div class="loan-card__ref muted ellipsis" title="${esc(l.id)}">${esc(l.id)}</div></div>` +
    `<span class="${pillCls}">${esc(status.toLowerCase())}</span></div>` +
    `<div class="loan-card__amt num">${esc(fmtRM(pending ? l.principal : l.outstanding))}</div>` +
    (showBar
      ? `<div class="loan-card__left muted">left of ${esc(fmtRM(total))}</div><div class="loan-bar" aria-hidden="true"><span class="loan-bar__fill"></span></div>`
      : "") +
    `<div class="loan-card__terms muted" title="${esc(terms)}">${esc(terms)}</div>` +
    `<div class="loan-card__monthly num">${esc(fmtRM(l.monthlyInstalment))} a month</div>`;
  const fill = card.querySelector(".loan-bar__fill");
  if (fill) fill.style.width = repaidPct.toFixed(1) + "%";

  if (active) {
    const payBtn = el("button", { class: "btn btn--ghost loan-card__btn", type: "button" }, "Pay instalment");
    payBtn.addEventListener("click", () => openLoanPayment(l.id));
    card.appendChild(payBtn);
  } else if (pending) {
    const row = el("div", { class: "loan-card__row" });
    const approveBtn = el("button", { class: "btn btn--ink loan-card__btn loan-card__btn--approve", type: "button" });
    approveBtn.innerHTML = ico("lock") + "<span>Approve</span>";
    const rejectBtn = el("button", { class: "btn btn--ghost loan-card__btn", type: "button" }, "Reject");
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
        showOfficerHelp(false);
        hideExceptionBanner();
        await refreshAll();
      } catch (e) {
        noteOfficerError(e);
      } finally {
        approveBtn.disabled = false;
        rejectBtn.disabled = false;
      }
    };
    approveBtn.addEventListener("click", () => runDecision("approve"));
    rejectBtn.addEventListener("click", () => runDecision("reject"));
    row.appendChild(approveBtn);
    row.appendChild(rejectBtn);
    card.appendChild(row);
    card.appendChild(el("p", { class: "loan-card__note muted" }, "Needs the bank officer token"));
  }
  return card;
}

/* Keeps selects and checked radios (account, payee, deposit/withdraw) across a form reset, as selects always were. */
function resetFormKeepSelects(form) {
  const saved = Array.from(form.querySelectorAll("select")).map((s) => [s, s.value]);
  const radios = Array.from(form.querySelectorAll('input[type="radio"]:checked'));
  form.reset();
  saved.forEach(([s, val]) => {
    if (Array.from(s.options).some((o) => o.value === val)) s.value = val;
  });
  radios.forEach((r) => { r.checked = true; });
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
      if (opts.afterSubmit) opts.afterSubmit();
    }
  });
}

/* ---------- month picker in the app's own design (replaces the native month popup) ---------- */
const monthFieldClosers = [];

/* Writes both value and defaultValue so form.reset() keeps the chosen month. */
function setMonthField(root, ym) {
  const hidden = root.querySelector('input[type="hidden"]');
  hidden.value = ym;
  hidden.defaultValue = ym;
  root.querySelector(".month-field__value").textContent = monthLabel(ym);
}

function initMonthField(root) {
  const hidden = root.querySelector('input[type="hidden"]');
  const btn = root.querySelector(".month-field__btn");
  const pop = root.querySelector(".month-pop");
  const yearEl = root.querySelector(".month-pop__year");
  const grid = root.querySelector(".month-pop__grid");
  let viewYear = 0;

  const parse = (ym) => {
    const m = /^(\d{4})-(\d{2})$/.exec(ym || "");
    return m ? { y: Number(m[1]), m: Number(m[2]) } : null;
  };
  function render() {
    const sel = parse(hidden.value);
    const now = parse(currentMonthYM());
    yearEl.textContent = String(viewYear);
    const maxYear = new Date().getFullYear() + 5;
    root.querySelector('[data-mp-year="-1"]').disabled = viewYear <= 2000;
    root.querySelector('[data-mp-year="1"]').disabled = viewYear >= maxYear;
    grid.innerHTML = MONTH_SHORT.map((name, i) => {
      const pressed = !!sel && sel.y === viewYear && sel.m === i + 1;
      const current = !!now && now.y === viewYear && now.m === i + 1;
      return `<button type="button" class="month-pop__m${current ? " is-current" : ""}" data-m="${i}" aria-pressed="${pressed}">${esc(name)}</button>`;
    }).join("");
  }
  function close(refocus) {
    if (pop.hidden) return;
    pop.hidden = true;
    btn.setAttribute("aria-expanded", "false");
    if (refocus) btn.focus();
  }
  function open() {
    monthFieldClosers.forEach((c) => { if (c !== close) c(false); });
    const sel = parse(hidden.value) || parse(currentMonthYM());
    viewYear = sel.y;
    render();
    pop.style.left = "0";
    pop.style.right = "auto";
    pop.hidden = false;
    btn.setAttribute("aria-expanded", "true");
    if (pop.getBoundingClientRect().right > document.documentElement.clientWidth - 16) {
      pop.style.left = "auto";
      pop.style.right = "0";
    }
    const target = grid.querySelector('[aria-pressed="true"]') || grid.querySelector(".is-current") || grid.querySelector("button");
    if (target) target.focus();
  }
  monthFieldClosers.push(close);

  btn.addEventListener("click", () => { if (pop.hidden) open(); else close(true); });
  grid.addEventListener("click", (ev) => {
    const b = ev.target.closest("[data-m]");
    if (!b) return;
    setMonthField(root, viewYear + "-" + String(Number(b.dataset.m) + 1).padStart(2, "0"));
    close(true);
  });
  root.querySelectorAll("[data-mp-year]").forEach((b) => {
    b.addEventListener("click", () => {
      viewYear = Math.max(2000, Math.min(new Date().getFullYear() + 5, viewYear + Number(b.dataset.mpYear)));
      render();
    });
  });
  root.querySelector("[data-mp-this]").addEventListener("click", () => {
    setMonthField(root, currentMonthYM());
    close(true);
  });
  root.addEventListener("keydown", (ev) => {
    if (pop.hidden) return;
    if (ev.key === "Escape") {
      ev.preventDefault();
      ev.stopPropagation();
      close(true);
      return;
    }
    const cur = ev.target.closest && ev.target.closest("[data-m]");
    const step = { ArrowLeft: -1, ArrowRight: 1, ArrowUp: -4, ArrowDown: 4 }[ev.key];
    if (!cur || step === undefined) return;
    ev.preventDefault();
    const next = Math.max(0, Math.min(11, Number(cur.dataset.m) + step));
    const nb = grid.querySelector('[data-m="' + next + '"]');
    if (nb) nb.focus();
  });
  document.addEventListener("pointerdown", (ev) => {
    if (!pop.hidden && !root.contains(ev.target)) close(false);
  });
  root.addEventListener("focusout", (ev) => {
    if (ev.relatedTarget && !root.contains(ev.relatedTarget)) close(false);
  });
}

(function initDefaultMonths() {
  document.querySelectorAll("[data-month-field]").forEach(initMonthField);
  setMonthField($("interest-form").querySelector("[data-month-field]"), prevMonthYM());
  setMonthField($("statement-form").querySelector("[data-month-field]"), currentMonthYM());
})();

/* Display-only labels: the button text follows the chosen action / typed amount. */
function syncCashLabel() {
  const form = $("cash-form");
  const withdraw = form.elements.action.value === "withdraw";
  $("cash-submit").textContent = withdraw ? "Withdraw" : "Deposit";
}
$("cash-form").addEventListener("change", syncCashLabel);
$("cash-form").addEventListener("reset", () => setTimeout(syncCashLabel, 0));

bindBankForm("cash-form", async (d) => {
  if (!centsOf($("cash-amount"))) {
    showExceptionBanner("AmountMissing", 0, "Enter an amount.");
    return false;
  }
  const body = {
    amount: amountOf($("cash-amount")),
    allowOverBudget: !!d.allowOverBudget,
  };
  if (d.description && d.description.trim()) body.description = d.description.trim();
  await api(
    "POST",
    "/api/accounts/" + encodeURIComponent(d.accountId || "") + "/" + encodeURIComponent(d.action || ""),
    body
  );
});

/* Paying a utility bill always goes through a saved bill; the submit sends its id. */
bindBankForm("bill-form", async (d, form) => {
  const paymentAmount = centsOf($("bill-payment-amount")) / 100;
  if (!paymentAmount) {
    showExceptionBanner("AmountMissing", 0, "Enter an amount.");
    return false;
  }
  if (scheduledPaymentContext && paymentAmount > scheduledPaymentContext.unpaidAmount + 0.000001) {
    $("bill-payment-amount").setCustomValidity("Amount cannot exceed the outstanding bill amount of " + fmtRM(scheduledPaymentContext.unpaidAmount) + ".");
    $("bill-payment-amount").reportValidity();
    return false;
  }
  const body = {
    accountId: d.accountId || "",
    amount: amountOf($("bill-payment-amount")),
    allowOverBudget: !!d.allowOverBudget,
  };
  if (scheduledPaymentContext) {
    body.scheduledBillId = scheduledPaymentContext.billId;
    body.scheduledDueDate = scheduledPaymentContext.dueDate;
  } else {
    const picked = form.querySelector('input[name="savedBill"]:checked');
    if (!picked) {
      showExceptionBanner("BillMissing", 0, "Pick a saved bill or add one.");
      return false;
    }
    body.savedBillId = picked.value;
  }
  await api("POST", "/api/payments/bill", body);
  clearScheduledBillPayment();
});

bindBankForm("payee-form", async (d) => {
  await api("POST", "/api/payees", {
    name: (d.name || "").trim(),
    proxyType: d.proxyType,
    proxyValue: (d.proxyValue || "").trim(),
    bankName: (d.bankName || "").trim(),
  });
}, {
  afterSubmit: () => {
    /* afterSubmit also runs on failure; the name is empty only after a successful reset. */
    if ($("payee-form").elements.name.value === "") $("payee-bank").value = "";
  },
});

bindBankForm("duitnow-form", async (d) => {
  if (dn.step !== "amount" || !Number(dnCents)) {
    showExceptionBanner("AmountMissing", 0, "Enter an amount to send.");
    return false;
  }
  const body = {
    accountId: d.accountId || "",
    amount: (Number(dnCents) / 100).toFixed(2),
    allowOverBudget: !!d.allowOverBudget,
  };
  if (dn.payeeId) {
    body.payeeId = dn.payeeId;
  } else {
    body.recipientName = dn.name;
    body.proxyType = dn.proxyType;
    body.proxyValue = dn.proxyValue;
    if (dn.proxyType === "ACCOUNT") body.bankName = dn.bank;
  }
  if (d.description && d.description.trim()) body.description = d.description.trim();
  await api("POST", "/api/payments/duitnow", body);
  dnReset({ focus: true, animate: true });
}, { afterSubmit: syncDuitnowAmount });

bindBankForm("loan-form", async (d) => {
  if (!centsOf($("loan-principal"))) {
    showExceptionBanner("AmountMissing", 0, "Enter an amount.");
    return false;
  }
  await api("POST", "/api/loans", {
    accountId: d.accountId || "",
    loanType: d.loanType,
    principal: amountOf($("loan-principal")),
    termMonths: d.termMonths,
  });
});

let paySubmitted = false;
bindBankForm("loan-pay-form", async (d) => {
  if (!d.loanId) {
    showExceptionBanner("LoanNotSelected", 0, "Choose an active loan to pay.");
    return false;
  }
  if (!centsOf($("loan-pay-amount"))) {
    showExceptionBanner("AmountMissing", 0, "Enter an amount.");
    return false;
  }
  await api("POST", "/api/loans/" + encodeURIComponent(d.loanId) + "/pay", { amount: amountOf($("loan-pay-amount")) });
  paySubmitted = true; /* Only a successful pay (no throw) resets the option to monthly. */
}, {
  afterSubmit: () => {
    /* Runs after reset + refreshAll, so it also beats bindCentsInput's reset setTimeout. */
    if (paySubmitted) {
      const monthly = $("loan-pay-opts") && $("loan-pay-opts").querySelector('input[name="payOpt"][value="monthly"]');
      if (monthly) monthly.checked = true; /* The form reset restored the radios; go back to monthly. */
    }
    syncLoanPayOption();
    paySubmitted = false;
  },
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
    showOfficerHelp(false);
    const extra = Number(res && res.credited) === 0
      ? " Nothing new to credit (already credited or no savings balance)."
      : "";
    box.innerHTML = `Credited ${esc(res && res.credited)} account(s) for ${esc(res && res.month)}.${extra}`;
  } catch (e) {
    box.innerHTML = "";
    noteOfficerError(e);
    throw e;
  }
});

$("officer-unlock").addEventListener("click", () => {
  if (!readOfficerToken()) return;
  showOfficerHelp(false);
  $("interest-form").hidden = false;
  updateTokenNotes();
});
$("officer-token").addEventListener("input", () => {
  showOfficerHelp(false);
  if (!$("officer-token").value.trim()) $("interest-form").hidden = true;
  updateTokenNotes();
});
$("officer-token").addEventListener("keydown", (ev) => {
  if (ev.key === "Enter") { ev.preventDefault(); $("officer-unlock").click(); }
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
    `<p class="bank-help">Statement for <code>${esc(s.accountId)}</code> \u00b7 ${esc(s.month)} (${esc(s.count)} transactions)</p>` +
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
    `<p class="bank-help">Saved to <code>${esc(s.reportFile || "")}</code></p>`;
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
  await Promise.allSettled([refreshAccounts(), refreshProviders(), refreshBudgets(), refreshPayees(), refreshLoans(), refreshBills(), refreshAnalytics(), refreshPersistence(), refreshAssistant(), refreshSavedBills()]);
  renderBankingViews();
  syncCategoryFilter();
  await Promise.allSettled([refreshTransactions(), refreshRecent()]);
}

async function boot() {
  initInlineValidation();
  restoreChatHistory();
  renderPagePresets();
  renderChatHistoryMenu();
  let assistantOpen = false;
  try { assistantOpen = sessionStorage.getItem(OPEN_KEY) === "1"; } catch (_) {}
  if (assistantOpen) openAssistant({ noFocus: true });
  else syncAssistantLauncher();
  $("ledger-month").value = localToday().slice(0,7);
  updateMonthHeading();
  const today = new Date();
  $("nw-asof").textContent = "as of " + today.getDate() + " " + MONTH_SHORT[today.getMonth()] + " " + today.getFullYear();
  let restoreDest = "overview";
  let savedTask = "";
  try {
    savedTask = sessionStorage.getItem("campus-task") || "";
    const savedDest = sessionStorage.getItem("campus-dest");
    if (DESTS[savedDest]) restoreDest = savedDest;
    else {
      const savedTab = sessionStorage.getItem("campus-tab");
      if (TAB_DEST[savedTab]) restoreDest = TAB_DEST[savedTab];
    }
  } catch (_) {}
  goTo(restoreDest, { noFocus: true, keepAssistant: true });
  /* Reopen the sub-item the user was on, but only if it belongs to the restored page. */
  if (savedTask && TASK_DEST[savedTask] === restoreDest && $("banking-task").value !== savedTask) setBankingTask(savedTask);
  syncDuitnowAmount();
  dnGo("type", { focus: false, animate: false });
  await refreshAll();
  // Read configuration without triggering an AI action.
  try {
    const r = await api("GET", "/api/health");
    aiKeyConfigured = !!r.apiKeyConfigured;
    if (aiKeyConfigured) { setModeBadge("Live configured · ILMU", null); hideAiErrorPanel(); }
    else { setModeBadge("API key missing", false); showAiErrorPanel("AIServiceException", "ILMU_API_KEY is not configured, so the assistant cannot answer questions."); }
  } catch (e) {
    setModeBadge("backend unreachable", false);
  }
}

function updateMonthHeading() {
  const value = $("ledger-month").value;
  if (!value) return;
  $("month-title").textContent = monthLabel(value);
  $("history-month-title").textContent = monthLabel(value);
}
function changeLedgerMonth() {
  if (!$("ledger-month").value) return;
  updateMonthHeading();
  $("stat-expense").textContent = "Loading…";
  refreshAll();
}
/* Month switcher: Jan back goes to Dec of the previous year, Dec forward goes to Jan of the next. */
function shiftMonth(delta) {
  const [y, m] = ($("ledger-month").value || currentMonthYM()).split("-").map(Number);
  const d = new Date(y, m - 1 + delta, 1);
  $("ledger-month").value = d.getFullYear() + "-" + String(d.getMonth() + 1).padStart(2, "0");
  changeLedgerMonth();
}
$("ledger-month").addEventListener("change", changeLedgerMonth);
$("btn-month-prev").addEventListener("click", () => shiftMonth(-1));
$("btn-month-next").addEventListener("click", () => shiftMonth(1));
$("history-month-prev").addEventListener("click", () => shiftMonth(-1));
$("history-month-next").addEventListener("click", () => shiftMonth(1));
$("retry-spending").addEventListener("click", refreshAnalytics);
$("loan-pay-cards").addEventListener("change", () => syncLoanPayOption());
$("loan-pay-amount").addEventListener("input", updateLoanPaySummary);
$("loan-pay-opts").addEventListener("change", (ev) => {
  if (ev.target && ev.target.name === "payOpt" && ev.target.value === "other") {
    /* Only the user clicking Other focuses the freed amount field. */
    syncLoanPayOption();
    $("loan-pay-amount").focus();
  } else {
    syncLoanPayOption();
  }
});
$("banking-task").addEventListener("change", event => applyBankingTask(event.target.value));
document.querySelectorAll(".bank-nav__btn").forEach((btn) => btn.addEventListener("click", () => setBankingTask(btn.dataset.task)));
$("tab-banking").addEventListener("click", (event) => {
  const go = event.target.closest("[data-goto]");
  if (go) setBankingTask(go.dataset.goto);
});
applyBankingTask($("banking-task").value);

/* ---------- TAB 3: personas + director mode ---------- */

let personaActive = null;
let directorPlaying = false;
let personaList = [];
let personaConfirmFor = null;
let personaConfirmTrigger = null;
let lastChecklistKey = null;
let directorSeq = 0;
let directorApplied = 0;

/* ---------- demo checklist ---------- */

function renderDemoChecklist(s) {
  const empty = $("demo-checklist-empty");
  const list = $("demo-checklist-list");
  const count = $("demo-checklist-count");
  if (!s || !s.active) {
    empty.hidden = false;
    list.hidden = true;
    count.textContent = "";
    lastChecklistKey = null;
    return;
  }
  if (!Array.isArray(s.checklist)) {
    empty.hidden = true;
    list.hidden = true;
    count.textContent = "";
    lastChecklistKey = null;
    return;
  }
  const items = s.checklist;
  empty.hidden = true;
  list.hidden = false;
  count.textContent = `${s.checklistDone} of ${s.checklist.length} done`;
  const key = items.map(i => i.id + ":" + (i.done ? 1 : 0)).join(",") + "|" + (s.budgetHint || "");
  if (key === lastChecklistKey) return;
  lastChecklistKey = key;
  list.textContent = "";
  for (const item of items) {
    const li = document.createElement("li");
    li.className = "demo-check" + (item.done ? " is-done" : "");
    const mark = document.createElement("span");
    mark.className = "demo-check__mark";
    mark.setAttribute("aria-hidden", "true");
    if (item.done) mark.innerHTML = ico("check");
    const text = document.createElement("span");
    text.className = "demo-check__text";
    text.textContent = item.label;
    const sr = document.createElement("span");
    sr.className = "sr-only";
    sr.textContent = item.done ? " (done)" : " (to do)";
    text.append(sr);
    li.append(mark, text);
    if (item.id === "budget_blocked" && s.budgetHint) {
      const hint = document.createElement("small");
      hint.className = "demo-check__hint";
      hint.textContent = s.budgetHint;
      li.append(hint);
    }
    list.append(li);
  }
}


async function refreshPersonas() {
  try {
    const data = await api("GET", "/api/system/personas");
    if (personaActive !== data.active) {
      clearScheduledBillPayment();
      closeAddBill();
      lastDirectorTriggersKey = null;
      lastDirectorHistoryKey = null;
      lastDirectorAccountsKey = null;
      lastDirectorNewestKey = null;
      directorHistoryKeys = [];
      directorHistoryRendered = false;
      directorBudgetsFor = null;
      hidePersonaConfirm(false);
    }
    personaActive = data.active;
    // Boot does not await refreshPersonas, so an Insights tab restored on page load is
    // reported as soon as the active persona is known.
    if (personaActive && document.body.dataset.tab === "insights") reportDemoSeen("insights");
    personaList = data.personas || [];
    renderPersonaChip(data);
    renderPersonaCards(data);
    if (data.active) refreshDirector(); else renderDirectorIdle();
  } catch (e) { /* banner already shown by api() */ }
}

function personaName(id) {
  const p = personaList.find(item => item.id === id);
  return p ? p.name : id;
}

function renderPersonaChip(data) {
  const chip = $("persona-chip");
  const active = data.active;
  chip.classList.toggle("hidden", !active);
  $("btn-persona-restore").classList.toggle("hidden", !active);
  if (!active) return;
  const label = personaName(active);
  const chipText = `Demo: ${label}`;
  $("persona-chip-text").textContent = chipText;
  $("persona-chip-text").title = chipText;
}

const plural = (n, word) => `${n} ${word}${Number(n) === 1 ? "" : "s"}`;

function personaInitials(name) {
  const words = String(name || '').trim().split(/\s+/).filter(Boolean).slice(0, 2);
  const text = words.map(w => w.charAt(0).toUpperCase()).join('');
  return text || '?';
}

function renderPersonaCards(data) {
  const grid = $("persona-grid");
  grid.textContent = "";
  for (const p of data.personas || []) {
    const active = p.id === data.active;
    const safeId = String(p.id).replace(/[^a-z0-9-]/gi, "");
    const card = document.createElement("article");
    card.className = "persona-card persona-card--" + safeId + (active ? " is-active" : "");

    const top = document.createElement("div");
    top.className = "persona-card__top";
    const type = document.createElement("span");
    type.className = "persona-card__type";
    type.textContent = "Demo persona";
    top.append(type);
    if (active) {
      const pill = document.createElement("span");
      pill.className = "persona-card__loaded";
      pill.textContent = "Loaded";
      top.append(pill);
    }

    const mid = document.createElement("div");
    mid.className = "persona-card__mid";
    const initials = document.createElement("span");
    initials.className = "persona-card__initials";
    initials.setAttribute("aria-hidden", "true");
    initials.textContent = personaInitials(p.name);
    const name = document.createElement("h3");
    name.className = "persona-card__name";
    name.textContent = p.name;
    name.title = p.name;
    mid.append(initials, name);

    const desc = document.createElement("p");
    desc.className = "persona-card__desc";
    desc.textContent = p.description || "";
    if (p.description) desc.title = p.description;

    const bottom = document.createElement("div");
    bottom.className = "persona-card__bottom";
    const stats = document.createElement("span");
    stats.className = "persona-card__stats";
    const parts = [];
    // Counts are read from the persona's files, so a persona that is not materialised yet reports 0: omit them then.
    if (p.materialised !== false || p.accounts > 0) {
      if (Number.isFinite(p.accounts)) parts.push(plural(p.accounts, "account"));
      if (Number.isFinite(p.budgets)) parts.push(plural(p.budgets, "budget"));
    }
    stats.textContent = parts.join(" \u00b7 ");

    const btn = document.createElement("button");
    btn.type = "button";
    btn.dataset.personaBtn = p.id;
    if (active) {
      btn.className = "persona-card__btn";
      btn.textContent = "Reset";
      btn.setAttribute("aria-label", `Reset ${p.name}`);
      btn.title = "Rebuild this demo from its factory template";
      btn.addEventListener("click", () => showPersonaConfirm(p, btn));
    } else {
      btn.className = "persona-card__btn";
      btn.textContent = "Load";
      btn.setAttribute("aria-label", `Load ${p.name}`);
      btn.addEventListener("click", () => activatePersona(p));
    }

    if (parts.length) bottom.append(stats);
    bottom.append(btn);
    card.append(top, mid, desc, bottom);
    grid.append(card);
  }
}


/* Reports a UI beat (opening Insights, a successful Assistant answer) to the demo director
   checklist. Uses fetch, not api(), so a failure never shows the red exception banner. */
function reportDemoSeen(beat) {
  if (!personaActive) return;
  const seq = ++directorSeq;
  fetch(API_BASE + "/api/system/personas/director", {
    method: "POST", headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ action: "seen", beat })
  }).then(r => r.ok ? r.json() : null)
    .then(s => {
      if (!s || !s.active || s.persona !== personaActive) return;
      if (seq < directorApplied) return;
      directorApplied = seq;
      renderDemoChecklist(s);
    })
    .catch(() => {});
}


function focusPersonaButton(id) {
  const btn = Array.from(document.querySelectorAll("[data-persona-btn]")).find(b => b.dataset.personaBtn === id);
  if (btn) btn.focus();
}

function showPersonaConfirm(p, trigger) {
  personaConfirmFor = p;
  personaConfirmTrigger = trigger;
  $("persona-confirm-text").textContent = `Reset ${p.name}? This reloads the opening data and clears the event log.`;
  $("persona-confirm").classList.remove("hidden");
  $("btn-persona-confirm-no").focus();
}

function hidePersonaConfirm(restoreFocus) {
  const trigger = personaConfirmTrigger;
  const id = personaConfirmFor ? personaConfirmFor.id : null;
  personaConfirmFor = null;
  personaConfirmTrigger = null;
  $("persona-confirm").classList.add("hidden");
  if (restoreFocus && id) {
    if (trigger && trigger.isConnected) trigger.focus(); else focusPersonaButton(id);
  }
}

$("btn-persona-confirm-no").addEventListener("click", () => hidePersonaConfirm(true));
$("btn-persona-confirm-yes").addEventListener("click", async () => {
  const p = personaConfirmFor;
  if (!p) return;
  hidePersonaConfirm(false);
  await resetPersona(p);
  focusPersonaButton(p.id);
});
$("persona-confirm").addEventListener("keydown", (event) => {
  if (event.key === "Escape") { event.preventDefault(); hidePersonaConfirm(true); }
});
async function activatePersona(p) {
  try {
    await api("POST", "/api/system/personas", {action: "activate", persona: p.id, confirm: true});
    hideExceptionBanner();
    await refreshAll();
    await refreshPersonas();
    focusPersonaButton(p.id);
  } catch (e) { /* banner already shown by api() */ }
}

async function resetPersona(p) {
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
    await refreshAll();
    await refreshPersonas();
  } catch (e) { /* banner already shown by api() */ }
}

$("btn-persona-restore").addEventListener("click", restoreOwnData);
$("btn-chip-restore").addEventListener("click", restoreOwnData);

/* ---------- director mode: script tiles, budgets, history rows, demo accounts ---------- */

let lastDirectorTriggersKey = null;
let lastDirectorHistoryKey = null;
let lastDirectorAccountsKey = null;
let lastDirectorNewestKey = null;
let directorJustRefreshed = false;
let directorHistoryKeys = [];
let directorHistoryRendered = false;
let directorPersonaId = null;
let directorBudgetsFor = null;

/* No persona loaded: only the title bar and a hint are shown. */
function renderDirectorIdle() {
  directorPlaying = false;
  lastDirectorTriggersKey = null;
  lastDirectorHistoryKey = null;
  lastDirectorAccountsKey = null;
  lastDirectorNewestKey = null;
  directorHistoryKeys = [];
  directorHistoryRendered = false;
  directorPersonaId = null;
  directorBudgetsFor = null;
  $("director-title").textContent = "Director mode";
  $("director-progress").textContent = "";
  $("director-body").classList.add("is-empty");
  $("director-empty").hidden = false;
  $("director-grid").hidden = true;
  renderDemoChecklist(null);
}

function setToggleButton(btn, on, iconName, label) {
  btn.setAttribute("aria-pressed", on ? "true" : "false");
  btn.innerHTML = ico(iconName) + "<span>" + label + "</span>";
}

/* "+RM 400.00" for income, "\u2212RM 14.00" for everything else. */
function signedRM(type, amount) {
  const n = Number(amount);
  return (type === "INCOME" ? "+" : "\u2212") + (Number.isFinite(n) ? fmtRM(n) : "RM " + amount);
}

/* Palette key for an event or history entry (same colours as the Ledger rows). */
function directorCatKey(ev) {
  if (ev.type === "INCOME") return "income";
  if (ev.type === "DUITNOW") return "transfer";
  if (ev.type === "BILL") return "bills";
  return catKey(ev.category, "EXPENSE");
}

function accountLabel(id) {
  if (!id) return "";
  const a = accountsCache.find((x) => x.id === id);
  if (!a) return id;
  const st = ACCOUNT_STYLE[a.type];
  return st ? st.label : id;
}

function showDirectorToast(entry) {
  const stack = $("director-toast-stack");
  if (!stack || !entry || (entry.outcome || "recorded") !== "recorded") return;
  const catKeyName = directorCatKey(entry);
  const clickable = !!entry.txId;
  const toast = document.createElement(clickable ? "button" : "div");
  if (clickable) toast.type = "button";
  toast.className = "director-toast is-recorded";

  const circle = document.createElement("span");
  circle.className = "icon-circle cat-" + catKeyName;
  circle.setAttribute("aria-hidden", "true");
  circle.innerHTML = ico(catIcon(catKeyName));

  const body = document.createElement("span");
  body.className = "director-toast__body";
  const title = document.createElement("span");
  title.className = "director-toast__title";
  title.textContent = entry.label || entry.eventId;
  const sub = document.createElement("span");
  sub.className = "director-toast__sub";
  sub.textContent = [entry.category, accountLabel(entry.accountId)].filter(Boolean).join(" \u00b7 ");
  body.append(title, sub);

  const amt = document.createElement("span");
  amt.className = "director-toast__amt num" + (entry.type === "INCOME" ? " is-income" : "");
  amt.textContent = signedRM(entry.type, entry.amount);

  toast.append(circle, body, amt);
  if (clickable) {
    toast.addEventListener("click", () => {
      toast.remove();
      jumpToTransaction(entry.txId).catch(() => {});
    });
  }

  while (stack.children.length >= 2) stack.lastElementChild.remove();
  stack.prepend(toast);
  requestAnimationFrame(() => toast.classList.add("is-visible"));

  setTimeout(() => {
    toast.classList.remove("is-visible");
    toast.classList.add("is-leaving");
    setTimeout(() => toast.remove(), 260);
  }, 3400);
}

function directorTileState(ev) {
  switch (ev.status) {
    case "next": return {text: "Next", html: "Next"};
    case "held": return {text: "Waiting for approval", html: "Waiting for approval"};
    case "recorded": return {text: "Recorded", html: ico("check") + " Recorded"};
    case "refused": return {text: "Refused \u00b7 over budget (422)", html: "Refused \u00b7 over budget (422)"};
    case "rejected": return {text: "Rejected", html: "Rejected"};
    case "failed": return {text: "Failed", html: "Failed"};
    default: {
      let t = "Queued";
      if (ev.budgetBuster) t = "Over budget \u00b7 expect 422";
      else if (ev.needsApproval) t = "Needs approval over RM 1,000";
      return {text: t, html: esc(t)};
    }
  }
}

function renderDirectorTriggers(s) {
  const events = s.events;
  if (!Array.isArray(events) || !events.length) return; // old server or no data yet: render nothing
  const random = !!s.randomize;
  const key = events.map((e) => [e.id, e.status, e.amount].join(":")).join(",") + "|" + random;
  if (key === lastDirectorTriggersKey) return; // avoid tile flicker on the poll
  const wrap = $("director-triggers");
  const focusedId = wrap.contains(document.activeElement) ? document.activeElement.dataset.event : null;
  wrap.textContent = "";
  events.forEach((ev) => {
    const label = ev.label || ev.id;
    const status = ev.status || "queued";
    const state = directorTileState(ev);
    let amount;
    if (random && status === "queued") {
      amount = (ev.type === "INCOME" ? "+" : "\u2212") + fmtRM(ev.min) + "\u2013" + fmtRM(ev.max);
    } else {
      amount = signedRM(ev.type, ev.amount);
    }
    const btn = document.createElement("button");
    btn.type = "button";
    btn.dataset.event = ev.id;
    btn.className = "director-tile is-" + status;
    btn.title = label + ", " + state.text + ", " + amount;
    btn.innerHTML =
      '<span class="director-tile__main"><span class="director-tile__name">' + esc(label) + '</span>' +
      '<span class="director-tile__state">' + state.html + '</span></span>' +
      '<span class="director-tile__amt num">' + esc(amount) + '</span>';
    btn.addEventListener("click", () => directorAction({action: "trigger", event: ev.id}));
    wrap.append(btn);
  });
  if (focusedId) {
    const again = Array.from(wrap.children).find((b) => b.dataset.event === focusedId);
    if (again) again.focus();
  }
  lastDirectorTriggersKey = key;
}

function historyEntryKey(e) {
  return String(e.seq != null ? e.seq : [e.time, e.eventId, e.outcome].join("|")) + "|" + e.outcome;
}

function renderDirectorHistory(entries) {
  const key = entries.map((e) => [historyEntryKey(e), e.txId || "", e.amount, e.accountId || "", accountLabel(e.accountId), e.message || ""].join("|")).join("\n");
  if (key === lastDirectorHistoryKey) return; // unchanged: keep focus on the row the user is on
  lastDirectorHistoryKey = key;
  const wrap = $("director-history");
  wrap.textContent = "";
  if (!entries.length) {
    const hint = document.createElement("p");
    hint.className = "demo-muted-line";
    hint.textContent = "No events yet. Press Next event to start.";
    wrap.append(hint);
    directorHistoryKeys = [];
    directorHistoryRendered = true;
    return;
  }
  const previous = directorHistoryKeys;
  const keys = [];
  const freshEntries = [];
  entries.forEach((entry) => {
    const ek = historyEntryKey(entry);
    keys.push(ek);
    const outcome = entry.outcome || "recorded";
    const catKeyName = directorCatKey(entry);
    const isFresh = directorHistoryRendered && previous.indexOf(ek) < 0;
    if (isFresh && outcome === "recorded") freshEntries.push(entry);
    const clickable = outcome === "recorded" && !!entry.txId;
    const row = document.createElement(clickable ? "button" : "div");
    if (clickable) row.type = "button";
    row.className = "director-hrow is-" + outcome;
    if (isFresh) row.classList.add("director-fresh");

    const circle = document.createElement("span");
    circle.className = "icon-circle cat-" + catKeyName;
    circle.setAttribute("aria-hidden", "true");
    circle.innerHTML = ico(catIcon(catKeyName));

    let sub;
    if (outcome === "recorded") {
      sub = [entry.category, accountLabel(entry.accountId), entry.time].filter(Boolean).join(" \u00b7 ");
    } else if (outcome === "held") {
      sub = "Held \u00b7 awaiting decision";
    } else {
      sub = entry.message || (outcome.charAt(0).toUpperCase() + outcome.slice(1));
    }
    const body = document.createElement("span");
    body.className = "director-hrow__body";
    const title = document.createElement("span");
    title.className = "tx-title";
    title.textContent = entry.label || entry.eventId;
    title.title = title.textContent;
    const subEl = document.createElement("span");
    subEl.className = "tx-sub";
    subEl.textContent = sub;
    subEl.title = sub;
    body.append(title, subEl);

    const amtCol = document.createElement("span");
    amtCol.className = "tx-amt-col";
    const amt = document.createElement("span");
    amt.className = "tx-amt" + (entry.type === "INCOME" && outcome === "recorded" ? " tx-amt--income" : "");
    amt.textContent = signedRM(entry.type, entry.amount);
    amtCol.append(amt);

    row.append(circle, body, amtCol);
    if (clickable) {
      row.title = "View this transaction in the Ledger tab";
      row.addEventListener("click", () => jumpToTransaction(entry.txId).catch(() => {}));
    }
    wrap.append(row);
  });
  if (freshEntries.length) showDirectorToast(freshEntries[0]);
  directorHistoryKeys = keys;
  directorHistoryRendered = true;
}

/* Budget cards: the Overview budget card, fed from the same summary endpoint. */
async function refreshDirectorBudgets(force) {
  const persona = directorPersonaId;
  if (!force && directorBudgetsFor === persona) return;
  const ym = currentMonthYM();
  try {
    const s = await api("GET", "/api/analytics/summary?month=" + encodeURIComponent(ym));
    if (persona !== directorPersonaId) return; // persona changed while loading
    const budgets = s.budgetBurnRates || s.budgets || [];
    const rank = (b) => (b.overBudget ? 0 : Number(b.burnRatePct) >= Number(b.alertThresholdPct) ? 1 : 2);
    const info = monthInfo(ym);
    const wrap = $("director-budgets");
    wrap.textContent = "";
    if (!budgets.length) {
      const none = document.createElement("p");
      none.className = "demo-muted-line";
      none.textContent = "No budgets this month.";
      wrap.append(none);
    } else {
      budgets.slice().sort((a, b) => rank(a) - rank(b) || (Number(b.burnRatePct) - Number(a.burnRatePct)))
        .forEach((b) => wrap.appendChild(budgetCard(b, info)));
    }
    $("director-budget-count").textContent = budgets.length + (budgets.length === 1 ? " budget" : " budgets");
    directorBudgetsFor = persona;
  } catch (e) { /* banner already shown by api(); keep the old cards */ }
}

/* Demo accounts: the Overview bank card plus how far this demo has moved each balance. */
function renderDirectorAccounts(net) {
  const key = JSON.stringify([accountsCache.map((a) => [a.id, a.balance, a.name, a.type, providerByAccount.get(a.id) ? providerByAccount.get(a.id).code + ":" + providerByAccount.get(a.id).status : ""]), net]);
  if (key === lastDirectorAccountsKey) return;
  lastDirectorAccountsKey = key;
  const wrap = $("director-accounts");
  wrap.textContent = "";
  accountsCache.forEach((a) => {
    const entry = net.find((n) => n.accountId === a.id);
    const delta = entry ? Number(entry.amount) : 0;
    const rule = Number.isFinite(delta) && delta !== 0
      ? (delta > 0 ? "+" : "\u2212") + fmtRM(Math.abs(delta)) + " in this demo"
      : "No change in this demo";
    wrap.appendChild(bankCardElement(a, rule));
  });
}

async function refreshDirector() {
  try {
    const seq = ++directorSeq;
    const s = await api("GET", "/api/system/personas/director");
    if (seq < directorApplied) return;
    directorApplied = seq;
    if (!s.active) { renderDirectorIdle(); return; }
    directorPlaying = !!s.autoplay;
    directorPersonaId = s.persona || "";
    const total = Array.isArray(s.events) ? s.events.length : 0;
    const pos = Number(s.scriptPosition) || 0;
    $("director-title").textContent = `Director mode · ${personaName(s.persona)}`;
    $("director-progress").textContent = total ? (pos > 0 ? `event ${pos} of ${total}` : `${total} events in the script`) : "";
    $("director-body").classList.remove("is-empty");
    $("director-empty").hidden = true;
    $("director-grid").hidden = false;
    setToggleButton($("btn-director-autoplay"), directorPlaying, directorPlaying ? "player-pause" : "player-play", directorPlaying ? "Pause" : "Autoplay");
    setToggleButton($("btn-director-random"), !!s.randomize, "dice", "Randomize");
    const history = Array.isArray(s.history) ? s.history : [];
    const net = Array.isArray(s.accountNet) ? s.accountNet : [];
    renderDirectorTriggers(s);
    renderDirectorHistory(history);
    renderDirectorAccounts(net);
    refreshDirectorBudgets(false);
    // A new outcome means the ledger, balances and budgets moved: refresh them with the director.
    const newest = history.length ? historyEntryKey(history[0]) : "";
    if (lastDirectorNewestKey !== null && newest !== "" && newest !== lastDirectorNewestKey) {
      lastDirectorNewestKey = newest;
      if (directorJustRefreshed) {
        renderDirectorAccounts(net);
        refreshDirectorBudgets(true);
      } else {
        await refreshAll().catch(() => {});
        if (seq < directorApplied || seq !== directorSeq) return;
        renderDirectorAccounts(net);
        refreshDirectorBudgets(true);
      }
    }
    directorJustRefreshed = false;
    lastDirectorNewestKey = newest;
    const preview = s.nextEvent ? `${s.nextEvent.label} ${s.nextEvent.about}` : "";
    $("btn-director-next").title = preview ? `Next event: ${preview}` : "Next event";
    let hint = "";
    if (directorPlaying) hint = s.pending ? "Autoplay is paused until you decide." : "Autoplay is running.";
    if (preview && !s.pending) hint += (hint ? " " : "") + `Up next: ${preview}`;
    // The month-rollover rebuild notice comes from the newest director log line.
    const logLines = Array.isArray(s.log) ? s.log : [];
    for (let i = logLines.length - 1; i >= 0; i--) {
      if (logLines[i] && logLines[i].kind === "director") {
        const text = String(logLines[i].text || "").replace(/^\d\d:\d\d(?::\d\d)? · /, "");
        if (text.indexOf("new month") >= 0) hint += (hint ? " " : "") + text;
        break;
      }
    }
    $("director-hint").textContent = hint;
    // Rebuild the chip text from scratch each poll so the playing indicator never stacks.
    const chipLabel = $("persona-chip-text").textContent.split(" · Director:")[0];
    const fullChip = directorPlaying ? chipLabel + " · Director: playing" : chipLabel;
    $("persona-chip-text").textContent = fullChip;
    $("persona-chip-text").title = fullChip;
    renderDemoChecklist(s);
  } catch (e) { /* banner already shown by api() */ }
}

/** Deep-link: reuse the app's own transaction reveal; a 404 means the entry belongs to another persona. */
async function jumpToTransaction(txId) {
  if (typeof revealTransaction !== "function") { selectTab("history"); return; }
  try {
    await api("GET", "/api/transactions/" + encodeURIComponent(txId));
  } catch (e) {
    if (e.status !== 404) throw e; // real failure: let the normal error banner speak
    // A 404 means the transaction lives in a different demo persona's directory.
    hideExceptionBanner();
    const log = $("director-history");
    const note = document.createElement("p");
    note.className = "demo-muted-line";
    note.textContent = "That transaction belongs to another persona's demo. Switch back to that persona to view it.";
    log.prepend(note);
    setTimeout(() => note.remove(), 6000);
    return;
  }
  await revealTransaction(txId);
}

async function directorAction(body) {
  try {
    await api("POST", "/api/system/personas/director", body);
    hideExceptionBanner();
    await refreshAll();
    directorJustRefreshed = true;
    await refreshDirector();
  } catch (e) {
    refreshDirector(); // a refused event (422) still appears in History; the banner stays as api() set it
  }
}

$("btn-director-next").addEventListener("click", () => directorAction({action: "next"}));
$("btn-director-autoplay").addEventListener("click", () => {
  directorAction({action: "autoplay", on: !directorPlaying});
});
$("btn-director-random").addEventListener("click", () => {
  directorAction({action: "randomize", on: $("btn-director-random").getAttribute("aria-pressed") !== "true"});
});

function scheduleDirectorPoll() {
  setTimeout(async () => {
    if (personaActive) {
      try { await Promise.race([refreshDirector(), new Promise(r => setTimeout(r, 10000))]); } catch (_) {}
    }
    scheduleDirectorPoll();
  }, directorPlaying ? 2000 : 5000);
}
scheduleDirectorPoll();
refreshPersonas();

$("btn-first-account").addEventListener("click", () => {
  goTo("accounts", { noFocus: true });
  $("btn-add-account").click();
  $("account-form").scrollIntoView({block:"center"});
  $("account-form").elements.id.focus();
});
$("btn-budget-shortcut").addEventListener("click", () => {
  goTo("budgets", { noFocus: true });
  $("budget-management-title").focus();
  $("budget-management-title").scrollIntoView({block:"center"});
});
boot();
/* Installable app (PWA): the service worker caches only the static shell, never /api/*.
   Browsers allow it only in a secure context (https, localhost or 127.0.0.1). */
if ("serviceWorker" in navigator && window.isSecureContext) {
  window.addEventListener("load", () => {
    navigator.serviceWorker.register("sw.js").catch(() => { /* the app works without it */ });
  });
}
setInterval(refreshAnalytics, 30000); // auto-refresh Tab 2 charts
setInterval(refreshPersistence, 30000);
