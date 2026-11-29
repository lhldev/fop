#!/usr/bin/env node
"use strict";

const fs = require("fs");
const path = require("path");

const SERVER_INFO = {
  name: "malaysian-finance-rag",
  version: "1.0.0",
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
  "out", "off", "go",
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
  // Bare comma-grouped thousands: "2,500", "250,000,000". Space-grouped
  // thousands ("250 000", common in BM writing and queries) collapse the
  // same way; the 1-3-digit head keeps phone fragments like "2784 8888"
  // (4+4 digits) and prices with a units word from fusing.
  out = out.replace(/\b(\d{1,3})((?:[, ]\d{3})+)\b/g, (_m, head, rest) =>
    head + rest.replace(/[, ]/g, "")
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
  ["OFS", "Ombudsman", "Ombudsman for Financial Services", "financial ombudsman", "FMOS", "Financial Markets Ombudsman Service"],
  ["BNMLINK", "BNMTELELINK", "Telelink", "aduan BNM"],
  // Cluster 2 — payments & e-wallets
  ["mule account", "akaun keldai", "money mule"],
  ["safe account", "akaun selamat"],
  ["DuitNow", "DuitNow QR", "duit now", "national unified qr"],
  ["PayNet", "Payments Network Malaysia"],
  ["FPX", "Financial Process Exchange", "online banking payment", "perbankan internet"],
  ["e-wallet", "ewallet", "dompet elektronik", "dompet digital", "digital wallet", "mobile wallet"],
  ["TNG", "Touch n Go", "touchngo", "TNG eWallet", "tng e-wallet", "TNG Digital"],
  // "GO Plus" (not bare "GO+": the tokenizer splits the "+" away, which
  // would register the generic verb "go" as a group key and spuriously
  // expand money-flow queries into the e-wallet cluster)
  ["GO Plus", "goplus"],
  ["GrabPay", "grab pay"],
  ["Boost", "Boost Bank"],
  ["MAE", "Maybank MAE", "Maybank Anytime Everyone"],
  // Cluster 3 — retirement savings: KWSP/EPF
  ["EPF", "KWSP", "Employees Provident Fund", "Kumpulan Wang Simpanan Pekerja"],
  ["Akaun Persaraan", "account 1", "retirement account"],
  ["Akaun Sejahtera", "account 2", "wellbeing account"],
  ["Akaun Fleksibel", "account 3", "flexible account"],
  ["withdraw", "withdrawal", "withdrawals", "withdrawable", "pengeluaran", "tarik keluar", "withdraw money", "cash out"],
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
  ["GXBank", "GX Bank", "GX Bank Berhad", "digital bank", "bank digital", "bank digital berlesen", "licensed digital bank"],
  ["RM250,000", "250000", "250k", "deposit protection limit", "had perlindungan"],
  ["ASNB", "Amanah Saham Nasional Berhad", "PNB", "Permodalan Nasional Berhad", "unit trust", "dana unit amanah"],
  ["MMB", "Monthly Minimum Balance", "baki terendah bulanan", "baki minimum bulanan", "minimum monthly balance"],
  ["dividend", "dividen", "pengagihan", "income distribution", "distribution"],
  ["ASB", "Amanah Saham Bumiputera", "ASB 2"],
  ["ASM", "Amanah Saham Malaysia", "ASM 2 Wawasan", "ASM 3"],
  ["IBKR", "Interactive Brokers", "foreign brokerage", "global brokerage"],
  ["Wise", "TransferWise", "Wise Malaysia", "MYR to USD", "multi-currency account"],
  ["Irish domiciled", "Ireland domiciled", "UCITS", "UCITS ETF", "VWRA", "CSPX", "VUAA", "ISAC", "LSE ETF"],
  ["withholding tax", "WHT", "dividend withholding tax", "cukai pegangan dividen", "US estate tax"],
  ["tiered pricing", "fixed pricing", "fixed vs tiered", "tiered vs fixed", "IBKR commission", "trading fees"],
  // Cluster 7 — student budgeting & living costs
  ["50/30/20", "50-30-20", "503020", "50 30 20", "peraturan 50/30/20", "peraturan belanjawan 50/30/20", "budget rule"],
  ["Belanjawanku", "belanjawan ku", "expenditure guide", "panduan perbelanjaan", "minimum cost of living"],
  ["Menu Rahmah", "Menu Rahmah RM5", "makan murah", "Payung Rahmah", "KPDN"],
  ["My50", "My 50", "My50 pass", "pas My50", "travel pass", "pas pengangkutan"],
  ["Kolej Kediaman", "residential college", "student hostel", "asrama", "dormitory", "student accommodation"],
  ["emergency fund", "tabung kecemasan", "dana kecemasan", "emergency buffer", "rainy day fund"],
  ["student", "pelajar", "mahasiswa", "university student", "pelajar universiti"],
  ["RapidKL", "Rapid KL", "MyRapid"],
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

// Statutory-figure anchors outside any synonym group: RM 2,500 (LHDN
// Lifestyle relief cap) is a distinctive numeral anchor like PIDM's 250000,
// so a query citing the figure earns the full distinctive statute boost
// without injecting it as a synonym expansion token.
markDistinctive("RM2,500");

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

// Hybrid field-weighted BM25 retrieval. Classic BM25 (k1=1.2,
// b=0.55 — tuned empirically on 30 bilingual EN/BM/acronym Malaysian student
// queries so long heading-dense preamble chunks no longer out-compete the
// specific sections a query names) is computed per virtual field (TITLE
// 2.5x, SOURCE 1.8x, BODY 1.0x)
// over cached section chunks, then combined with phrase, bigram, statutory
// number and markdown-table boosts. Direct query tokens enter BM25 with
// term weight 1.0; synonym-expanded tokens are down-weighted at 0.5 so
// acronym-longform expansion cannot outvote the query's own phrasing.
const BM25_K1 = 1.2;
const BM25_B = 0.55;
const FIELD_WEIGHTS = { title: 2.5, source: 1.8, body: 1.0 };
const IDF_FLOOR = 0.05;
const IDF_CAP = 6.0;
const EXPANSION_TERM_WEIGHT = 0.5; // synonym tokens vs 1.0 for direct tokens
const PHRASE_BOOST = 3.0; // exact contiguous query phrase in field sequence
const BIGRAM_BOOST = 1.0; // per contiguous adjacent query pair (body)
const PHRASE_BIGRAM_CAP = 5.0; // total phrase + bigram contribution cap
const STATUTE_BOOST = 2.0; // per distinct matched numeric token (body/title)
const STATUTE_DISTINCTIVE_BOOST = 2.5; // when token is a distinctive numeral anchor
const STATUTE_MAX_DISTINCT_NUMBERS = 2; // cap total statute boost contribution
const TABLE_BOOST = 1.5; // flat boost for chunks containing a markdown table
const DEFAULT_SEARCH_LIMIT = 5;
// Hard bounds applied to `limit`/`topK` on `search_knowledge` so a
// degenerate request (limit: 999999) cannot dump the whole corpus with
// full chunk text in a single response.
const SEARCH_LIMIT_MIN = 1;
const SEARCH_LIMIT_MAX = 20;

// Field term-frequency map: term -> count. Compounds and their compact
// variants are preserved from the shared tokenizer pipeline.
function isStatutoryNumber(token) {
  return /^\d/.test(token) && token.length >= 2;
}

function fieldTfMap(fieldText) {
  const seq = tokenizeSequence(fieldText);
  const tf = new Map();
  for (const raw of seq) {
    let terms;
    if (raw.includes("-") || raw.includes("/")) {
      const termsList = [raw, raw.replace(/[-\/]/g, "")];
      for (const part of raw.split(/[-\/]/)) {
        if (part.length > 0 && !STOPWORDS.has(part) && !STOPWORDS.has(stemToken(part))) {
          termsList.push(part.length >= 3 ? stemToken(part) : part);
        }
      }
      terms = termsList;
    } else {
      const stemmed = stemToken(raw);
      terms =
        raw.length > 0 &&
        !STOPWORDS.has(raw) &&
        !STOPWORDS.has(stemmed) &&
        stemmed.length >= 2
          ? [stemmed]
          : [];
    }
    for (const term of terms) {
      if (/^\d$/.test(term)) continue; // "5" never indexes into BM25 fields
      tf.set(term, (tf.get(term) || 0) + 1);
    }
  }
  return tf;
}

// Corpus-wide field statistics: N (chunks; SOURCE uses doc count), average
// field lengths, and document frequencies per field. Rebuilt lazily on the
// first search after any cache change; derived from the per-chunk field
// structures computed at loadDoc time.
let corpusIndex = null;

function buildCorpusIndex(knowledgeDir, files) {
  const fieldLens = { title: 0, source: 0, body: 0 };
  const df = {
    title: new Map(),
    source: new Map(),
    body: new Map(),
  };
  let chunkCount = 0;
  let docCount = 0;
  for (const file of files) {
    let doc;
    try {
      doc = loadDoc(path.join(knowledgeDir, file));
    } catch (_err) {
      continue;
    }
    docCount++;
    for (const chunk of doc.chunks) {
      chunkCount++;
      fieldLens.title += chunk.bm25.fieldLens.title;
      fieldLens.body += chunk.bm25.fieldLens.body;
      for (const term of chunk.bm25.fieldTf.title.keys()) {
        df.title.set(term, (df.title.get(term) || 0) + 1);
      }
      for (const term of chunk.bm25.fieldTf.body.keys()) {
        df.body.set(term, (df.body.get(term) || 0) + 1);
      }
    }
    // SOURCE field is document-level: one sample per doc, propagated to
    // every chunk at query time.
    fieldLens.source += doc.bm25Source.fieldLen;
    const seenTerms = new Set(doc.bm25Source.fieldTf.keys());
    for (const term of seenTerms) {
      df.source.set(term, (df.source.get(term) || 0) + 1);
    }
  }
  const avgLen = {
    title: chunkCount > 0 ? fieldLens.title / chunkCount : 1,
    source: docCount > 0 ? fieldLens.source / docCount : 1,
    body: chunkCount > 0 ? fieldLens.body / chunkCount : 1,
  };
  const N = { title: chunkCount, source: docCount, body: chunkCount };
  return {
    stamp: files.join("|") + "#" + docCacheStamp(docCache),
    N,
    avgLen,
    df,
  };
}

function docCacheStamp(cache) {
  const parts = [];
  for (const [p, entry] of cache.entries()) {
    parts.push(`${p}:${entry.mtimeMs}`);
  }
  parts.sort();
  return parts.join(";");
}

function getCorpusIndex(knowledgeDir, files) {
  const stamp = files.join("|") + "#" + docCacheStamp(docCache);
  if (corpusIndex && corpusIndex.stamp === stamp) {
    return corpusIndex;
  }
  corpusIndex = buildCorpusIndex(knowledgeDir, files);
  return corpusIndex;
}

// Per-field BM25 for one weighted term bucket. `terms` is a map of
// term -> weight (direct tokens weight 1.0, synonym-expanded 0.5).
function bm25Field(field, fieldTf, fieldLen, avgLen, dfMap, N, terms) {
  let score = 0;
  const avg = avgLen > 0 ? avgLen : 1;
  for (const term of Object.keys(terms)) {
    const weight = terms[term];
    const tf = fieldTf.get(term);
    if (!tf || tf < 1) continue;
    // Cap effective tf: headings repeat via breadcrumb; numeric tokens are
    // monotonic and must not double-count from repeated mentions.
    const effectiveTf =
      field === "title" ? Math.min(tf, 3) : isStatutoryNumber(term) ? 1 : tf;
    const df = dfMap.get(term) || 0;
    const idfRaw = Math.log(1 + (N - df + 0.5) / (df + 0.5));
    const idf = Math.min(IDF_CAP, Math.max(IDF_FLOOR, idfRaw));
    const norm = BM25_K1 * (1 - BM25_B + (BM25_B * fieldLen) / avg);
    score += (weight * (idf * effectiveTf * (BM25_K1 + 1))) / (effectiveTf + norm);
  }
  return score;
}

// Contiguity scan: does `seq` contain `sub` as an adjacent run?
function containsSubsequence(seq, sub) {
  if (sub.length < 1 || seq.length < sub.length) return false;
  const limit = seq.length - sub.length;
  for (let i = 0; i <= limit; i++) {
    let ok = true;
    for (let j = 0; j < sub.length; j++) {
      if (seq[i + j] !== sub[j]) {
        ok = false;
        break;
      }
    }
    if (ok) return true;
  }
  return false;
}

function countBigramHits(bodySeq, directSeq) {
  if (directSeq.length < 2) return 0;
  let hits = 0;
  const cap = Math.min(3, directSeq.length - 1);
  for (let i = 0; i + 1 < directSeq.length && hits < cap; i++) {
    if (containsSubsequence(bodySeq, [directSeq[i], directSeq[i + 1]])) {
      hits++;
    }
  }
  return hits;
}

// Statutory number boost: distinct normalized numeric tokens (length >= 2,
// or any numeric token when the query has no other tokens) that appear
// exactly in the chunk body or title field maps.
function statuteBoost(queryNums, chunkTf) {
  let boost = 0;
  const seen = new Set();
  for (const token of queryNums) {
    if (seen.has(token)) continue;
    if (seen.size >= STATUTE_MAX_DISTINCT_NUMBERS) break;
    if (chunkTf.body.has(token) || chunkTf.title.has(token)) {
      seen.add(token);
      boost += DISTINCTIVE_TOKENS.has(token)
        ? STATUTE_DISTINCTIVE_BOOST
        : STATUTE_BOOST;
    }
  }
  return boost;
}

// Markdown table detection (pipe-delimited row + separator row).
function hasMarkdownTable(text) {
  return /^\|.*\|/m.test(text) && /^\|[\s:|-]+\|/m.test(text);
}

const TOOLS = [
  {
    name: "hello_world",
    description:
      "Starter hello-world tool confirming malaysian-finance-rag MCP server (v1.0.0) connectivity and active knowledge directory; also reports document, chunk, and indexed-term statistics for the RAG corpus.",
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
      "Hybrid BM25 keyword search over Malaysian finance RAG corpus sections (knowledge/*.md) with field weighting (heading 2.5x, source 1.8x, body 1.0x), bilingual BM/EN synonym expansion (KWSP<->EPF, gaya hidup<->lifestyle), currency-figure normalization (RM250,000<->250k), exact phrase/bigram and statutory number boosts. Accepts `limit` (default 5) or its alias `topK`, plus optional `sourceFilter` (e.g. BNM, LHDN, PIDM).",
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
          description: "Maximum number of matching passages to return (default: 5)",
        },
        topK: {
          type: "integer",
          description: "Alias of limit; takes precedence when both are set",
        },
        sourceFilter: {
          type: "string",
          description:
            "Case-insensitive substring filter on the document header source (e.g. BNM, LHDN, PIDM); empty means no filter",
        },
      },
      required: ["query"],
      additionalProperties: false,
    },
  },
  {
    name: "get_document",
    description:
      "Retrieve a full Malaysian finance knowledge document by filename from FOP_KNOWLEDGE_DIR. Accepts `filename` or its alias `document` (with or without .md suffix); optional `section` selects a single chunk by 0-based sectionIndex or heading/breadcrumb text.",
    inputSchema: {
      type: "object",
      properties: {
        filename: {
          type: "string",
          description: "Markdown filename inside knowledge/ (e.g., student_budgeting_rules.md); takes precedence over `document`",
        },
        document: {
          type: "string",
          description:
            "Alias of filename; accepts bare name without .md suffix (e.g., student_budgeting_rules)",
        },
        section: {
          type: ["integer", "string"],
          description:
            "Optional: 0-based sectionIndex, or case-insensitive sectionHeading/breadcrumb text match; returns only that section",
        },
      },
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
        hasTable: !inFence && hasMarkdownTable(text),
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
  // BM25 field statistics per chunk: TITLE (sectionHeading + breadcrumb),
  // SOURCE (doc-level header.source + title fallback), BODY (chunk.text).
  // Body sequences keep duplicates (stemmed, not set-deduplicated) for exact
  // phrase/bigram contiguity scans at query time.
  const sourceFieldText = header.headerValid
    ? header.source
    : `${header.source} ${header.title}`;
  const bm25Source = {
    fieldTf: fieldTfMap(sourceFieldText),
    fieldLen: sourceFieldText.length > 0 ? tokenizeSequence(sourceFieldText).length : 1,
  };
  for (const chunk of chunks) {
    const titleFieldText = `${chunk.sectionHeading || ""} ${chunk.breadcrumb}`;
    const bodySeq = stemSequence(tokenizeSequence(chunk.text));
    const titleSeq = stemSequence(tokenizeSequence(titleFieldText));
    chunk.bm25 = {
      fieldLens: {
        title: titleFieldText.length > 0 ? titleSeq.length : 1,
        body: bodySeq.length > 0 ? bodySeq.length : 1,
      },
      fieldTf: {
        title: fieldTfMap(titleFieldText),
        body: fieldTfMap(chunk.text),
      },
      bodySeq,
      titleSeq,
    };
  }
  const data = {
    header,
    body,
    text,
    chunks,
    bodyTokens,
    chunkTokenSets,
    bm25Source,
  };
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

// Distinct indexed-term statistics for hello_world diagnostics, derived
// from the same BM25 corpus index used at query time (warmed eagerly so
// the first search reuses it).
function countCorpusTerms(knowledgeDir, files) {
  const index = getCorpusIndex(knowledgeDir, files);
  const distinct = new Set();
  for (const term of index.df.title.keys()) distinct.add(term);
  for (const term of index.df.source.keys()) distinct.add(term);
  for (const term of index.df.body.keys()) distinct.add(term);
  return {
    title: index.df.title.size,
    source: index.df.source.size,
    body: index.df.body.size,
    distinct: distinct.size,
  };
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
            termsIndexed: countCorpusTerms(knowledgeDir, files),
          },
          null,
          2
        ),
      },
    ],
  };
}

function firstPositiveInteger(...values) {
  for (const v of values) {
    if (typeof v === "number" && Number.isInteger(v) && v > 0) return v;
  }
  return null;
}

function pickString(...values) {
  for (const v of values) {
    if (typeof v === "string" && v.trim().length > 0) return v.trim();
  }
  return "";
}

function matchedTermsFor(directTokens, expansionTokens, chunkTokenSet) {
  const matched = [];
  for (const t of directTokens) {
    if (chunkTokenSet.has(t)) matched.push(t);
  }
  for (const t of expansionTokens) {
    if (chunkTokenSet.has(t) && !matched.includes(t)) matched.push(t);
  }
  return matched;
}

function handleSearchKnowledge(args) {
  const rawQuery =
    args && typeof args.query === "string" ? args.query.trim() : "";
  // topK is an alias of limit and wins when both are set. Requests that
  // are positive integers are clamped to SEARCH_LIMIT_MIN..MAX so a
  // degenerate request (limit: 999999) cannot dump the whole corpus with
  // full chunk text in a single response; non-integer/non-positive values
  // fall back to DEFAULT_SEARCH_LIMIT. The applied limit is echoed in the
  // response.
  const requestedLimit =
    firstPositiveInteger(args && args.topK, args && args.limit) ||
    DEFAULT_SEARCH_LIMIT;
  const limit = Math.min(Math.max(requestedLimit, SEARCH_LIMIT_MIN), SEARCH_LIMIT_MAX);
  const limitClamped = requestedLimit !== limit;
  const sourceFilter =
    args && typeof args.sourceFilter === "string"
      ? args.sourceFilter.trim().toLowerCase()
      : "";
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
              resultCount: 0,
              matches: [],
              note: "No markdown documents found in knowledge directory.",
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

  if (!hasQuery) {
    // Empty or stopword-only query: a missing query must not degenerate
    // into "return every chunk of the corpus" — return an empty, explicit
    // result instead.
    return {
      isError: true,
      content: [
        {
          type: "text",
          text: JSON.stringify(
            {
              query: rawQuery,
              knowledgeDir,
              resultCount: 0,
              matches: [],
              topChunks: [],
              note: "Query produced no searchable tokens (empty, whitespace, or stopword-only).",
            },
            null,
            2
          ),
        },
      ],
    };
  }

  // Weighted term buckets: direct tokens 1.0 (bare 1-2 digit tokens 0.1:
  // fragments of compounds like 50/30/20, or stray "RM 5" style amounts,
  // must not match any "RM 50" occurrence at full weight), synonym
  // expansions 0.5. Expansion tokens already covered as direct keep 1.0.
  const termWeights = {};
  for (const t of directTokens) {
    termWeights[t] = /^\d{1,2}$/.test(t) ? 0.1 : 1;
  }
  for (const t of expansionTokens) {
    if (termWeights[t] === undefined) {
      termWeights[t] = EXPANSION_TERM_WEIGHT;
    }
  }
  // Statutory numbers: normalized numeric tokens from the direct sequence
  // (length >= 2 when other tokens exist, else any numeric token).
  const hasOtherTokens =
    directSeq.some((t) => !/^\d/.test(t)) || expansionTokens.size > 0;
  const queryNums = directSeq.filter(
    (t) =>
      /^\d/.test(t) && (hasOtherTokens ? t.length >= 2 : t.length >= 1)
  );

  const index = getCorpusIndex(knowledgeDir, files);

  const docMatches = [];
  const allChunkMatches = [];
  for (const file of files) {
    const fullPath = path.join(knowledgeDir, file);
    let doc;
    try {
      doc = loadDoc(fullPath);
    } catch (_err) {
      continue;
    }
    const header = doc.header;
    if (
      sourceFilter &&
      !header.source.toLowerCase().includes(sourceFilter)
    ) {
      continue; // sourceFilter applied before scoring/sorting
    }

    // Document-level fallback score: flat set-overlap (kept for `matches`
    // ordering of documents that contain the keywords anywhere).
    const docScore = scoreTokenSet(
      doc.bodyTokens,
      directTokens,
      expansionTokens
    );
    if (docScore > 0) {
      docMatches.push({
        filename: file,
        source: header.source,
        title: header.title,
        url: header.url,
        updatedDate: header.updatedDate,
        citation: header.citation,
        score: docScore,
        excerpt: doc.body.slice(0, 500),
        chunkCount: doc.chunks.length,
      });
    }

    // Hybrid field-weighted BM25 + boosts per chunk.
    for (let i = 0; i < doc.chunks.length; i++) {
      const chunk = doc.chunks[i];
      const bm25 = chunk.bm25;
      const bm25Parts = { title: 0, source: 0, body: 0 };
      bm25Parts.title = bm25Field(
        "title",
        bm25.fieldTf.title,
        bm25.fieldLens.title,
        index.avgLen.title,
        index.df.title,
        index.N.title,
        termWeights
      );
      bm25Parts.source = bm25Field(
        "source",
        doc.bm25Source.fieldTf,
        doc.bm25Source.fieldLen,
        index.avgLen.source,
        index.df.source,
        index.N.source,
        termWeights
      );
      bm25Parts.body = bm25Field(
        "body",
        bm25.fieldTf.body,
        bm25.fieldLens.body,
        index.avgLen.body,
        index.df.body,
        index.N.body,
        termWeights
      );

      // Exact contiguous phrase boost on BODY and TITLE sequences.
      let phrase = 0;
      if (directSeq.length >= 2) {
        if (containsSubsequence(bm25.bodySeq, directSeq)) {
          phrase += PHRASE_BOOST * FIELD_WEIGHTS.body;
        }
        if (containsSubsequence(bm25.titleSeq, directSeq)) {
          phrase += PHRASE_BOOST * FIELD_WEIGHTS.title;
        }
      }
      // Bigram fallback boost on the body sequence (capped at min(3, n-1)).
      const bigramHits = countBigramHits(bm25.bodySeq, directSeq);
      let bigram = bigramHits * BIGRAM_BOOST * FIELD_WEIGHTS.body;
      // Cap total phrase + bigram contribution.
      if (phrase + bigram > PHRASE_BIGRAM_CAP) {
        const scale = PHRASE_BIGRAM_CAP / (phrase + bigram);
        phrase *= scale;
        bigram *= scale;
      }

      const statute = statuteBoost(queryNums, bm25.fieldTf);
      const table = chunk.hasTable ? TABLE_BOOST : 0;

      const score =
        FIELD_WEIGHTS.title * bm25Parts.title +
        FIELD_WEIGHTS.source * bm25Parts.source +
        FIELD_WEIGHTS.body * bm25Parts.body +
        phrase +
        bigram +
        statute +
        table;

      const matchedTerms = matchedTermsFor(
        directTokens,
        expansionTokens,
        doc.chunkTokenSets[i]
      );

      if (score > 0) {
        allChunkMatches.push({
          filename: file,
          source: header.source,
          title: header.title,
          url: header.url,
          updatedDate: header.updatedDate,
          citation: header.citation,
          sectionHeading: chunk.sectionHeading,
          breadcrumb: chunk.breadcrumb,
          index: i,
          score,
          scoreBreakdown: {
            bm25: {
              title: bm25Parts.title,
              source: bm25Parts.source,
              body: bm25Parts.body,
            },
            phrase,
            bigram,
            statute,
            table,
          },
          matchedTerms,
          excerpt: chunk.text.slice(0, 500),
          text: chunk.text,
        });
      }
    }
  }

  allChunkMatches.sort(
    (a, b) =>
      b.score - a.score ||
      a.filename.localeCompare(b.filename) ||
      a.index - b.index
  );
  docMatches.sort(
    (a, b) => b.score - a.score || a.filename.localeCompare(b.filename)
  );

  // Document-level `matches` surface the best-scoring chunk per document
  // with full metadata (filename/source/title/url/updatedDate/citation/
  // sectionHeading/breadcrumb/score/matchedTerms/excerpt).
  const bestChunkByDoc = new Map();
  for (const cm of allChunkMatches) {
    if (!bestChunkByDoc.has(cm.filename)) bestChunkByDoc.set(cm.filename, cm);
  }
  const topMatches = [];
  for (const dm of docMatches) {
    const best = bestChunkByDoc.get(dm.filename);
    if (best) {
      topMatches.push({
        filename: dm.filename,
        source: dm.source,
        title: dm.title,
        url: dm.url,
        updatedDate: dm.updatedDate,
        citation: dm.citation,
        sectionHeading: best.sectionHeading,
        breadcrumb: best.breadcrumb,
        score: best.score,
        scoreBreakdown: best.scoreBreakdown,
        matchedTerms: best.matchedTerms,
        excerpt: best.excerpt,
        chunkCount: dm.chunkCount,
      });
    } else if (!hasQuery) {
      // Unreachable in practice: hasQuery === true beyond the empty-query
      // early return, and every doc with docScore > 0 also has at least one
      // scored chunk. Retained purely as a defensive guard.
      topMatches.push(dm);
    }
  }
  topMatches.sort(
    (a, b) => b.score - a.score || a.filename.localeCompare(b.filename)
  );
  topMatches.length = Math.min(topMatches.length, limit);

  const topChunks = [];
  for (const m of topMatches) {
    const file = m.filename;
    const chunksForFile = allChunkMatches.filter((c) => c.filename === file);
    if (chunksForFile.length === 0) continue;
    topChunks.push({
      filename: file,
      citation: chunksForFile[0].citation,
      chunks: chunksForFile.slice(0, 3).map((c) => ({
        index: c.index,
        breadcrumb: c.breadcrumb,
        sectionHeading: c.sectionHeading,
        score: c.score,
        scoreBreakdown: c.scoreBreakdown,
        matchedTerms: c.matchedTerms,
        text: c.text,
      })),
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
            limit,
            ...(limitClamped ? { requestedLimit, note: `limit clamped from ${requestedLimit} to ${limit}` } : {}),
            resultCount: topMatches.length,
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
  // `filename` wins over the `document` alias when both are set (lenient
  // backward compatibility: differing values never error).
  let filename = pickString(args && args.filename, args && args.document);
  if (!filename) {
    return {
      isError: true,
      content: [
        {
          type: "text",
          text: "Missing required argument: filename (or its alias document)",
        },
      ],
    };
  }
  if (!filename.toLowerCase().endsWith(".md")) {
    filename += ".md";
  }
  // Reject path separators, backslashes, and control characters (null
  // bytes crash fs calls synchronously; \ only encodes a separator on
  // Windows hosts) on the raw request *before* basename normalization,
  // so any traversal attempt (`../x`, `/etc/passwd`) is answered with a
  // clean isError instead of silently reading basename-resolved targets.
  if (/[\u0000-\u001f\\/]/.test(filename)) {
    return {
      isError: true,
      content: [
        {
          type: "text",
          text: "Invalid filename: path separators, backslashes, or control characters are not allowed.",
        },
      ],
    };
  }
  filename = path.basename(filename); // defense in depth: basename-resolved
  // name still cannot escape the knowledge directory
  // The knowledge corpus only ever serves `*.md` files: a request that
  // still points at a non-markdown target (e.g. traversal residue) is
  // rejected here, after basename + `.md` normalization, rather than
  // probing the filesystem.
  if (!filename.toLowerCase().endsWith(".md") || filename === ".md") {
    return {
      isError: true,
      content: [
        {
          type: "text",
          text: JSON.stringify(
            {
              filename,
              knowledgeDir: getKnowledgeDir(),
              found: false,
              note: "Only .md documents from the knowledge directory can be retrieved.",
            },
            null,
            2
          ),
        },
      ],
    };
  }
  const sectionArg = args ? args.section : undefined;
  const knowledgeDir = getKnowledgeDir();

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
              note: `Document '${filename}' does not exist in '${knowledgeDir}'.`,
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
              note: `Document '${filename}' could not be read from '${knowledgeDir}'.`,
            },
            null,
            2
          ),
        },
      ],
    };
  }
  const header = doc.header;

  // Optional `section` filter: integer sectionIndex or heading/breadcrumb
  // text (exact case-insensitive first, then substring). Never errors on a
  // miss: returns the full document with a note.
  let sectionNote = null;
  let selected = null;
  if (sectionArg !== undefined && sectionArg !== null) {
    if (typeof sectionArg === "number" && Number.isInteger(sectionArg)) {
      if (sectionArg >= 0 && sectionArg < doc.chunks.length) {
        selected = doc.chunks[sectionArg];
      } else {
        sectionNote = `section ${sectionArg} not found (0..${doc.chunks.length - 1})`;
      }
    } else if (typeof sectionArg === "string" && sectionArg.trim().length > 0) {
      const needle = sectionArg.trim().toLowerCase();
      selected =
        doc.chunks.find(
          (c) =>
            (c.sectionHeading || "").toLowerCase() === needle ||
            c.breadcrumb.toLowerCase() === needle
        ) ||
        doc.chunks.find(
          (c) =>
            (c.sectionHeading || "").toLowerCase().includes(needle) ||
            c.breadcrumb.toLowerCase().includes(needle)
        );
      if (!selected) {
        sectionNote = `section '${sectionArg.trim()}' not found`;
      }
    }
  }

  if (selected) {
    const chunk = selected;
    const section = {
      index: chunk.sectionIndex,
      level: chunk.level,
      sectionHeading: chunk.sectionHeading,
      breadcrumb: chunk.breadcrumb,
      startLine: chunk.startLine,
      lineCount: chunk.lineCount,
      hasTable: chunk.hasTable,
      text: chunk.text,
    };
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
              selectedSection: chunk.sectionIndex,
              sections: [section],
              section,
              content: chunk.text,
            },
            null,
            2
          ),
        },
      ],
    };
  }

  const sections = doc.chunks.map((chunk) => ({
    index: chunk.sectionIndex,
    level: chunk.level,
    sectionHeading: chunk.sectionHeading,
    breadcrumb: chunk.breadcrumb,
    startLine: chunk.startLine,
    lineCount: chunk.lineCount,
    hasTable: chunk.hasTable,
    textPreview: chunk.text.slice(0, 160),
  }));

  const payload = {
    filename,
    found: true,
    ...header,
    chunkCount: doc.chunks.length,
    sections,
    content: doc.text,
  };
  if (sectionNote) {
    payload.note = sectionNote;
  }

  return {
    content: [
      {
        type: "text",
        text: JSON.stringify(payload, null, 2),
      },
    ],
  };
}
function handleRequest(msg) {
  if (!msg || typeof msg !== "object") {
    // A scalar or null ("hello", 5, null) is not a JSON-RPC message.
    // id-less null is correct per spec: the id cannot be known.
    return {
      jsonrpc: "2.0",
      id: null,
      error: {
        code: -32600,
        message: `Invalid Request: expected a JSON-RPC 2.0 object, got ${JSON.stringify(msg).slice(0, 80)}`,
      },
    };
  }
  if (Array.isArray(msg)) {
    // Batches are not supported by this server; per JSON-RPC 2.0 a batch
    // containing anything invalid must be answered -32600. id-less null:
    // a batch has no single id.
    return {
      jsonrpc: "2.0",
      id: null,
      error: {
        code: -32600,
        message: `Invalid Request: batch arrays are not supported (received ${msg.length} entr${msg.length === 1 ? "y" : "ies"})`,
      },
    };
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

// Inbound framing guards: a single JSON-RPC message must fit within
// MAX_MESSAGE_BYTES and its header block within MAX_HEADER_BYTES. Clients
// declaring larger values (or streaming an unterminated header forever)
// get a protocol error and a resync instead of unbounded buffer growth.
const MAX_MESSAGE_BYTES = 8 * 1024 * 1024;
const MAX_HEADER_BYTES = 8192;

// Content-Length headers may be terminated by either CRLF CRLF or LF LF
// (some LSP-style peers use LF-only). Returns { end, sep } or null.
function findHeaderEnd(buf) {
  const crlf = buf.indexOf("\r\n\r\n");
  const lf = buf.indexOf("\n\n");
  if (crlf === -1 && lf === -1) return null;
  if (crlf === -1) return { end: lf, sep: 2 };
  if (lf === -1) return { end: crlf, sep: 4 };
  if (crlf + 4 <= lf + 2) return { end: crlf, sep: 4 };
  return { end: lf, sep: 2 };
}

// Leading whitespace before a Content-Length header is legal; latin1 is
// split-safe for the fixed-width ASCII probe so multi-byte UTF-8 sequences
// straddling the 64-byte window never break detection.
function looksLikeContentLength(buf) {
  const probe = buf.slice(0, Math.min(buf.length, 64)).toString("latin1");
  return /^\s*Content-Length:/i.test(probe);
}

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
    if (looksLikeContentLength(buffer)) {
      // Latch output framing at header detection so protocol-level error
      // responses (e.g. -32600 for an invalid Content-Length) are emitted
      // in the same framing the client is using, not in a stale mode.
      framingMode = "content-length";
      const header = findHeaderEnd(buffer);
      if (!header) {
        if (buffer.length > MAX_HEADER_BYTES) {
          // Unterminated oversized header: drop it and resync on the next
          // line so the buffer can never grow unboundedly.
          const nl = buffer.indexOf(0x0a);
          if (nl === -1) {
            buffer = Buffer.alloc(0);
            return;
          }
          buffer = buffer.slice(nl + 1);
          continue;
        }
        if (buffer.length > MAX_MESSAGE_BYTES) {
          buffer = Buffer.alloc(0);
          return;
        }
        return;
      }
      const headerEnd = header.end;
      const bodyStart = headerEnd + header.sep;
      const headerText = buffer.slice(0, headerEnd).toString("utf8");
      const match = /Content-Length:\s*(\d+)/i.exec(headerText);
      if (!match) {
        buffer = buffer.slice(bodyStart);
        continue;
      }
      const contentLength = parseInt(match[1], 10);
      if (
        !Number.isSafeInteger(contentLength) ||
        contentLength < 0 ||
        contentLength > MAX_MESSAGE_BYTES ||
        headerEnd > MAX_HEADER_BYTES
      ) {
        // Spec-inconformant or oversize: answer -32600 in the client's own
        // framing, then skip the header block AND whatever part of the
        // declared body is already buffered (capped so a bogus huge length
        // cannot consume the real stream) before resyncing, so the body
        // bytes are not re-fed line-by-line as parse garbage.
        sendResponse({
          jsonrpc: "2.0",
          id: null,
          error: {
            code: -32600,
            message: "Invalid or oversized Content-Length",
          },
        });
        const skippable = Math.min(
          contentLength > 0 && Number.isSafeInteger(contentLength)
            ? contentLength
            : 0,
          MAX_MESSAGE_BYTES,
          buffer.length - bodyStart
        );
        buffer = buffer.slice(bodyStart + skippable);
        continue;
      }
      if (contentLength === 0) {
        // Zero-length body carries no JSON message; skip it instead of
        // feeding "" to JSON.parse (which would emit a spurious -32700).
        buffer = buffer.slice(bodyStart);
        continue;
      }
      if (buffer.length < bodyStart + contentLength) {
        return; // wait for the full body before slicing (byte-exact, so
        // multi-byte UTF-8 sequences split across chunks stay intact)
      }
      const bodyText = buffer
        .slice(bodyStart, bodyStart + contentLength)
        .toString("utf8");
      buffer = buffer.slice(bodyStart + contentLength);
      dispatchJson(bodyText);
    } else {
      const newlineIdx = buffer.indexOf(0x0a); // '\n'
      if (newlineIdx === -1) {
        if (buffer.length > MAX_MESSAGE_BYTES) {
          buffer = Buffer.alloc(0);
          return;
        }
        return; // wait for the line terminator
      }
      const line = buffer.slice(0, newlineIdx).toString("utf8").trim();
      buffer = buffer.slice(newlineIdx + 1);
      if (framingMode === "content-length") {
        // Output framing follows the mode of the most recently framed
        // inbound message so a newline client never receives
        // Content-Length-framed responses after a stray framed message.
        framingMode = "line";
      }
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
    if (looksLikeContentLength(buffer)) {
      // Truncated Content-Length body at EOF: discard rather than feed a
      // partial UTF-8/JSON payload to JSON.parse.
      buffer = Buffer.alloc(0);
      return;
    }
    const trailing = buffer.toString("utf8").trim();
    buffer = Buffer.alloc(0);
    if (trailing.length > 0) {
      dispatchJson(trailing);
    }
  }
});
