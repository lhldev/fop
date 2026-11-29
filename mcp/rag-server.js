#!/usr/bin/env node
"use strict";

const fs = require("fs");
const path = require("path");

const SERVER_INFO = {
  name: "malaysian-finance-rag",
  version: "0.2.0",
};

const DEFAULT_PROTOCOL_VERSION = "2024-11-05";

function getKnowledgeDir() {
  return process.env.FOP_KNOWLEDGE_DIR || "knowledge";
}

// ---------------------------------------------------------------------------
// Malaysian bilingual financial tokenizer (EN/BM) with synonym expansion
// ---------------------------------------------------------------------------
// The SAME pipeline below is applied to both the query and every corpus
// chunk, so BM and EN phrasings, acronyms, and statutory RM figures match
// reliably in both directions.

// English + Bahasa Malaysia stopwords dropped from scoring tokens.
const STOPWORDS = new Set([
  // English function words
  "a", "an", "the", "and", "or", "nor", "but", "of", "for", "to", "in", "on",
  "at", "by", "with", "from", "into", "over", "under", "between", "than",
  "then", "so", "such", "not", "no", "if", "when", "where", "why", "how",
  "what", "which", "who", "whom", "whose", "that", "this", "these", "those",
  "is", "are", "was", "were", "be", "been", "being", "am", "do", "does",
  "did", "can", "could", "will", "would", "shall", "should", "may", "might",
  "must", "about", "all", "any", "both", "each", "few", "more", "most",
  "other", "some", "own", "same", "too", "very", "just", "also", "there",
  "here", "me", "my", "we", "our", "you", "your", "they", "them", "their",
  "he", "she", "his", "her", "us", "it", "its", "as",
  // Bahasa Malaysia function words
  "yang", "dan", "atau", "di", "ke", "dari", "untuk", "pada", "dengan",
  "adalah", "ialah", "itu", "ini", "kami", "kita", "saya", "anda", "mereka",
  "dia", "beliau", "apa", "apakah", "siapa", "bila", "kenapa", "bagaimana",
  "macam", "boleh", "tak", "tidak", "bukan", "juga", "sahaja", "saja",
  "lagi", "sudah", "telah", "akan", "sedang", "pun", "nya", "satu",
  "sebuah", "ada",
]);

// Currency & number normalization: "RM 2,500", "RM2,500", "rm 250 000",
// "2,500", "250k" and "2.5k" all reduce to the plain digit token "2500",
// so statutory figures (RM250,000, RM8,000, RM5.00) match reliably.
function normalizeCurrencyAndNumbers(text) {
  let out = text;
  // RM-prefixed amounts (comma or space grouped thousands, decimals). The
  // capture is bounded so it cannot eat the whitespace or sentence period
  // after the amount ("RM 250,000 per" must not fuse into "250000per").
  out = out.replace(
    /\brm\.?\s*(\d+(?:[,\s]\d{3})*(?:\.\d+)?)/gi,
    (_m, digits) => digits.replace(/[\s,]/g, "")
  );
  // Bare comma-grouped thousands: "2,500", "250,000,000"
  out = out.replace(/\b(\d{1,3})((?:,\d{3})+)\b/g, (_m, head, rest) =>
    head + rest.replace(/,/g, "")
  );
  // "250k" / "2.5k" -> "250000" / "2500"
  out = out.replace(/\b(\d+(?:\.\d+)?)\s*k\b/g, (_m, num) => {
    const n = Number(num);
    return Number.isFinite(n) ? String(Math.round(n * 1000)) : num;
  });
  // Trim trailing fractional zeros: "250000.00" -> "250000", "2.50" -> "2.5"
  out = out.replace(/(\d)\.(\d*?)0+(?=[^\d]|$)/g, (_m, whole, frac) =>
    frac.length > 0 ? whole + "." + frac : whole
  );
  out = out.replace(/(\d)\.(?=[^\d]|$)/g, "$1");
  return out;
}

// Lowercase, strip apostrophes (Touch 'n Go -> touch n go), normalize currency
// figures, then split into an ORDERED token sequence. Hyphen/slash compounds
// ("i-saraan", "50/30/20", "duitnow-qr") and decimals inside numbers stay
// intact as single tokens; "997" is already a plain token.
function tokenizeSequence(text) {
  const normalized = normalizeCurrencyAndNumbers(
    text.toLowerCase().replace(/[\u2018\u2019\u02bc`]/g, "")
  );
  const parts = normalized
    .split(/[^a-z0-9.\-\/]+/)
    .filter((t) => t.length > 0);
  const tokens = [];
  for (const part of parts) {
    if (/\d/.test(part)) {
      // Numeric token: trim stray leading/trailing dots ("5." -> "5")
      const num = part.replace(/^[.]+|[.]+$/g, "");
      if (num.length > 0) tokens.push(num);
    } else {
      // Word token: dots inside words are separators ("e.g" -> "e", "g")
      for (const sub of part.split(".")) {
        if (sub.length > 0) tokens.push(sub);
      }
    }
  }
  return tokens;
}

// Light single-pass suffix stemmer (never applied to numeric tokens or
// hyphen/slash compounds). The longest matching suffix is stripped once;
// stemming is symmetric across query and corpus, so BM "pelepasan" and
// "simpanan" collapse the same way on both sides.
const STEMMABLE_SUFFIXES = [
  // longest first: 4-char, 3-char, 2-char, 1-char
  "ment", // payment -> pay
  "ing", // spending -> spend
  "nya", // simpanannya -> simpanan
  "kan", // perbankan -> perbank
  "ed", // flagged -> flag
  "ly", // monthly -> month
  "es", // classes -> class
  "an", // pelepasan -> pelepas, simpanan -> simpan
  "s", // reliefs -> relief
];

function stemToken(token) {
  if (/\d/.test(token)) return token;
  let t = token;
  if (t.length >= 5 && t.endsWith("ies")) {
    t = t.slice(0, -3) + "y"; // priorities -> priority
  }
  for (const suf of STEMMABLE_SUFFIXES) {
    if (t.length >= suf.length + 3 && t.endsWith(suf)) {
      if (suf === "s" && t.endsWith("ss")) continue; // class, less stay intact
      t = t.slice(0, t.length - suf.length);
      break; // single pass: strip the longest suffix once, no cascading
    }
  }
  return t;
}

// Sequence tokens keep hyphen/slash compounds untouched; simple words get
// the light stemmer. Used for multi-word synonym-phrase key matching.
function stemSequence(seq) {
  return seq.map((t) =>
    t.includes("-") || t.includes("/") ? t : stemToken(t)
  );
}

function addProcessedToken(out, part) {
  if (part.length === 0) return;
  if (/\d/.test(part)) {
    out.add(part);
    return;
  }
  const stemmed = stemToken(part);
  if (
    stemmed.length >= 2 &&
    !STOPWORDS.has(part) &&
    !STOPWORDS.has(stemmed)
  ) {
    out.add(stemmed);
  }
}

// Matching token set for a text: hyphen/slash compounds are preserved whole
// ("i-saraan"), plus a compact form ("isaraan") and stemmed parts ("sara"),
// so "i-Saraan", "i saraan" and "isaraan" all overlap.
function processedTokenSet(text) {
  const seq = tokenizeSequence(text);
  const out = new Set();
  for (const raw of seq) {
    if (raw.includes("-") || raw.includes("/")) {
      out.add(raw);
      const compact = raw.replace(/[-\/]/g, "");
      if (compact.length > 0) out.add(compact);
      for (const part of raw.split(/[-\/]/)) {
        addProcessedToken(out, part);
      }
    } else {
      addProcessedToken(out, raw);
    }
  }
  return out;
}

// ---------------------------------------------------------------------------
// Bidirectional Malaysian financial acronym & BM/EN synonym map (SYNONYM_MAP)
// ---------------------------------------------------------------------------
// Every phrase inside a group is a lookup key of that group, so expansion is
// bidirectional: a query in BM ("Kumpulan Wang Simpanan Pekerja") expands to
// the EN tokens ("EPF") and vice versa. Canonical casing is preserved so the
// acronym/brand words (KWSP, DuitNow, i-Saraan) can be marked as distinctive
// scoring anchors. Acronym senses stay distinct: OFS here is the ombudsman
// (never merged with the "online financial scams" sense), and relief and
// rebate remain separate groups.
const SYNONYM_GROUPS = [
  // Cluster 1 — central bank & scam response
  ["BNM", "Bank Negara", "Bank Negara Malaysia", "central bank", "bank pusat"],
  ["NSRC", "997", "National Scam Response Centre", "Pusat Respons Scam Kebangsaan", "scam hotline"],
  ["kill switch", "killswitch", "ciri keselamatan", "butiran keselamatan"],
  ["OFS", "Ombudsman", "Ombudsman for Financial Services", "financial ombudsman"],
  ["BNMLINK", "BNMTELELINK", "Telelink", "aduan BNM"],
  // Cluster 2 — payments & e-wallets
  ["DuitNow", "DuitNow QR", "duit now", "national unified qr"],
  ["PayNet", "Payments Network Malaysia"],
  ["FPX", "Financial Process Exchange", "online banking payment", "perbankan internet"],
  ["e-wallet", "ewallet", "dompet elektronik", "dompet digital", "digital wallet", "mobile wallet"],
  ["TNG", "Touch n Go", "touchngo", "TNG eWallet", "tng e-wallet", "TNG Digital"],
  ["GO+", "GO Plus", "goplus"],
  ["GrabPay", "grab pay"],
  ["Boost", "Boost Bank"],
  ["MAE", "Maybank MAE", "Maybank Anytime Everyone"],
  // Cluster 3 — retirement savings: KWSP/EPF
  ["EPF", "KWSP", "Employees Provident Fund", "Kumpulan Wang Simpanan Pekerja"],
  ["Akaun Persaraan", "account 1", "retirement account"],
  ["Akaun Sejahtera", "account 2", "wellbeing account"],
  ["Akaun Fleksibel", "account 3", "flexible account"],
  ["i-Saraan", "isaraan", "i saraan", "caruman sukarela", "voluntary contribution", "simpanan sukarela"],
  // Cluster 4 — study financing: PTPTN & SSPN
  ["PTPTN", "Perbadanan Tabung Pendidikan Tinggi Nasional", "National Higher Education Fund Corporation", "myPTPTN"],
  ["Ujrah", "kos upah", "service charge", "caj perkhidmatan", "monthly service charge"],
  ["Kelas Pertama", "first class", "first class honours", "pengecualian bayaran balik", "loan repayment exemption"],
  ["SSPN", "Simpan SSPN", "Skim Simpanan Pendidikan Nasional", "National Education Savings Scheme", "SSPN Prime", "SSPN Plus"],
  // Cluster 5 — tax: LHDN/HASiL (relief and rebate stay separate)
  ["LHDN", "LHDNM", "HASiL", "Hasil Dalam Negeri", "Inland Revenue Board", "IRB"],
  ["pelepasan cukai", "tax relief", "tax deduction", "potongan cukai"],
  ["tax rebate", "rebat cukai", "rebate"],
  ["gaya hidup", "lifestyle", "lifestyle relief", "lifestyle expenses"],
  // Cluster 6 — deposit protection: PIDM & ASNB funds
  ["PIDM", "Perbadanan Insurans Deposit Malaysia", "Malaysia Deposit Insurance Corporation", "deposit insurance", "insurans deposit", "perlindungan deposit"],
  ["RM250,000", "250000", "250k", "deposit protection limit", "had perlindungan"],
  ["ASNB", "Amanah Saham Nasional Berhad", "PNB", "Permodalan Nasional Berhad", "unit trust", "dana unit amanah"],
  ["ASB", "Amanah Saham Bumiputera", "ASB 2"],
  ["ASM", "Amanah Saham Malaysia", "ASM 2 Wawasan", "ASM 3"],
  // Cluster 7 — student budgeting & living costs
  ["50/30/20", "50-30-20", "503020", "50 30 20", "peraturan 50/30/20", "peraturan belanjawan 50/30/20", "budget rule"],
  ["Belanjawanku", "belanjawan ku", "expenditure guide", "panduan perbelanjaan", "minimum cost of living"],
  ["Menu Rahmah", "Menu Rahmah RM5", "makan murah", "Payung Rahmah", "KPDN"],
  ["My50", "My 50", "My50 pass", "pas My50", "travel pass", "pas pengangkutan"],
  ["Kolej Kediaman", "residential college", "student hostel", "asrama", "dormitory", "student accommodation"],
  ["belanjawan", "bajet", "budget", "perbelanjaan", "expenses", "wang saku", "allowance", "simpanan", "savings"],
];

// Distinctive scoring anchors: acronym, brand, numeral and hyphen/slash
// compound tokens (KWSP, PTPTN, DuitNow, 250000, i-saraan, 50/30/20) carry
// more expansion weight than generic long-form words, so a chunk containing
// "PTPTN" outranks one merely sharing a stray "national".
const DISTINCTIVE_TOKENS = new Set();

function markDistinctive(phrase) {
  for (const word of phrase.split(/\s+/)) {
    const acronym = /[A-Z]/.test(word) && word === word.toUpperCase();
    const numeric = /\d/.test(word);
    const compound = /[-\/]/.test(word);
    const brand =
      word.slice(1).length > 0 && word.slice(1) !== word.slice(1).toLowerCase();
    if (!(acronym || numeric || compound || brand)) {
      continue;
    }
    for (const t of processedTokenSet(word)) {
      if (/^\d{1,2}$/.test(t)) continue; // bare "1", "2", "50" are too generic
      DISTINCTIVE_TOKENS.add(t);
    }
  }
}

// Built once at startup: stemmed phrase key -> group index, plus the
// processed token set of each group and the longest key length (in words).
const SYNONYM_INDEX = new Map();
const GROUP_TOKEN_SETS = [];
let MAX_SYNONYM_KEY_WORDS = 1;

function buildSynonymIndex() {
  SYNONYM_GROUPS.forEach((group, gi) => {
    const tokens = new Set();
    for (const phrase of group) {
      markDistinctive(phrase);
      const key = stemSequence(tokenizeSequence(phrase)).join(" ");
      if (key.length > 0 && !SYNONYM_INDEX.has(key)) {
        SYNONYM_INDEX.set(key, gi);
      }
      for (const t of processedTokenSet(phrase)) tokens.add(t);
    }
    GROUP_TOKEN_SETS.push(tokens);
  });
  for (const key of SYNONYM_INDEX.keys()) {
    const words = key.split(" ").length;
    if (words > MAX_SYNONYM_KEY_WORDS) MAX_SYNONYM_KEY_WORDS = words;
  }
}
buildSynonymIndex();

// Bidirectional expansion: any n-gram (1..MAX_SYNONYM_KEY_WORDS words) of the
// stemmed query sequence that hits a group key injects that group's full
// token set, so "KWSP" finds "EPF" text and "pelepasan cukai" finds
// "tax relief" text (and vice versa).
function expandQueryTokens(stemmedSeq) {
  const expansion = new Set();
  for (let n = 1; n <= MAX_SYNONYM_KEY_WORDS; n++) {
    for (let i = 0; i + n <= stemmedSeq.length; i++) {
      const key = stemmedSeq.slice(i, i + n).join(" ");
      const gi = SYNONYM_INDEX.get(key);
      if (gi !== undefined) {
        for (const t of GROUP_TOKEN_SETS[gi]) expansion.add(t);
      }
    }
  }
  return expansion;
}

// Direct query tokens score 1.0 per hit (bare single digits only 0.1: a
// lone "5" from "RM5" must not outrank real keywords when another chunk
// merely contains "5" in a date or heading). Synonym-expansion tokens score
// 0.5 when distinctive (acronym, brand, numeral, compound) and 0.2 for
// generic long-form words, so genuine phrasing still outranks acronym-only
// overlap.
function scoreTokenSet(haystack, directTokens, expansionTokens) {
  let score = 0;
  for (const t of directTokens) {
    if (haystack.has(t)) {
      score += /^\d$/.test(t) ? 0.1 : 1;
    }
  }
  for (const t of expansionTokens) {
    if (haystack.has(t)) {
      score += DISTINCTIVE_TOKENS.has(t) ? 0.5 : 0.2;
    }
  }
  return score;
}

const TOOLS = [
  {
    name: "hello_world",
    description:
      "Starter hello-world tool confirming malaysian-finance-rag MCP server connectivity and active knowledge directory.",
    inputSchema: {
      type: "object",
      properties: {
        name: {
          type: "string",
          description: "Optional caller name to greet",
        },
      },
      additionalProperties: false,
    },
  },
  {
    name: "search_knowledge",
    description:
      "Search the Malaysian finance RAG corpus (knowledge/*.md) by bilingual BM/EN keyword query with acronym, synonym and currency-figure normalization (e.g. KWSP<->EPF, gaya hidup<->lifestyle, RM250,000<->250k).",
    inputSchema: {
      type: "object",
      properties: {
        query: {
          type: "string",
          description:
            "Search keywords in English or Bahasa Malaysia (e.g., BNM, DuitNow, EPF, i-Saraan, LHDN pelepasan cukai, PIDM, ASNB, PTPTN ujrah, 50/30/20)",
        },
        limit: {
          type: "integer",
          description: "Maximum number of matching passages to return (default: 3)",
        },
      },
      required: ["query"],
      additionalProperties: false,
    },
  },
  {
    name: "get_document",
    description:
      "Retrieve a full Malaysian finance knowledge document by filename from FOP_KNOWLEDGE_DIR.",
    inputSchema: {
      type: "object",
      properties: {
        filename: {
          type: "string",
          description: "Markdown filename inside knowledge/ (e.g., student_budgeting_rules.md)",
        },
      },
      required: ["filename"],
      additionalProperties: false,
    },
  },
];

function listMarkdownFiles(dirPath) {
  try {
    if (!fs.existsSync(dirPath)) {
      return [];
    }
    return fs
      .readdirSync(dirPath)
      .filter((f) => f.endsWith(".md"))
      .sort();
  } catch (_err) {
    return [];
  }
}

function parseHeader(firstLine, fallbackName) {
  const parts = (firstLine || "").split("|");
  // Strict 4-column SOURCE|TITLE|URL|UPDATED_DATE line; the URL and date
  // columns may legitimately be empty, but source/title must be populated.
  if (
    parts.length === 4 &&
    parts[0].trim() !== "" &&
    parts[1].trim() !== ""
  ) {
    const header = {
      source: parts[0].trim(),
      title: parts[1].trim(),
      url: parts[2].trim(),
      updatedDate: parts[3].trim(),
    };
    header.citation = [header.source, header.title, header.url, header.updatedDate].join("|");
    header.headerValid = true;
    return header;
  }
  return {
    source: "FOP-RAG",
    title: fallbackName,
    url: "",
    updatedDate: "",
    citation: `FOP-RAG|${fallbackName}||`,
    headerValid: false,
  };
}

// In-memory document & section-chunk cache keyed by fullPath + mtimeMs so
// unchanged .md files are not re-read/re-parsed on every tool call.
const docCache = new Map();

function chunkMarkdown(body, fallbackTitle) {
  const lines = (body || "").split(/\r?\n/);
  const chunks = [];
  let rootTitle = fallbackTitle;
  let section = null; // current ## heading text
  let subsection = null; // current ### heading text
  let currentHeading = null; // heading text of the chunk being built (null = preamble)
  let currentLevel = null;
  let currentStartLine = 1;
  let currentLines = [];
  let inFence = false;

  function flush() {
    const text = currentLines.join("\n").trim();
    if (text.length > 0 || currentHeading !== null) {
      const headingPath = [rootTitle, section, subsection].filter(
        (p) => p !== null && p !== undefined && p.length > 0
      );
      chunks.push({
        sectionIndex: chunks.length,
        level: currentLevel,
        sectionHeading: currentHeading,
        breadcrumb: headingPath.join(" > "),
        headingPath,
        startLine: currentStartLine,
        lineCount: currentLines.length,
        text,
      });
    }
  }

  for (let i = 0; i < lines.length; i++) {
    // Track fenced code blocks: a '#'-prefixed line inside ``` fences is
    // content (e.g. a shell comment), not a Markdown heading.
    if (/^\s*(```|~~~)/.test(lines[i])) {
      inFence = !inFence;
      currentLines.push(lines[i]);
      continue;
    }
    if (inFence) {
      currentLines.push(lines[i]);
      continue;
    }
    const match = /^(#{1,3})\s+(.*)$/.exec(lines[i]);
    if (!match) {
      currentLines.push(lines[i]);
      continue;
    }
    flush();
    const level = match[1].length;
    const headingText = match[2].trim();
    if (level === 1) {
      rootTitle = headingText;
      section = null;
      subsection = null;
    } else if (level === 2) {
      section = headingText;
      subsection = null;
    } else {
      subsection = headingText;
    }
    currentHeading = headingText;
    currentLevel = level;
    currentStartLine = i + 1;
    currentLines = [];
  }
  flush();

  return chunks;
}

function loadDoc(fullPath) {
  const stat = fs.statSync(fullPath);
  const cached = docCache.get(fullPath);
  if (cached && cached.mtimeMs === stat.mtimeMs) {
    return cached.data;
  }
  const text = fs.readFileSync(fullPath, "utf8");
  const lines = text.split(/\r?\n/);
  const firstLine = lines[0] || "";
  const header = parseHeader(firstLine, path.basename(fullPath));
  const body = lines.slice(1).join("\n").trim();
  const chunks = chunkMarkdown(body, header.title);
  // Pre-compute processed token sets (per chunk and whole body) so repeated
  // searches reuse the bilingual tokenizer/synonym work across queries.
  const bodyTokens = processedTokenSet(
    `${header.source} ${header.title} ${body}`
  );
  const chunkTokenSets = chunks.map((c) =>
    processedTokenSet(
      `${c.sectionHeading || ""} ${c.breadcrumb} ${c.text}`
    )
  );
  const data = { header, body, text, chunks, bodyTokens, chunkTokenSets };
  docCache.set(fullPath, { mtimeMs: stat.mtimeMs, data });
  return data;
}

function countCorpusChunks(knowledgeDir, files) {
  const byFile = {};
  let total = 0;
  for (const file of files) {
    let count = 0;
    try {
      const doc = loadDoc(path.join(knowledgeDir, file));
      count = doc.chunks.length;
    } catch (_err) {
      count = 0;
    }
    byFile[file] = count;
    total += count;
  }
  return { total, byFile };
}

function handleHelloWorld(args) {
  const target =
    args && typeof args.name === "string" && args.name.trim()
      ? args.name.trim()
      : "Malaysian Finance Explorer";
  const knowledgeDir = getKnowledgeDir();
  const files = listMarkdownFiles(knowledgeDir);
  const corpusChunks = countCorpusChunks(knowledgeDir, files);
  return {
    content: [
      {
        type: "text",
        text: JSON.stringify(
          {
            status: "ok",
            server: SERVER_INFO.name,
            greeting: `Hello, ${target}! Always-on Malaysian Finance RAG MCP server is ready.`,
            knowledgeDir,
            documentsAvailable: files.length,
            files,
            corpusChunks,
          },
          null,
          2
        ),
      },
    ],
  };
}

function handleSearchKnowledge(args) {
  const rawQuery =
    args && typeof args.query === "string" ? args.query.trim() : "";
  const limit =
    args && Number.isInteger(args.limit) && args.limit > 0 ? args.limit : 3;
  const knowledgeDir = getKnowledgeDir();
  const files = listMarkdownFiles(knowledgeDir);

  if (files.length === 0) {
    return {
      content: [
        {
          type: "text",
          text: JSON.stringify(
            {
              query: rawQuery,
              knowledgeDir,
              matches: [],
              note: "Hello World RAG stub: no markdown documents found yet in knowledge directory.",
            },
            null,
            2
          ),
        },
      ],
    };
  }

  const directTokens = processedTokenSet(rawQuery);
  const directSeq = stemSequence(tokenizeSequence(rawQuery));
  const expansionTokens = expandQueryTokens(directSeq);
  const hasQuery = directTokens.size > 0 || expansionTokens.size > 0;

  const scored = [];
  for (const file of files) {
    const fullPath = path.join(knowledgeDir, file);
    let doc;
    try {
      doc = loadDoc(fullPath);
    } catch (_err) {
      continue;
    }
    const header = doc.header;

    const score = scoreTokenSet(doc.bodyTokens, directTokens, expansionTokens);
    if (score > 0 || !hasQuery) {
      scored.push({
        filename: file,
        source: header.source,
        title: header.title,
        url: header.url,
        updatedDate: header.updatedDate,
        citation: header.citation,
        score,
        excerpt: doc.body.slice(0, 500),
        chunkCount: doc.chunks.length,
      });
    }
  }

  scored.sort((a, b) => b.score - a.score || a.filename.localeCompare(b.filename));

  const topMatches = scored.slice(0, limit);
  const topChunks = [];
  for (const match of topMatches) {
    let doc;
    try {
      doc = loadDoc(path.join(knowledgeDir, match.filename));
    } catch (_err) {
      // File vanished or became unreadable after the scoring pass; skip it.
      continue;
    }
    const scoredChunks = [];
    for (let i = 0; i < doc.chunks.length; i++) {
      const chunk = doc.chunks[i];
      const chunkScore = scoreTokenSet(
        doc.chunkTokenSets[i],
        directTokens,
        expansionTokens
      );
      if (chunkScore > 0 || !hasQuery) {
        scoredChunks.push({
          index: i,
          breadcrumb: chunk.breadcrumb,
          sectionHeading: chunk.sectionHeading,
          score: chunkScore,
          text: chunk.text,
        });
      }
    }
    scoredChunks.sort((a, b) => b.score - a.score || a.index - b.index);
    topChunks.push({
      filename: match.filename,
      citation: match.citation,
      chunks: scoredChunks.slice(0, 3),
    });
  }

  return {
    content: [
      {
        type: "text",
        text: JSON.stringify(
          {
            query: rawQuery,
            knowledgeDir,
            matches: topMatches,
            topChunks,
          },
          null,
          2
        ),
      },
    ],
  };
}

function handleGetDocument(args) {
  const filename =
    args && typeof args.filename === "string" ? path.basename(args.filename.trim()) : "";
  const knowledgeDir = getKnowledgeDir();

  if (!filename) {
    return {
      isError: true,
      content: [
        {
          type: "text",
          text: "Missing required argument: filename",
        },
      ],
    };
  }

  const fullPath = path.join(knowledgeDir, filename);
  if (!fs.existsSync(fullPath)) {
    return {
      content: [
        {
          type: "text",
          text: JSON.stringify(
            {
              filename,
              knowledgeDir,
              found: false,
              note: `Starter RAG stub: document '${filename}' does not exist yet in '${knowledgeDir}'.`,
            },
            null,
            2
          ),
        },
      ],
    };
  }

  let doc;
  try {
    doc = loadDoc(fullPath);
  } catch (_err) {
    doc = null;
  }
  if (!doc) {
    return {
      content: [
        {
          type: "text",
          text: JSON.stringify(
            {
              filename,
              knowledgeDir,
              found: false,
              note: `Starter RAG stub: document '${filename}' could not be read from '${knowledgeDir}'.`,
            },
            null,
            2
          ),
        },
      ],
    };
  }
  const header = doc.header;
  const sections = doc.chunks.map((chunk) => ({
    index: chunk.sectionIndex,
    level: chunk.level,
    sectionHeading: chunk.sectionHeading,
    breadcrumb: chunk.breadcrumb,
    startLine: chunk.startLine,
    lineCount: chunk.lineCount,
    textPreview: chunk.text.slice(0, 160),
  }));

  return {
    content: [
      {
        type: "text",
        text: JSON.stringify(
          {
            filename,
            found: true,
            ...header,
            chunkCount: doc.chunks.length,
            sections,
            content: doc.text,
          },
          null,
          2
        ),
      },
    ],
  };
}

function handleRequest(msg) {
  if (!msg || typeof msg !== "object") {
    return null;
  }

  const { id, method, params } = msg;

  // Notifications have no id and expect no response
  if (id === undefined || id === null) {
    return null;
  }

  if (method === "initialize") {
    const requestedVersion =
      params && typeof params.protocolVersion === "string"
        ? params.protocolVersion
        : DEFAULT_PROTOCOL_VERSION;
    return {
      jsonrpc: "2.0",
      id,
      result: {
        protocolVersion: requestedVersion,
        capabilities: {
          tools: {},
        },
        serverInfo: SERVER_INFO,
      },
    };
  }

  if (method === "ping") {
    return {
      jsonrpc: "2.0",
      id,
      result: {},
    };
  }

  if (method === "tools/list") {
    return {
      jsonrpc: "2.0",
      id,
      result: {
        tools: TOOLS,
      },
    };
  }

  if (method === "tools/call") {
    const toolName = params && params.name;
    const toolArgs = (params && params.arguments) || {};

    if (toolName === "hello_world") {
      return {
        jsonrpc: "2.0",
        id,
        result: handleHelloWorld(toolArgs),
      };
    }
    if (toolName === "search_knowledge") {
      return {
        jsonrpc: "2.0",
        id,
        result: handleSearchKnowledge(toolArgs),
      };
    }
    if (toolName === "get_document") {
      return {
        jsonrpc: "2.0",
        id,
        result: handleGetDocument(toolArgs),
      };
    }

    return {
      jsonrpc: "2.0",
      id,
      error: {
        code: -32602,
        message: `Unknown tool: ${toolName}`,
      },
    };
  }

  return {
    jsonrpc: "2.0",
    id,
    error: {
      code: -32601,
      message: `Method not found: ${method}`,
    },
  };
}

let framingMode = "line";
let buffer = Buffer.alloc(0);

function sendResponse(responseObj) {
  if (!responseObj) {
    return;
  }
  const payload = JSON.stringify(responseObj);
  if (framingMode === "content-length") {
    const byteLength = Buffer.byteLength(payload, "utf8");
    process.stdout.write(`Content-Length: ${byteLength}\r\n\r\n${payload}`);
  } else {
    process.stdout.write(`${payload}\n`);
  }
}

function processBuffer() {
  while (buffer.length > 0) {
    const preview = buffer.slice(0, Math.min(buffer.length, 64)).toString("utf8");
    if (/^Content-Length:/i.test(preview.trimStart())) {
      framingMode = "content-length";
      const headerEnd = buffer.indexOf("\r\n\r\n");
      if (headerEnd === -1) {
        return;
      }
      const headerText = buffer.slice(0, headerEnd).toString("utf8");
      const match = /Content-Length:\s*(\d+)/i.exec(headerText);
      if (!match) {
        buffer = buffer.slice(headerEnd + 4);
        continue;
      }
      const contentLength = parseInt(match[1], 10);
      const bodyStart = headerEnd + 4;
      if (buffer.length < bodyStart + contentLength) {
        return;
      }
      const bodyText = buffer
        .slice(bodyStart, bodyStart + contentLength)
        .toString("utf8");
      buffer = buffer.slice(bodyStart + contentLength);
      dispatchJson(bodyText);
    } else {
      const newlineIdx = buffer.indexOf(0x0a); // '\n'
      if (newlineIdx === -1) {
        return;
      }
      const line = buffer.slice(0, newlineIdx).toString("utf8").trim();
      buffer = buffer.slice(newlineIdx + 1);
      if (line.length > 0) {
        dispatchJson(line);
      }
    }
  }
}

function dispatchJson(rawText) {
  let parsed;
  try {
    parsed = JSON.parse(rawText);
  } catch (err) {
    sendResponse({
      jsonrpc: "2.0",
      id: null,
      error: {
        code: -32700,
        message: `Parse error: ${err.message}`,
      },
    });
    return;
  }
  let response;
  try {
    response = handleRequest(parsed);
  } catch (err) {
    response = {
      jsonrpc: "2.0",
      id: parsed && parsed.id !== undefined ? parsed.id : null,
      error: {
        code: -32603,
        message: `Internal error: ${err.message}`,
      },
    };
  }
  sendResponse(response);
}

process.stdin.on("data", (chunk) => {
  buffer = Buffer.concat([buffer, chunk]);
  processBuffer();
});

process.stdin.on("end", () => {
  if (buffer.length > 0) {
    const trailing = buffer.toString("utf8").trim();
    buffer = Buffer.alloc(0);
    if (trailing.length > 0) {
      dispatchJson(trailing);
    }
  }
});
