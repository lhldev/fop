package my.um.fop.ai;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import my.um.fop.util.Json;

/**
 * Wraps the Pi CLI agent (@earendil-works/pi-coding-agent) configured via
 * pi-config/ (ilmu/ilmu-glm-5.3 + MCP servers + pi-web-access extension) and
 * provides a zero-dependency deterministic Java RAG fallback over
 * knowledge/*.md.
 */
public class PiHarnessService {
    public static final String MODE_LIVE = "Pi Harness + ILMU-GLM-5.3 RAG (Live)";
    public static final String MODE_OFFLINE =
        "Deterministic RAG Fallback (Offline)";

    private static final int MAX_OUTPUT_CHARS = 65536;
    private static final long DEFAULT_TIMEOUT_SECONDS = 90L;

    private final long timeoutSeconds;

    public PiHarnessService() {
        this(DEFAULT_TIMEOUT_SECONDS);
    }

    public PiHarnessService(long timeoutSeconds) {
        this.timeoutSeconds =
            timeoutSeconds > 0 ? timeoutSeconds : DEFAULT_TIMEOUT_SECONDS;
    }

    public static final class AiAdviceResult {
        private final String mode;
        private final String model;
        private final String agentDir;
        private final boolean webAccessEnabled;
        private final String answer;
        private final String[] citations;
        private final int citationCount;
        private final String fallbackReason;

        public AiAdviceResult(String mode, String model, String agentDir,
            boolean webAccessEnabled, String answer,
            String[] citations, int citationCount,
            String fallbackReason) {
            this.mode = mode;
            this.model = model;
            this.agentDir = agentDir;
            this.webAccessEnabled = webAccessEnabled;
            this.answer = answer;
            this.citations = citations;
            this.citationCount = citationCount;
            this.fallbackReason = fallbackReason;
        }

        public String getMode() {
            return mode;
        }

        public String getModel() {
            return model;
        }

        public String getAgentDir() {
            return agentDir;
        }

        public boolean isWebAccessEnabled() {
            return webAccessEnabled;
        }

        public String getAnswer() {
            return answer;
        }

        public String[] getCitations() {
            return citations;
        }

        public int getCitationCount() {
            return citationCount;
        }

        public String getFallbackReason() {
            return fallbackReason;
        }

        public String toJson() {
            StringBuilder sb = new StringBuilder(512);
            sb.append("{");
            sb.append("\"mode\":").append(Json.quote(mode)).append(",");
            sb.append("\"model\":").append(Json.quote(model)).append(",");
            sb.append("\"agentDir\":").append(Json.quote(agentDir)).append(",");
            sb.append("\"webAccessEnabled\":").append(webAccessEnabled).append(",");
            sb.append("\"answer\":").append(Json.quote(answer)).append(",");
            sb.append("\"citations\":")
                .append(Json.toJsonStringArray(citations, citationCount))
                .append(",");
            sb.append("\"fallbackReason\":").append(Json.quote(fallbackReason));
            sb.append("}");
            return sb.toString();
        }
    }

    private static final class KnowledgeChunk {
        final String source;
        final String title;
        final String url;
        final String updatedDate;
        final String heading;
        final String body;
        final int score;

        KnowledgeChunk(String source, String title, String url, String updatedDate,
            String heading, String body, int score) {
            this.source = source;
            this.title = title;
            this.url = url;
            this.updatedDate = updatedDate;
            this.heading = heading;
            this.body = body;
            this.score = score;
        }
    }

    public AiAdviceResult ask(String rawPrompt, String requestedModeOverride) {
        String prompt = rawPrompt == null ? "" : rawPrompt.trim();
        if (prompt.isEmpty()) {
            prompt = "Give a short overview of Malaysian student budgeting rules "
                + "and PIDM protection.";
        }

        String agentDir = resolveSetting("PI_CODING_AGENT_DIR", "pi-config");
        String model = resolveSetting("ILMU_MODEL", "ilmu/ilmu-glm-5.3");
        String configuredMode =
            requestedModeOverride != null && !requestedModeOverride.trim().isEmpty()
            ? requestedModeOverride.trim().toLowerCase(Locale.ROOT)
            : resolveSetting("ILMU_MODE", "auto").toLowerCase(Locale.ROOT);
        String apiKey = resolveSetting("ILMU_API_KEY", "");
        boolean webAccess = isWebAccessConfigured(agentDir);

        if ("offline".equals(configuredMode)) {
            return runDeterministicFallback(prompt, model, agentDir, webAccess,
                "ILMU_MODE=offline");
        }

        if (apiKey.isEmpty() && !"live".equals(configuredMode)) {
            return runDeterministicFallback(prompt, model, agentDir, webAccess,
                "ILMU_API_KEY is not set");
        }

        return runPiProcessOrFallback(prompt, agentDir, model, apiKey, webAccess);
    }

    public ProcessBuilder createPiProcessBuilder(String prompt, String agentDir,
        String model, String apiKey) {
        ProcessBuilder pb =
            new ProcessBuilder("pi", "--print", "--no-session", "--agent-dir",
                agentDir, "--model", model, "--", " " + prompt);
        pb.redirectErrorStream(true);

        if (apiKey != null && !apiKey.isEmpty()) {
            pb.environment().put("ILMU_API_KEY", apiKey);
        }
        pb.environment().put("PI_CODING_AGENT_DIR", agentDir);
        pb.environment().put("ILMU_MODEL", model);
        pb.environment().put("PI_WEB_ACCESS_RETRIEVAL_ONLY", "1");

        // Ensure ~/.pi/agent/bin and ./node_modules/.bin are on PATH for bare-host
        // execution
        String currentPath = pb.environment().get("PATH");
        if (currentPath == null) {
            currentPath = System.getenv("PATH");
        }
        String userHome = System.getProperty("user.home", "");
        String extraPaths = "./node_modules/.bin";
        if (!userHome.isEmpty()) {
            extraPaths =
                extraPaths + File.pathSeparator + userHome + "/.pi/agent/bin";
        }
        if (currentPath == null || currentPath.isEmpty()) {
            pb.environment().put("PATH", extraPaths);
        } else {
            pb.environment().put("PATH",
                extraPaths + File.pathSeparator + currentPath);
        }
        return pb;
    }

    private AiAdviceResult runPiProcessOrFallback(String prompt, String agentDir,
        String model, String apiKey,
        boolean webAccess) {
        Process process = null;
        try {
            ProcessBuilder pb =
                createPiProcessBuilder(prompt, agentDir, model, apiKey);
            process = pb.start();
            process.getOutputStream().close();

            final InputStream inputStream = process.getInputStream();
            final StringBuilder outputBuffer = new StringBuilder(1024);
            Thread readerThread = new Thread(new Runnable() {
                @Override
                public void run() {
                    drainStream(inputStream, outputBuffer);
                }
            }, "pi-stdout-drainer");
            readerThread.setDaemon(true);
            readerThread.start();

            boolean finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                readerThread.join(1000L);
                return runDeterministicFallback(prompt, model, agentDir, webAccess,
                    "Pi process timed out after " + timeoutSeconds + "s");
            }

            readerThread.join(2000L);
            int exitCode = process.exitValue();
            String output = outputBuffer.toString().trim();

            if (exitCode != 0 || output.isEmpty() || isApiErrorOutput(output)) {
                String reason = "Pi exited with code " + exitCode;
                if (isApiErrorOutput(output)) {
                    reason = "Live API error or quota exhausted (" + summarizeFirstLine(output) + ")";
                } else if (output.isEmpty()) {
                    reason = "Pi returned empty output";
                }
                return runDeterministicFallback(prompt, model, agentDir, webAccess,
                    reason);
            }

            KnowledgeChunk[] topChunks = searchKnowledge(prompt, 3);
            String[] citations = new String[topChunks.length];
            int citationCount = 0;
            for (int i = 0; i < topChunks.length; i++) {
                if (topChunks[i] != null) {
                    citations[citationCount] =
                        topChunks[i].source + " | " + topChunks[i].title;
                    citationCount++;
                }
            }

            return new AiAdviceResult(MODE_LIVE, model, agentDir, webAccess, output,
                citations, citationCount, null);
        } catch (IOException ex) {
            return runDeterministicFallback(prompt, model, agentDir, webAccess,
                "Pi CLI unavailable on host: " + ex.getMessage());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            if (process != null) {
                process.destroyForcibly();
            }
            return runDeterministicFallback(prompt, model, agentDir, webAccess,
                "Pi invocation interrupted");
        }
    }

    private static void drainStream(InputStream stream, StringBuilder buffer) {
        try (BufferedReader reader = new BufferedReader(
                 new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            char[] chunk = new char[1024];
            int readCount;
            while ((readCount = reader.read(chunk, 0, chunk.length)) != -1) {
                synchronized (buffer) {
                    int remaining = MAX_OUTPUT_CHARS - buffer.length();
                    if (remaining > 0) {
                        int toAppend = readCount < remaining ? readCount : remaining;
                        buffer.append(chunk, 0, toAppend);
                    }
                }
            }
        } catch (IOException ignored) {
            // Stream closed on process exit or timeout
        }
    }

    private static boolean isApiErrorOutput(String output) {
        String lower = output.toLowerCase(Locale.ROOT);
        return lower.contains("billing.token_quota_exhausted") || lower.contains("status code 429") || lower.contains("status code 402") || lower.contains("http 429") || lower.contains("http 402") || lower.contains("no api key") || lower.contains("incorrect api key") || lower.contains("authentication_error");
    }

    private static String summarizeFirstLine(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        String[] lines = text.split("\\r?\\n", -1);
        String first = lines.length > 0 ? lines[0].trim() : text.trim();
        return first.length() > 120 ? first.substring(0, 120) + "..." : first;
    }

    public AiAdviceResult runDeterministicFallback(String prompt, String model,
        String agentDir,
        boolean webAccess,
        String reason) {
        KnowledgeChunk[] matches = searchKnowledge(prompt, 3);
        String[] citations = new String[matches.length];
        int citationCount = 0;

        StringBuilder answer = new StringBuilder(512);
        answer.append("[Deterministic Malaysian Finance RAG Answer]\n");
        if (matches.length == 0) {
            answer.append("No matching passages found in knowledge corpus. ")
                .append("Apply the 50/30/20 student rule (50% Needs, 30% Wants, "
                    + "20% Savings) and keep emergency savings in PIDM-protected "
                    + "accounts (up to RM 250,000 per depositor per member bank).");
        } else {
            for (int i = 0; i < matches.length; i++) {
                KnowledgeChunk chunk = matches[i];
                if (chunk == null) {
                    continue;
                }
                String citation =
                    chunk.source + " | " + chunk.title + " (" + chunk.url + ")";
                citations[citationCount] = citation;
                citationCount++;

                if (i > 0) {
                    answer.append("\n\n");
                }
                answer.append(i + 1)
                    .append(". [")
                    .append(chunk.source)
                    .append("] ")
                    .append(chunk.heading.isEmpty() ? chunk.title : chunk.heading)
                    .append(":\n")
                    .append(chunk.body);
            }
        }

        return new AiAdviceResult(MODE_OFFLINE, model, agentDir, webAccess,
            answer.toString(), citations, citationCount,
            reason);
    }

    private KnowledgeChunk[] searchKnowledge(String query, int topK) {
        String knowledgeDirPath = resolveSetting("FOP_KNOWLEDGE_DIR", "knowledge");
        File dir = new File(knowledgeDirPath);
        File[] files = dir.listFiles();
        if (files == null || files.length == 0) {
            return new KnowledgeChunk[0];
        }

        // Manual insertion sort on File[] by filename for deterministic ordering
        for (int i = 1; i < files.length; i++) {
            File current = files[i];
            int j = i - 1;
            while (j >= 0 && files[j].getName().compareTo(current.getName()) > 0) {
                files[j + 1] = files[j];
                j--;
            }
            files[j + 1] = current;
        }

        String[] queryTokens = tokenize(query);
        KnowledgeChunk[] chunks = new KnowledgeChunk[8];
        int chunkCount = 0;

        for (int f = 0; f < files.length; f++) {
            File file = files[f];
            if (file == null || !file.isFile() || !file.getName().endsWith(".md")) {
                continue;
            }
            KnowledgeChunk[] fileChunks = parseMarkdownFile(file, queryTokens);
            for (int c = 0; c < fileChunks.length; c++) {
                if (fileChunks[c] == null) {
                    continue;
                }
                if (chunkCount == chunks.length) {
                    KnowledgeChunk[] grown =
                        new KnowledgeChunk[chunks.length == 0 ? 4 : chunks.length * 2];
                    for (int k = 0; k < chunkCount; k++) {
                        grown[k] = chunks[k];
                    }
                    chunks = grown;
                }
                chunks[chunkCount] = fileChunks[c];
                chunkCount++;
            }
        }

        // Manual insertion sort descending by score
        for (int i = 1; i < chunkCount; i++) {
            KnowledgeChunk key = chunks[i];
            int j = i - 1;
            while (j >= 0 && chunks[j].score < key.score) {
                chunks[j + 1] = chunks[j];
                j--;
            }
            chunks[j + 1] = key;
        }

        int resultCount = chunkCount < topK ? chunkCount : topK;
        KnowledgeChunk[] results = new KnowledgeChunk[resultCount];
        int picked = 0;

        // First pass: pick highest-scoring chunk from distinct sources for multi-topic queries
        for (int i = 0; i < chunkCount && picked < resultCount; i++) {
            boolean sourceAlreadyPicked = false;
            for (int p = 0; p < picked; p++) {
                if (results[p].source.equals(chunks[i].source)) {
                    sourceAlreadyPicked = true;
                    break;
                }
            }
            if (!sourceAlreadyPicked) {
                results[picked] = chunks[i];
                picked++;
            }
        }

        // Second pass: fill any remaining slots by score
        for (int i = 0; i < chunkCount && picked < resultCount; i++) {
            boolean alreadyPicked = false;
            for (int p = 0; p < picked; p++) {
                if (results[p] == chunks[i]) {
                    alreadyPicked = true;
                    break;
                }
            }
            if (!alreadyPicked) {
                results[picked] = chunks[i];
                picked++;
            }
        }
        return results;
    }

    private KnowledgeChunk[] parseMarkdownFile(File file, String[] queryTokens) {
        KnowledgeChunk[] chunks = new KnowledgeChunk[4];
        int count = 0;

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                 new FileInputStream(file), StandardCharsets.UTF_8))) {
            String headerLine = reader.readLine();
            if (headerLine == null) {
                return new KnowledgeChunk[0];
            }
            String[] headerCols = headerLine.split("\\|", -1);
            String source =
                headerCols.length > 0 ? headerCols[0].trim() : file.getName();
            String title =
                headerCols.length > 1 ? headerCols[1].trim() : file.getName();
            String url = headerCols.length > 2 ? headerCols[2].trim() : "";
            String updatedDate = headerCols.length > 3 ? headerCols[3].trim() : "";

            String currentHeading = title;
            StringBuilder sectionBody = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("## ") || line.startsWith("# ")) {
                    String trimmed = sectionBody.toString().trim();
                    if (!trimmed.isEmpty()) {
                        if (count == chunks.length) {
                            chunks = growChunks(chunks, count);
                        }
                        chunks[count] = buildScoredChunk(
                            source, title, url, updatedDate, currentHeading, trimmed, queryTokens);
                        count++;
                        sectionBody.setLength(0);
                    }
                    currentHeading = line.replaceFirst("^#+\\s*", "").trim();
                } else {
                    if (sectionBody.length() > 0) {
                        sectionBody.append('\n');
                    }
                    sectionBody.append(line);
                }
            }
            String remaining = sectionBody.toString().trim();
            if (!remaining.isEmpty()) {
                if (count == chunks.length) {
                    chunks = growChunks(chunks, count);
                }
                chunks[count] =
                    buildScoredChunk(source, title, url, updatedDate, currentHeading,
                        remaining, queryTokens);
                count++;
            }
        } catch (IOException ignored) {
            return new KnowledgeChunk[0];
        }

        KnowledgeChunk[] exact = new KnowledgeChunk[count];
        for (int i = 0; i < count; i++) {
            exact[i] = chunks[i];
        }
        return exact;
    }

    private KnowledgeChunk[] growChunks(KnowledgeChunk[] current, int count) {
        KnowledgeChunk[] grown =
            new KnowledgeChunk[current.length == 0 ? 4 : current.length * 2];
        for (int i = 0; i < count; i++) {
            grown[i] = current[i];
        }
        return grown;
    }

    private KnowledgeChunk buildScoredChunk(String source, String title,
        String url, String updatedDate,
        String heading, String body,
        String[] queryTokens) {
        String sourceLower = source.toLowerCase(Locale.ROOT);
        String haystack = (source + " " + title + " " + heading + " " + body)
                              .toLowerCase(Locale.ROOT);
        String headingLower =
            (source + " " + title + " " + heading).toLowerCase(Locale.ROOT);
        int score = 1;
        for (int i = 0; i < queryTokens.length; i++) {
            String token = queryTokens[i];
            if (token == null || token.length() < 2) {
                continue;
            }
            if (sourceLower.contains(token)) {
                score += 10;
            }
            if (headingLower.contains(token)) {
                score += 5;
            }
            if (haystack.contains(token)) {
                score += 3;
            }
        }
        String excerpt =
            body.length() > 420 ? body.substring(0, 420).trim() + "..." : body;
        return new KnowledgeChunk(source, title, url, updatedDate, heading, excerpt,
            score);
    }

    private static String[] tokenize(String text) {
        if (text == null || text.isEmpty()) {
            return new String[0];
        }
        String cleaned =
            text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim();
        if (cleaned.isEmpty()) {
            return new String[0];
        }
        String[] raw = cleaned.split("\\s+", -1);
        String[] tokens = new String[raw.length];
        int count = 0;
        for (int i = 0; i < raw.length; i++) {
            String tok = raw[i];
            if (tok.length() >= 2 && !isStopWord(tok)) {
                tokens[count] = tok;
                count++;
            }
        }
        String[] exact = new String[count];
        for (int i = 0; i < count; i++) {
            exact[i] = tokens[i];
        }
        return exact;
    }

    private static boolean isStopWord(String word) {
        return "the".equals(word) || "and".equals(word) || "for".equals(word) || "with".equals(word) || "how".equals(word) || "what".equals(word) || "can".equals(word) || "are".equals(word) || "from".equals(word) || "that".equals(word) || "this".equals(word);
    }

    public static boolean isWebAccessConfigured(String agentDir) {
        File settingsFile = new File(agentDir, "settings.json");
        if (!settingsFile.isFile()) {
            return false;
        }
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                 new FileInputStream(settingsFile), StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line).append('\n');
            }
            return sb.toString().contains("pi-web-access");
        } catch (IOException ex) {
            return false;
        }
    }

    public static String resolveSetting(String key, String defaultValue) {
        String envVal = System.getenv(key);
        if (envVal != null && !envVal.trim().isEmpty()) {
            return envVal.trim();
        }
        String propVal = System.getProperty(key);
        if (propVal != null && !propVal.trim().isEmpty()) {
            return propVal.trim();
        }
        String dotEnvVal = readDotEnvValue(key);
        if (dotEnvVal != null && !dotEnvVal.trim().isEmpty()) {
            return dotEnvVal.trim();
        }
        return defaultValue;
    }

    private static String readDotEnvValue(String targetKey) {
        File dotEnv = new File(".env");
        if (!dotEnv.isFile()) {
            return null;
        }
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                 new FileInputStream(dotEnv), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                    continue;
                }
                int eq = trimmed.indexOf('=');
                if (eq <= 0) {
                    continue;
                }
                String k = trimmed.substring(0, eq).trim();
                if (k.equals(targetKey)) {
                    String v = trimmed.substring(eq + 1).trim();
                    if (v.length() >= 2 && ((v.startsWith("\"") && v.endsWith("\"")) || (v.startsWith("'") && v.endsWith("'")))) {
                        v = v.substring(1, v.length() - 1);
                    }
                    return v;
                }
            }
        } catch (IOException ignored) {
            return null;
        }
        return null;
    }
}
