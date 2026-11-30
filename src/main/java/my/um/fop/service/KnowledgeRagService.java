package my.um.fop.service;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Locale;
import my.um.fop.util.Json;

/**
 * Pure-Java keyword RAG over the Malaysian finance corpus in knowledge/*.md.
 * Corpus loading, tokenizing, scoring and JSON output all happen here
 * (AGENTS.md §3.1); {@code mcp/rag-server.js} only forwards HTTP calls to this
 * service. Uses plain arrays and an int counter only — no java.util collections,
 * streams or external JSON libraries (AGENTS.md §3.2).
 */
public class KnowledgeRagService {
    // Named integer scoring weights, one viva-explainable contribution each.
    private static final int W_HEADING = 3; // query token appears in the section heading
    private static final int W_KEYWORDS = 2; // query token appears in the "*Keywords:*" line
    private static final int W_BODY = 1; // query token appears anywhere in the section body
    private static final int W_SOURCE = 2; // query token equals the document source tag
    private static final int BONUS_PHRASE = 5; // the whole query phrase appears verbatim in a body
    private static final int DEFAULT_LIMIT = 5;
    private static final int MAX_LIMIT = 20;
    private static final int FALLBACK_LIMIT = 3;

    // Small bilingual EN/BM function-word list dropped before scoring.
    private static final String[] STOP_WORDS = {
        "a", "an", "and", "are", "as", "at", "be", "by", "can", "do", "does", "for", "from",
        "has", "have", "how", "in", "is", "it", "its", "me", "my", "no", "not", "of", "on",
        "or", "so", "that", "the", "this", "to", "was", "we", "were", "what", "when", "where",
        "which", "who", "why", "will", "with", "you", "your", "ada", "akan", "anda", "atau",
        "bagaimana", "boleh", "dan", "dari", "di", "dia", "ini", "itu", "juga", "ke", "kita",
        "mereka", "pada", "saya", "tak", "tidak", "untuk", "yang"};

    private final String knowledgeDir;
    private KnowledgeChunk[] chunks = new KnowledgeChunk[16];
    private int count;
    private String lastLoadError;

    public KnowledgeRagService() {
        String env = System.getenv("FOP_KNOWLEDGE_DIR");
        this.knowledgeDir = env != null && !env.trim().isEmpty() ? env.trim() : "knowledge";
        loadFromDirectory(this.knowledgeDir);
    }

    public int getChunkCount() {
        return count;
    }
    public String getLastLoadError() {
        return lastLoadError;
    }
    public void reload() {
        loadFromDirectory(knowledgeDir);
    }

    // ------------------------------------------------------------------ load

    private void loadFromDirectory(String dirPath) {
        chunks = new KnowledgeChunk[16];
        count = 0;
        lastLoadError = null;
        File[] files = new File(dirPath).listFiles();
        if (files == null) {
            // Unreadable directory: degrade to empty results, never throw.
            lastLoadError = "Knowledge directory not readable: " + dirPath;
            return;
        }
        File[] markdown = new File[8];
        int mdCount = 0;
        for (int i = 0; i < files.length; i++) {
            if (files[i].isFile() && files[i].getName().endsWith(".md")) {
                if (mdCount == markdown.length)
                    markdown = growFiles(markdown, mdCount);
                markdown[mdCount++] = files[i];
            }
        }
        // Manual insertion sort on filename: deterministic file order, not OS order.
        for (int i = 1; i < mdCount; i++) {
            File key = markdown[i];
            int j = i - 1;
            while (j >= 0 && markdown[j].getName().compareTo(key.getName()) > 0) {
                markdown[j + 1] = markdown[j];
                j--;
            }
            markdown[j + 1] = key;
        }
        for (int f = 0; f < mdCount; f++) loadFile(markdown[f]);
    }

    private static File[] growFiles(File[] current, int used) {
        File[] grown = new File[current.length == 0 ? 4 : current.length * 2];
        for (int i = 0; i < used; i++) grown[i] = current[i];
        return grown;
    }

    private void loadFile(File file) {
        String filename = file.getName();
        String source = stemOf(filename), title = filename, url = "", updatedDate = "";
        String section = "Overview";
        boolean firstLine = true;
        StringBuilder body = new StringBuilder(512);
        try (BufferedReader reader = new BufferedReader(
                 new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (firstLine) {
                    // Line 1 is the SOURCE|TITLE|URL|UPDATED_DATE citation header.
                    firstLine = false;
                    String[] cols = line.split("\\|", -1); // 2-arg split keeps empty columns
                    if (cols.length >= 1 && !cols[0].trim().isEmpty())
                        source = cols[0].trim();
                    if (cols.length >= 2 && !cols[1].trim().isEmpty())
                        title = cols[1].trim();
                    if (cols.length >= 3)
                        url = cols[2].trim();
                    if (cols.length >= 4)
                        updatedDate = cols[3].trim();
                    continue;
                }
                if (line.startsWith("# "))
                    continue; // document title heading, not a section
                if (line.startsWith("## ") || line.startsWith("### ")) {
                    addChunk(filename, source, title, url, updatedDate, section, body.toString());
                    section = stripHeading(line);
                    body.setLength(0);
                    continue;
                }
                body.append(line).append('\n');
            }
        } catch (IOException ex) {
            lastLoadError = "Failed reading " + filename + ": " + ex.getMessage();
            return;
        }
        addChunk(filename, source, title, url, updatedDate, section, body.toString());
    }

    private void addChunk(String filename, String source, String title, String url, String updatedDate,
        String section, String rawBody) {
        String body = rawBody.trim();
        if (body.isEmpty())
            return; // skip heading-only/empty sections
        if (count == chunks.length) {
            KnowledgeChunk[] grown = new KnowledgeChunk[chunks.length == 0 ? 4 : chunks.length * 2];
            for (int i = 0; i < count; i++) grown[i] = chunks[i];
            chunks = grown;
        }
        chunks[count++] = new KnowledgeChunk(filename, source, title, url, updatedDate, section, body,
            tokenize(section), tokenize(extractKeywords(body)), tokenize(body), tokenize(source));
    }

    private static String extractKeywords(String body) {
        String marker = "*Keywords:*";
        int idx = body.indexOf(marker);
        if (idx < 0)
            return "";
        int start = idx + marker.length();
        int end = body.indexOf('\n', start);
        return body.substring(start, end < 0 ? body.length() : end);
    }

    private static String stripHeading(String line) {
        int i = 0;
        while (i < line.length() && line.charAt(i) == '#') i++;
        return line.substring(i).trim();
    }

    private static String stemOf(String filename) {
        return filename.toLowerCase(Locale.ROOT).endsWith(".md")
            ? filename.substring(0, filename.length() - 3)
            : filename;
    }

    // ---------------------------------------------------------- token & score

    /**
     * Lowercases and splits text into alphanumeric tokens of length >= 2,
     * dropping stop words. Queries, headings, keyword lines and bodies all pass
     * through this one method, so a term splits identically on both sides and
     * still matches (e.g. "i-Saraan" -> "saraan", "50/30/20" -> "50","30","20").
     */
    private static String[] tokenize(String text) {
        if (text == null || text.isEmpty())
            return new String[0];
        String[] raw = text.toLowerCase(Locale.ROOT).split("[^a-z0-9]+");
        String[] staged = new String[raw.length];
        int n = 0;
        for (int i = 0; i < raw.length; i++) {
            if (raw[i].length() >= 2 && !isStopWord(raw[i]))
                staged[n++] = raw[i];
        }
        String[] exact = new String[n];
        for (int i = 0; i < n; i++) exact[i] = staged[i]; // exact-size array
        return exact;
    }

    private static boolean isStopWord(String token) {
        for (int i = 0; i < STOP_WORDS.length; i++)
            if (STOP_WORDS[i].equals(token))
                return true;
        return false;
    }

    private static boolean contains(String[] haystack, String needle) {
        for (int i = 0; i < haystack.length; i++)
            if (haystack[i].equals(needle))
                return true;
        return false;
    }

    private static String[] distinct(String[] tokens) {
        String[] staged = new String[tokens.length];
        int n = 0;
        for (int i = 0; i < tokens.length; i++) {
            boolean seen = false;
            for (int j = 0; j < n; j++)
                if (staged[j].equals(tokens[i])) {
                    seen = true;
                    break;
                }
            if (!seen)
                staged[n++] = tokens[i];
        }
        String[] exact = new String[n];
        for (int i = 0; i < n; i++) exact[i] = staged[i];
        return exact;
    }

    // Integer weighted overlap: each distinct query token scores once per field
    // it hits; a verbatim whole-phrase hit adds a flat bonus. No floating point.
    private static int scoreChunk(KnowledgeChunk chunk, String[] queryTokens, String lowerQuery) {
        int score = 0;
        for (int i = 0; i < queryTokens.length; i++) {
            String token = queryTokens[i];
            if (contains(chunk.headingTokens, token))
                score += W_HEADING;
            if (contains(chunk.keywordTokens, token))
                score += W_KEYWORDS;
            if (contains(chunk.bodyTokens, token))
                score += W_BODY;
            if (contains(chunk.sourceTokens, token))
                score += W_SOURCE;
        }
        if (queryTokens.length >= 2 && !lowerQuery.isEmpty()
            && chunk.body.toLowerCase(Locale.ROOT).contains(lowerQuery)) {
            score += BONUS_PHRASE;
        }
        return score;
    }

    private RankedHit[] rank(String query, int limit, String sourceFilter) {
        String safeQuery = query == null ? "" : query;
        String[] queryTokens = distinct(tokenize(safeQuery));
        String lowerQuery = safeQuery.toLowerCase(Locale.ROOT).trim();
        String filter = sourceFilter == null ? "" : sourceFilter.trim();
        RankedHit[] hits = new RankedHit[16];
        int hitCount = 0;
        for (int i = 0; i < count; i++) {
            KnowledgeChunk chunk = chunks[i];
            if (!filter.isEmpty() && !chunk.source.equalsIgnoreCase(filter))
                continue;
            int score = scoreChunk(chunk, queryTokens, lowerQuery);
            if (score > 0) {
                if (hitCount == hits.length) {
                    RankedHit[] grown = new RankedHit[hits.length == 0 ? 4 : hits.length * 2];
                    for (int j = 0; j < hitCount; j++) grown[j] = hits[j];
                    hits = grown;
                }
                hits[hitCount++] = new RankedHit(chunk, score);
            }
        }
        // Manual stable insertion sort, descending; the strict "<" keeps equal
        // scores in corpus order, so identical queries always rank identically.
        for (int i = 1; i < hitCount; i++) {
            RankedHit key = hits[i];
            int j = i - 1;
            while (j >= 0 && hits[j].score < key.score) {
                hits[j + 1] = hits[j];
                j--;
            }
            hits[j + 1] = key;
        }
        int keep = hitCount < limit ? hitCount : limit;
        RankedHit[] result = new RankedHit[keep];
        for (int i = 0; i < keep; i++) result[i] = hits[i];
        return result;
    }

    // ----------------------------------------------------------- public API

    public String searchKnowledge(String query, int limit) {
        return searchKnowledge(query, limit, null);
    }

    public String searchKnowledge(String query, int limit, String sourceFilter) {
        int normalizedLimit = limit <= 0 ? DEFAULT_LIMIT : (limit > MAX_LIMIT ? MAX_LIMIT : limit);
        String safeQuery = query == null ? "" : query;
        RankedHit[] hits = rank(safeQuery, normalizedLimit, sourceFilter);
        StringBuilder sb = new StringBuilder(1024);
        sb.append('{');
        pair(sb, "query", safeQuery);
        sb.append(',');
        sb.append("\"limit\":").append(normalizedLimit).append(',');
        pair(sb, "sourceFilter", sourceFilter == null ? "" : sourceFilter);
        sb.append(',');
        sb.append("\"corpusChunks\":").append(count).append(',');
        sb.append("\"matched\":").append(hits.length).append(',');
        sb.append("\"results\":[");
        for (int i = 0; i < hits.length; i++) {
            if (i > 0)
                sb.append(',');
            appendResult(sb, hits[i]);
        }
        sb.append("],\"citations\":[");
        for (int i = 0; i < hits.length; i++) {
            if (i > 0)
                sb.append(',');
            sb.append(Json.quote(citation(hits[i].chunk)));
        }
        sb.append("],\"citationCount\":").append(hits.length).append('}');
        return sb.toString();
    }

    public String getDocument(String filename, String section) {
        String name = filename == null ? "" : filename.trim();
        if (name.isEmpty() || !isSafeFilename(name))
            return notFound(name);
        if (!name.toLowerCase(Locale.ROOT).endsWith(".md"))
            name = name + ".md";
        KnowledgeChunk[] fileChunks = new KnowledgeChunk[8];
        int fileChunkCount = 0;
        for (int i = 0; i < count; i++) {
            if (!chunks[i].filename.equalsIgnoreCase(name))
                continue;
            if (fileChunkCount == fileChunks.length) {
                KnowledgeChunk[] grown = new KnowledgeChunk[fileChunks.length * 2];
                for (int j = 0; j < fileChunkCount; j++) grown[j] = fileChunks[j];
                fileChunks = grown;
            }
            fileChunks[fileChunkCount++] = chunks[i];
        }
        if (fileChunkCount == 0)
            return notFound(name);
        String requested = section == null ? "" : section.trim();
        if (requested.isEmpty())
            return documentJson(name, fileChunks, fileChunkCount, null, null);
        KnowledgeChunk match = findSection(fileChunks, fileChunkCount, requested);
        return match != null
            ? documentJson(name, fileChunks, fileChunkCount, match, requested)
            : sectionNotFound(name, fileChunks, fileChunkCount, requested);
    }

    public String getFallbackAnswer(String prompt) {
        RankedHit[] hits = rank(prompt, FALLBACK_LIMIT, null);
        if (hits.length == 0) {
            return "No matching documents were found in knowledge/*.md for your question. "
                + "The offline knowledge base covers BNM scam response (NSRC 997), DuitNow/FPX/e-wallets, "
                + "EPF/KWSP i-Saraan and PTPTN repayment, LHDN tax reliefs, PIDM RM 250,000 deposit insurance "
                + "and ASNB, and Malaysian student budgeting (50/30/20).";
        }
        StringBuilder sb = new StringBuilder(512);
        sb.append("Here is what the local knowledge base says:\n");
        for (int i = 0; i < hits.length; i++) {
            KnowledgeChunk c = hits[i].chunk;
            sb.append("\n[").append(c.source).append("] ").append(c.title).append(" — Section: ").append(c.section).append('\n');
            sb.append(snippet(c.body, 300)).append('\n').append("Source: ").append(c.url);
            if (!c.updatedDate.isEmpty())
                sb.append(" (updated ").append(c.updatedDate).append(')');
            sb.append('\n');
        }
        sb.append("\n(Deterministic offline answer — keyword retrieval over knowledge/*.md)");
        return sb.toString();
    }

    public String[] getFallbackCitations(String prompt) {
        RankedHit[] hits = rank(prompt, FALLBACK_LIMIT, null);
        String[] citations = new String[hits.length];
        for (int i = 0; i < hits.length; i++) citations[i] = citation(hits[i].chunk);
        return citations;
    }

    // ------------------------------------------------------- JSON assembly

    private static void pair(StringBuilder sb, String key, String value) {
        sb.append(Json.quote(key)).append(':').append(Json.quote(value));
    }

    private static void appendResult(StringBuilder sb, RankedHit hit) {
        KnowledgeChunk c = hit.chunk;
        sb.append('{');
        pair(sb, "filename", c.filename);
        sb.append(',');
        pair(sb, "source", c.source);
        sb.append(',');
        pair(sb, "title", c.title);
        sb.append(',');
        pair(sb, "url", c.url);
        sb.append(',');
        pair(sb, "updatedDate", c.updatedDate);
        sb.append(',');
        pair(sb, "section", c.section);
        sb.append(',');
        sb.append("\"score\":").append(hit.score).append(',');
        pair(sb, "snippet", snippet(c.body, 240));
        sb.append('}');
    }

    private String documentJson(String filename, KnowledgeChunk[] fileChunks, int fileChunkCount,
        KnowledgeChunk matched, String requestedSection) {
        KnowledgeChunk head = fileChunks[0];
        StringBuilder sb = new StringBuilder(1024);
        sb.append('{');
        pair(sb, "filename", filename);
        sb.append(',');
        pair(sb, "source", head.source);
        sb.append(',');
        pair(sb, "title", head.title);
        sb.append(',');
        pair(sb, "url", head.url);
        sb.append(',');
        pair(sb, "updatedDate", head.updatedDate);
        sb.append(',');
        sb.append("\"found\":true,\"sectionCount\":").append(fileChunkCount).append(',');
        sb.append("\"corpusChunks\":").append(count).append(',');
        if (matched != null) {
            pair(sb, "requestedSection", requestedSection);
            sb.append(',');
            pair(sb, "body", matched.body);
            sb.append(',');
        }
        sb.append("\"sections\":[");
        for (int i = 0; i < fileChunkCount; i++) {
            if (i > 0)
                sb.append(',');
            sb.append('{');
            pair(sb, "section", fileChunks[i].section);
            sb.append(',');
            pair(sb, "snippet", snippet(fileChunks[i].body, 160));
            sb.append('}');
        }
        sb.append("]}");
        return sb.toString();
    }

    private static KnowledgeChunk findSection(KnowledgeChunk[] fileChunks, int fileChunkCount, String needle) {
        for (int i = 0; i < fileChunkCount; i++) {
            if (fileChunks[i].section.equalsIgnoreCase(needle))
                return fileChunks[i]; // exact first
        }
        String lower = needle.toLowerCase(Locale.ROOT);
        for (int i = 0; i < fileChunkCount; i++) {
            if (fileChunks[i].section.toLowerCase(Locale.ROOT).contains(lower))
                return fileChunks[i];
        }
        return null; // substring fallback exhausted
    }

    private static String notFound(String filename) {
        StringBuilder sb = new StringBuilder(256);
        sb.append('{');
        sb.append("\"error\":\"EntityNotFoundException\",");
        pair(sb, "message", "No knowledge document found for '" + filename + "'");
        sb.append(',');
        pair(sb, "timestamp", Instant.now().toString());
        sb.append(',');
        pair(sb, "filename", filename);
        sb.append(',');
        sb.append("\"found\":false}");
        return sb.toString();
    }

    private static String sectionNotFound(String filename, KnowledgeChunk[] fileChunks, int fileChunkCount,
        String section) {
        StringBuilder sb = new StringBuilder(512);
        sb.append('{');
        sb.append("\"error\":\"EntityNotFoundException\",");
        pair(sb, "message", "Section '" + section + "' not found in " + filename);
        sb.append(',');
        pair(sb, "timestamp", Instant.now().toString());
        sb.append(',');
        pair(sb, "filename", filename);
        sb.append(',');
        pair(sb, "requestedSection", section);
        sb.append(',');
        sb.append("\"found\":false,\"validSections\":[");
        for (int i = 0; i < fileChunkCount; i++) {
            if (i > 0)
                sb.append(',');
            sb.append(Json.quote(fileChunks[i].section));
        }
        sb.append("]}");
        return sb.toString();
    }

    private static String citation(KnowledgeChunk chunk) {
        return chunk.source + "|" + chunk.title + "|" + chunk.url;
    }

    private static String snippet(String body, int maxChars) {
        String flat = body.replace('\n', ' ').replace('\r', ' ').trim();
        return flat.length() > maxChars ? flat.substring(0, maxChars) : flat;
    }

    // Rejects separators, parent-directory hops and control characters so
    // getDocument can only ever resolve a corpus filename, never the filesystem.
    private static boolean isSafeFilename(String filename) {
        if (filename.indexOf('/') >= 0 || filename.indexOf('\\') >= 0 || filename.contains(".."))
            return false;
        for (int i = 0; i < filename.length(); i++)
            if (filename.charAt(i) < 0x20)
                return false;
        return true;
    }

    // ----------------------------------------------------------- record types

    private static final class KnowledgeChunk {
        final String filename, source, title, url, updatedDate, section, body;
        final String[] headingTokens, keywordTokens, bodyTokens, sourceTokens;

        KnowledgeChunk(String filename, String source, String title, String url, String updatedDate,
            String section, String body, String[] headingTokens, String[] keywordTokens, String[] bodyTokens,
            String[] sourceTokens) {
            this.filename = filename;
            this.source = source;
            this.title = title;
            this.url = url;
            this.updatedDate = updatedDate;
            this.section = section;
            this.body = body;
            this.headingTokens = headingTokens;
            this.keywordTokens = keywordTokens;
            this.bodyTokens = bodyTokens;
            this.sourceTokens = sourceTokens;
        }
    }

    private static final class RankedHit {
        final KnowledgeChunk chunk;
        final int score;
        RankedHit(KnowledgeChunk chunk, int score) {
            this.chunk = chunk;
            this.score = score;
        }
    }
}
