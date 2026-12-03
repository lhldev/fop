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
const esc = (s) => String(s == null ? "" : s).replace(/[&<>"']/g,
  (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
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
let bannerTimer = null;
function showExceptionBanner(className, status, message) {
  const banner = $("exception-banner");
  const code = className ? `<code>${esc(className)}</code>` : "";
  const st = status ? ` <code>HTTP ${status}</code>` : "";
  $("exception-banner-text").innerHTML = `${code}${st} — ${esc(message)}`;
  banner.classList.remove("hidden");
  clearTimeout(bannerTimer);
  bannerTimer = setTimeout(hideExceptionBanner, 12000);
}
function hideExceptionBanner() { $("exception-banner").classList.add("hidden"); }
$("exception-banner-close").addEventListener("click", hideExceptionBanner);

/* ---------------- persistence status bar ---------------- */
async function refreshPersistence() {
  const bar = $("persistence-bar");
  const t = $("persistence-status-text");
  try {
    const s = await api("GET", "/api/system/persistence-status");
    const partList = [];
    ["accounts", "transactions", "budgets", "loans", "payees"].forEach((k) => {
      if (typeof s[k] === "number") partList.push(`${k}.txt: ${s[k]}`);
    });
    if (!partList.length && s.files) {
      Object.values(s.files).forEach((f) => {
        if (f && f.path) partList.push(`${f.path.split(/[\\/]/).pop()}: ${f.count} rec`);
      });
    }
    const parts = partList.join(" · ");
    const lastSaveText = s.lastSave || s.lastSaveTime || ("none yet (loaded " + (s.lastLoad || "—") + ")");
    t.textContent = `Persistence: ${parts || "no files"} · last save ${lastSaveText}`
      + (s.lastSaveError ? ` · lastSaveError: ${s.lastSaveError}` : "");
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
});
function selectTab(name) {
  document.querySelectorAll(".tab-btn").forEach((b) => {
    const on = b.dataset.tab === name;
    b.classList.toggle("active", on);
    b.setAttribute("aria-selected", on ? "true" : "false");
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

function setModeBadge(mode, live) {
  const badge = $("ai-mode-badge");
  const chip = $("chat-mode-chip");
  const label = mode || "unknown";
  badge.textContent = "● " + label;
  chip.textContent = "mode: " + label;
  const cls = live === true ? "mode-live" : live === false ? "mode-offline" : "mode-unknown";
  badge.className = "mode-badge " + cls;
  chip.className = "mode-chip " + cls;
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
    let src, title, url;
    if (typeof c === "string") {
      const p = c.split("|");
      src = p[0] || ""; title = p[1] || ""; url = p[2] || "";
    } else {
      src = c.source || c.file || "knowledge"; title = c.title || c.passage || ""; url = c.url || "";
    }
    const okUrl = url.indexOf("http://") === 0 || url.indexOf("https://") === 0;
    li.innerHTML =
      `<span class="cite-src">${esc(src)}</span> — ` +
      `<span class="cite-title">${esc(title)}</span>` +
      (okUrl ? ` <a href="${esc(url)}" target="_blank" rel="noopener">↗</a>` : "");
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
        `<span class="tool-call-name">⚙ ${name}</span>` +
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
  input.value = "";
  send.disabled = true;
  pushMsg("user", esc(prompt));
  const think = pushMsg("assistant", '<span class="msg-think">Connecting to Pi agent…</span>');
  const msgBody = think.querySelector(".msg-body");

  const liveTools = [];
  let liveThinking = "";
  let liveText = "";
  let donePayload = null;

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
      html += `<details class="thinking-box"><summary>💭 Thinking</summary><pre>${esc(liveThinking)}</pre></details>`;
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
      body: JSON.stringify({ prompt: prompt })
    });
    if (!res.ok) {
      const errText = await res.text();
      let errJson = null;
      try { errJson = errText ? JSON.parse(errText) : null; } catch (_) {}
      const err = errJson && errJson.error ? errJson : { error: "HTTP_" + res.status, message: errText || res.statusText };
      showExceptionBanner(err.error, res.status, err.message || "");
      throw new Error(err.message || err.error);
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
    const live = /live/i.test(r.mode || "");
    if (r.mode) setModeBadge(r.mode, live);
    const finalTools = (r.toolActions && r.toolActions.length) ? r.toolActions : liveTools;
    const finalAnswer = (r.answer && (!liveText || !live)) ? r.answer : (liveText || r.answer || "(empty answer)");
    let finalHtml = "";
    if (liveThinking) {
      finalHtml += `<details class="thinking-box"><summary>💭 Thinking</summary><pre>${esc(liveThinking)}</pre></details>`;
    }
    finalHtml += renderInlineToolCalls(finalTools) + renderMarkdown(finalAnswer) +
      (r.savingsTips && r.savingsTips.length
        ? renderMarkdown("💡 **Savings tips**\n" + r.savingsTips.map((t) => "- " + t).join("\n"))
        : "");
    msgBody.innerHTML = finalHtml;
    if (r.meta) msgBody.appendChild(el("p", null, r.meta));
    renderCitations(r.citations);
    renderToolActions(finalTools);
    hideExceptionBanner();
    await refreshAnalytics();  // Tab 2 auto-refresh after MCP mutations
    await refreshAccounts();   // AI may have mutated accounts/transactions
  } catch (e) {
    msgBody.innerHTML = '<span class="msg-think">Request failed — see the error banner above.</span>';
  } finally {
    send.disabled = false;
    input.focus();
  }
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
   TAB 2 — Visualizer & Ledger Dashboard
   ============================================================ */

/* ---------- SVG chart helpers ---------- */
const NS = "http://www.w3.org/2000/svg";
function svgNode(tag, attrs) {
  const n = document.createElementNS(NS, tag);
  Object.entries(attrs).forEach(([k, v]) => n.setAttribute(k, v));
  return n;
}
const PALETTE = ["#2ea043", "#58a6ff", "#d29922", "#f85149", "#bc8cff", "#39c5cf", "#ff7b72", "#7ee787"];

function clearSvg(svg) { while (svg.firstChild) svg.removeChild(svg.firstChild); }

/* Horizontal bar chart: category spending */
function drawCategoryChart(svg, categories) {
  clearSvg(svg);
  const W = 340, H = 220, L = 70, R = 12, T = 10, B = 8;
  const items = (categories || []).slice(0, 8);
  const max = Math.max(1, ...items.map((c) => +(c.spent ?? c.total) || 0));
  const rowH = items.length ? (H - T - B) / items.length : 20;
  const barMax = W - L - R;
  svg.appendChild(svgNode("text", { x: L, y: 14, fill: "#8b949e", "font-size": "10", "font-family": "monospace" })).textContent = "spend RM";
  if (!items.length) {
    svg.appendChild(svgNode("text", { x: W / 2, y: H / 2, fill: "#8b949e", "font-size": "12", "text-anchor": "middle" })).textContent = "No expense data";
    return;
  }
  items.forEach((c, i) => {
    const y = T + i * rowH;
    const w = Math.max(2, ((+(c.spent ?? c.total) || 0) / max) * barMax);
    svg.appendChild(svgNode("rect", { x: L, y: y + rowH * 0.18, width: w, height: rowH * 0.56, rx: 3, fill: PALETTE[i % PALETTE.length] }));
    const label = svgNode("text", { x: L - 6, y: y + rowH * 0.62, fill: "#e6edf3", "font-size": "10", "text-anchor": "end", "font-family": "monospace" });
    label.textContent = (c.category || "?").slice(0, 10);
    svg.appendChild(label);
    const val = svgNode("text", { x: L + w + 5, y: y + rowH * 0.62, fill: "#8b949e", "font-size": "9.5", "font-family": "monospace" });
    val.textContent = fmtRM(+(c.spent ?? c.total) || 0);
    svg.appendChild(val);
  });
}

/* Grouped bar chart: monthly income vs expense */
function drawCashflowChart(svg, months) {
  clearSvg(svg);
  const W = 340, H = 220, L = 56, R = 10, T = 14, B = 26;
  const items = (months || []).slice(-6);
  const max = Math.max(1, ...items.flatMap((m) => [+m.income || 0, +m.expense || 0]));
  const plotW = W - L - R, plotH = H - T - B;
  // gridlines
  for (let g = 0; g <= 4; g++) {
    const y = T + plotH - (g / 4) * plotH;
    svg.appendChild(svgNode("line", { x1: L, y1: y, x2: W - R, y2: y, stroke: "#2d3646", "stroke-width": "0.7" }));
    const t = svgNode("text", { x: L - 5, y: y + 3, fill: "#8b949e", "font-size": "8.5", "text-anchor": "end", "font-family": "monospace" });
    t.textContent = Math.round((g / 4) * max);
    svg.appendChild(t);
  }
  if (!items.length) {
    svg.appendChild(svgNode("text", { x: W / 2, y: H / 2, fill: "#8b949e", "font-size": "12", "text-anchor": "middle" })).textContent = "No monthly data";
    return;
  }
  const slot = plotW / items.length;
  items.forEach((m, i) => {
    const cx = L + slot * i + slot / 2;
    const bw = Math.min(16, slot * 0.32);
    const ih = ((+m.income || 0) / max) * plotH;
    const eh = ((+m.expense || 0) / max) * plotH;
    svg.appendChild(svgNode("rect", { x: cx - bw - 2, y: T + plotH - ih, width: bw, height: ih, rx: 2, fill: "#3fb950" }));
    svg.appendChild(svgNode("rect", { x: cx + 2, y: T + plotH - eh, width: bw, height: eh, rx: 2, fill: "#f85149" }));
    const lab = svgNode("text", { x: cx, y: H - 8, fill: "#8b949e", "font-size": "9", "text-anchor": "middle", "font-family": "monospace" });
    lab.textContent = (m.month || "?").slice(2);
    svg.appendChild(lab);
  });
}

/* Donut chart: account distribution by polymorphic type */
function drawAccountDonut(svg, accounts) {
  clearSvg(svg);
  const W = 340, H = 220, cx = W / 2 - 30, cy = H / 2, r = 78, inner = 46;
  const items = (accounts || []).filter((a) => (+a.balance || 0) > 0);
  const total = items.reduce((s, a) => s + (+a.balance || 0), 0);
  if (!total) {
    svg.appendChild(svgNode("text", { x: W / 2, y: H / 2, fill: "#8b949e", "font-size": "12", "text-anchor": "middle" })).textContent = "No account balances";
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
    svg.appendChild(svgNode("path", { d, fill: PALETTE[i % PALETTE.length], stroke: "#1b2230", "stroke-width": "1.5" }));
    a0 = a1;
  });
  const c1 = svgNode("text", { x: cx, y: cy - 2, fill: "#e6edf3", "font-size": "13", "font-weight": "bold", "text-anchor": "middle", "font-family": "monospace" });
  c1.textContent = fmtRM(total);
  svg.appendChild(c1);
  const c2 = svgNode("text", { x: cx, y: cy + 14, fill: "#8b949e", "font-size": "9.5", "text-anchor": "middle" });
  c2.textContent = items.length + " accounts";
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

/* Burn-rate gauges: semicircle arcs, color changes at threshold & >100% */
function drawGauges(container, budgets) {
  container.innerHTML = "";
  const items = budgets || [];
  if (!items.length) {
    container.appendChild(el("div", { class: "gauge-pct" }, "No budgets configured — add one below."));
    return;
  }
  const W = 110, H = 78, cx = W / 2, cy = 62, r = 44;
  items.slice(0, 8).forEach((b) => {
    const spent = +b.spent || 0;
    const limit = +b.monthlyLimit || +b.limit || 1;
    const pct = Math.min(100, (spent / limit) * 100);
    const rawPct = (spent / limit) * 100;
    const state = rawPct > 100 ? "over" : rawPct >= (+b.alertThresholdPct || 80) ? "warn" : "";
    const color = state === "over" ? "#f85149" : state === "warn" ? "#d29922" : "#2ea043";
    const div = el("div", { class: "gauge " + state });
    const svg = svgNodeNSHelper(W, H);
    const arc = (frac, col, sw) => {
      if (frac <= 0) return;
      const a0 = Math.PI, a1 = Math.PI - frac * Math.PI;
      const x0 = cx + r * Math.cos(a0), y0 = cy + r * Math.sin(a0);
      const x1 = cx + r * Math.cos(a1), y1 = cy + r * Math.sin(a1);
      svg.appendChild(svgNode("path", { d: `M ${x0} ${y0} A ${r} ${r} 0 0 1 ${x1} ${y1}`, stroke: col, "stroke-width": sw, fill: "none", "stroke-linecap": "round" }));
    };
    arc(1, "#2d3646", 9);            // track
    arc(pct / 100, color, 9);        // value
    // threshold tick
    const th = Math.min(1, (+b.alertThresholdPct || 80) / 100);
    if (th > 0 && th < 1) {
      const ang = Math.PI - th * Math.PI;
      const x1 = cx + (r - 8) * Math.cos(ang), y1 = cy + (r - 8) * Math.sin(ang);
      const x2 = cx + (r + 8) * Math.cos(ang), y2 = cy + (r + 8) * Math.sin(ang);
      svg.appendChild(svgNode("line", { x1, y1, x2, y2, stroke: "#e6edf3", "stroke-width": "1.5", "stroke-dasharray": "2,2" }));
    }
    const t = svgNode("text", { x: cx, y: cy - 14, fill: color, "font-size": "15", "font-weight": "bold", "text-anchor": "middle", "font-family": "monospace" });
    t.textContent = Math.round(rawPct) + "%";
    svg.appendChild(t);
    div.appendChild(svg);
    div.appendChild(el("div", { class: "gauge-label" }, (b.category || "?") + (b.month ? " · " + b.month : "")));
    div.appendChild(el("div", { class: "gauge-pct" }, fmtRM(spent) + " / " + fmtRM(limit)));
    container.appendChild(div);
  });
}
function svgNodeNSHelper(w, h) { return svgNode("svg", { viewBox: `0 0 ${w} ${h}` }); }

/* ---------- analytics refresh ---------- */
async function refreshAnalytics() {
  try {
    const s = await api("GET", "/api/analytics/summary");
    const catData = s.categorySpending || s.categoryBreakdown || s.categories || [];
    drawCategoryChart($("chart-category"), catData);
    drawCashflowChart($("chart-cashflow"), s.monthlyCashflow || s.months);
    drawAccountDonut($("chart-accounts"), s.accountDistribution || s.accounts);
    drawGauges($("gauges"), s.budgetBurnRates || s.budgets);
    // stat cards
    const now = new Date(), ym = now.getFullYear() + "-" + String(now.getMonth() + 1).padStart(2, "0");
    const cur = (s.monthlyCashflow || s.months || []).find((m) => m.month === ym) || {};
    $("stat-net-worth").textContent = fmtRM(s.netWorth != null ? s.netWorth : (s.totalBalance != null ? s.totalBalance : 0));
    $("stat-income").textContent = fmtRM(cur.income || 0);
    $("stat-expense").textContent = fmtRM(cur.expense || 0);
    const anoms = s.anomalies || s.flaggedAnomalies || [];
    $("stat-anomalies").textContent = anoms.length;
    // category legend
    const legend = $("chart-category-legend");
    legend.innerHTML = "";
    catData.slice(0, 8).forEach((c, i) => {
      const li = document.createElement("li");
      li.innerHTML = `<span class="sw" style="background:${PALETTE[i % PALETTE.length]}"></span>${esc(c.category)} — ${fmtRM(c.spent ?? c.total)}`;
      legend.appendChild(li);
    });
    // anomaly badges: mark flagged rows in the tx table
    window.__flaggedTxIds = new Set(anoms.map((a) => a.transactionId || a.id).filter(Boolean));
    return s;
  } catch (e) { return null; }
}

/* ---------- accounts CRUD ---------- */
let accountsCache = [];
async function refreshAccounts() {
  try {
    accountsCache = await api("GET", "/api/accounts");
    renderAccountsTable();
    syncAccountSelects();
    await refreshTransactions(); // account names may be referenced
  } catch (e) { /* banner shown */ }
}

function renderAccountsTable() {
  const tb = $("accounts-tbody");
  tb.innerHTML = "";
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
  $("tx-form-account").innerHTML = opts || `<option value="">(no accounts)</option>`;
  $("tx-form-secondary").innerHTML = `<option value="">—</option>` + opts;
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
    if (d && !d.value) d.value = new Date().toISOString().slice(0, 10);
  });
  $(cancelBtnId).addEventListener("click", () => form.classList.add("hidden"));
  form.addEventListener("submit", async (ev) => {
    ev.preventDefault();
    const data = Object.fromEntries(new FormData(form).entries());
    data.allowOverBudget = form.elements.allowOverBudget != null && form.elements.allowOverBudget.checked;
    const submitBtn = form.querySelector('button[type="submit"]');
    if (submitBtn) submitBtn.disabled = true;
    try {
      await submitFn(data);
      form.classList.add("hidden");
      hideExceptionBanner();
      await refreshAll();
    } catch (e) { /* banner already shown by api() */ } finally {
      if (submitBtn) submitBtn.disabled = false;
    }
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
  });
  $("budget-form-cancel").addEventListener("click", () => form.classList.add("hidden"));
  form.addEventListener("submit", async (ev) => {
    ev.preventDefault();
    const data = Object.fromEntries(new FormData(form).entries());
    const isEdit = form.dataset.mode === "edit" && !!form.dataset.editId;
    const submitBtn = form.querySelector('button[type="submit"]');
    if (submitBtn) submitBtn.disabled = true;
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
    } catch (e) { /* banner already shown by api() */ } finally {
      if (submitBtn) submitBtn.disabled = false;
    }
  });
})();

/* tx form: show secondary account select only for TRANSFER */
$("tx-form-type").addEventListener("change", () => {
  const isTransfer = $("tx-form-type").value === "TRANSFER";
  $("tx-form-secondary-wrap").classList.toggle("hidden", !isTransfer);
  $("tx-form-secondary").required = isTransfer;
});

bindCrudForm("tx-form", "tx-form-title", "btn-add-tx", "tx-form-cancel",
  (d) => api("POST", "/api/transactions", {
    id: d.id, type: d.type, accountId: d.accountId,
    targetAccountId: d.secondaryAccountId || null,
    category: d.category || null, amount: d.amount,
    date: d.date, description: d.description || "",
    allowOverBudget: !!d.allowOverBudget,
  }));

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
    const edit = el("button", { class: "btn-ghost btn-small", style: "margin-right:6px;" }, "Edit");
    edit.addEventListener("click", () => openBudgetEdit(b));
    const del = el("button", { class: "btn-danger-ghost" }, "Delete");
    del.addEventListener("click", async () => {
      if (!confirm(`Delete budget ${b.id} (${b.category})?`)) return;
      try { await api("DELETE", "/api/budgets/" + encodeURIComponent(b.id)); await refreshAll(); } catch (e) {}
    });
    actions.appendChild(edit);
    actions.appendChild(del);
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
  const qs = new URLSearchParams();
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
    tb.appendChild(el("tr")).appendChild(el("td", { colspan: "8", class: "empty-cell" }, "No transactions match the current filters."));
    return;
  }
  const flagged = window.__flaggedTxIds || new Set();
  txs.forEach((t) => {
    const tr = document.createElement("tr");
    const del = el("button", { class: "btn-danger-ghost", title: "Reverses the transaction and restores balances" }, "Delete");
    del.addEventListener("click", async () => {
      if (!confirm(`Delete transaction ${t.id}? Its effect on balances will be reversed.`)) return;
      try { await api("DELETE", "/api/transactions/" + encodeURIComponent(t.id)); await refreshAll(); } catch (e) {}
    });
    const amtCls = t.type === "INCOME" ? "pos" : t.type === "EXPENSE" ? "neg" : "";
    const sign = t.type === "INCOME" ? "+" : t.type === "EXPENSE" ? "−" : "";
    const flagBadge = flagged.has(t.id) || t.flagged ? `<span class="badge-flag" title="Flagged: amount > 2× category average (anomaly engine)">⚠ FLAGGED</span>` : "";
    tr.innerHTML =
      `<td class="amt">${esc(t.id)}${flagBadge}</td>` +
      `<td class="amt">${esc(t.date || "")}</td>` +
      `<td><span class="type-pill type-${esc(t.type || "")}">${esc(t.type || "")}</span></td>` +
      `<td class="amt">${esc(t.accountId || "")}${t.targetAccountId ? " → " + esc(t.targetAccountId) : ""}</td>` +
      `<td>${esc(t.category || "—")}</td>` +
      `<td class="amt ${amtCls}">${sign}${fmtRM(t.amount)}</td>` +
      `<td>${esc(t.description || "")}</td>` +
      `<td></td>`;
    tr.lastElementChild.appendChild(del);
    tb.appendChild(tr);
  });
}

$("tx-filter-form").addEventListener("submit", (ev) => {
  ev.preventDefault();
  txFilterState = {
    accountId: $("tx-filter-account").value,
    category: $("tx-filter-category").value,
    type: $("tx-filter-type").value,
    q: $("tx-filter-q").value.trim(),
    sortBy: $("tx-sort-by").value,
    order: $("tx-order").value,
  };
  refreshTransactions();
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
  await Promise.allSettled([
    refreshAccounts(),
    refreshBudgets(),
    refreshPayees(),
    refreshLoans(),
    refreshAnalytics(),
    refreshPersistence(),
  ]);
  syncCategoryFilter();
  refreshTransactions();
}

async function boot() {
  await refreshAll();
  // probe AI mode quietly
  try {
    const r = await api("POST", "/api/ai/chat", { message: "ping" });
    setModeBadge(r.mode, /live/i.test(r.mode || ""));
  } catch (e) {
    setModeBadge("backend unreachable", false);
  }
}

boot();
setInterval(refreshAnalytics, 30000); // auto-refresh Tab 2 charts
setInterval(refreshPersistence, 30000);
