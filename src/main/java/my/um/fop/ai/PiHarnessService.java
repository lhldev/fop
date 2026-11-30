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
import my.um.fop.service.KnowledgeRagService;
import my.um.fop.util.Json;

/**
 * Wraps the Pi CLI agent (@earendil-works/pi-coding-agent) configured via pi-config/
 * (ilmu/ilmu-glm-5.3 + MCP servers + pi-web-access extension) and delegates offline
 * RAG fallback to KnowledgeRagService.
 */
public class PiHarnessService {
    public static final String MODE_LIVE = "Pi Harness + ILMU-GLM-5.3 RAG (Live)";
    public static final String MODE_OFFLINE = "Deterministic RAG Fallback (Offline)";

    private static final int MAX_OUTPUT_CHARS = 65536;
    private static final long DEFAULT_TIMEOUT_SECONDS = 90L;

    private final long timeoutSeconds;
    private final String apiKeyOverride;
    private final KnowledgeRagService knowledgeRagService;

    public PiHarnessService() {
        this(DEFAULT_TIMEOUT_SECONDS, null, new KnowledgeRagService());
    }

    public PiHarnessService(long timeoutSeconds) {
        this(timeoutSeconds, null, new KnowledgeRagService());
    }

    public PiHarnessService(long timeoutSeconds, String apiKeyOverride) {
        this(timeoutSeconds, apiKeyOverride, new KnowledgeRagService());
    }

    public PiHarnessService(long timeoutSeconds, String apiKeyOverride, KnowledgeRagService knowledgeRagService) {
        this.timeoutSeconds = timeoutSeconds > 0 ? timeoutSeconds : DEFAULT_TIMEOUT_SECONDS;
        this.apiKeyOverride = apiKeyOverride;
        this.knowledgeRagService = knowledgeRagService != null ? knowledgeRagService : new KnowledgeRagService();
    }

    public KnowledgeRagService getKnowledgeRagService() {
        return knowledgeRagService;
    }

    public boolean isApiKeyConfigured() {
        String apiKey = apiKeyOverride != null ? apiKeyOverride.trim() : resolveSetting("ILMU_API_KEY", "");
        return !apiKey.isEmpty();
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

        public AiAdviceResult(String mode, String model, String agentDir, boolean webAccessEnabled, String answer,
            String[] citations, int citationCount, String fallbackReason) {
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
            sb.append("\"citations\":").append(Json.toJsonStringArray(citations, citationCount)).append(",");
            sb.append("\"fallbackReason\":").append(Json.quote(fallbackReason));
            sb.append("}");
            return sb.toString();
        }
    }

    public AiAdviceResult ask(String rawPrompt) {
        String prompt = rawPrompt == null ? "" : rawPrompt.trim();
        if (prompt.isEmpty()) {
            prompt = "Give a short overview of Malaysian student budgeting rules and PIDM protection.";
        }

        String agentDir = resolveSetting("PI_CODING_AGENT_DIR", "pi-config");
        String model = resolveSetting("ILMU_MODEL", "ilmu/ilmu-glm-5.3");
        String apiKey = apiKeyOverride != null ? apiKeyOverride.trim() : resolveSetting("ILMU_API_KEY", "");
        boolean webAccess = isWebAccessConfigured(agentDir);

        if (apiKey.isEmpty()) {
            return runDeterministicFallback(prompt, model, agentDir, webAccess, "ILMU_API_KEY is not set");
        }

        return runPiProcessOrFallback(prompt, agentDir, model, apiKey, webAccess);
    }

    public ProcessBuilder createPiProcessBuilder(String prompt, String agentDir, String model, String apiKey) {
        ProcessBuilder pb = new ProcessBuilder(
            "pi", "--print", "--no-session", "--agent-dir", agentDir, "--model", model, "--", " " + prompt);
        pb.redirectErrorStream(true);

        if (apiKey != null && !apiKey.isEmpty()) {
            pb.environment().put("ILMU_API_KEY", apiKey);
        }
        pb.environment().put("PI_CODING_AGENT_DIR", agentDir);
        pb.environment().put("ILMU_MODEL", model);
        pb.environment().put("PI_WEB_ACCESS_RETRIEVAL_ONLY", "1");

        // Ensure ~/.pi/agent/bin and ./node_modules/.bin are on PATH for bare-host execution
        String currentPath = pb.environment().get("PATH");
        if (currentPath == null) {
            currentPath = System.getenv("PATH");
        }
        String userHome = System.getProperty("user.home", "");
        String extraPaths = "./node_modules/.bin";
        if (!userHome.isEmpty()) {
            extraPaths = extraPaths + File.pathSeparator + userHome + "/.pi/agent/bin";
        }
        if (currentPath == null || currentPath.isEmpty()) {
            pb.environment().put("PATH", extraPaths);
        } else {
            pb.environment().put("PATH", extraPaths + File.pathSeparator + currentPath);
        }
        return pb;
    }

    private AiAdviceResult runPiProcessOrFallback(
        String prompt, String agentDir, String model, String apiKey, boolean webAccess) {
        Process process = null;
        try {
            ProcessBuilder pb = createPiProcessBuilder(prompt, agentDir, model, apiKey);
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
                return runDeterministicFallback(
                    prompt, model, agentDir, webAccess, "Pi process timed out after " + timeoutSeconds + "s");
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
                return runDeterministicFallback(prompt, model, agentDir, webAccess, reason);
            }

            String[] citations = new String[0];
            return new AiAdviceResult(MODE_LIVE, model, agentDir, webAccess, output, citations, 0, null);
        } catch (IOException ex) {
            return runDeterministicFallback(
                prompt, model, agentDir, webAccess, "Pi CLI unavailable on host: " + ex.getMessage());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            if (process != null) {
                process.destroyForcibly();
            }
            return runDeterministicFallback(prompt, model, agentDir, webAccess, "Pi invocation interrupted");
        }
    }

    private static void drainStream(InputStream stream, StringBuilder buffer) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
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
        return lower.contains("billing.token_quota_exhausted") || lower.contains("status code 429")
            || lower.contains("status code 402") || lower.contains("http 429") || lower.contains("http 402")
            || lower.contains("no api key") || lower.contains("incorrect api key")
            || lower.contains("authentication_error");
    }

    private static String summarizeFirstLine(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        String[] lines = text.split("\\r?\\n", -1);
        String first = lines.length > 0 ? lines[0].trim() : text.trim();
        return first.length() > 120 ? first.substring(0, 120) + "..." : first;
    }

    public AiAdviceResult runDeterministicFallback(
        String prompt, String model, String agentDir, boolean webAccess, String reason) {
        String answer = knowledgeRagService.getFallbackAnswer(prompt);
        String[] citations = knowledgeRagService.getFallbackCitations(prompt);
        return new AiAdviceResult(MODE_OFFLINE, model, agentDir, webAccess, answer, citations, citations.length, reason);
    }

    public static boolean isWebAccessConfigured(String agentDir) {
        File settingsFile = new File(agentDir, "settings.json");
        if (!settingsFile.isFile()) {
            return false;
        }
        try (BufferedReader reader = new BufferedReader(
                 new InputStreamReader(new FileInputStream(settingsFile), StandardCharsets.UTF_8))) {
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
        try (BufferedReader reader = new BufferedReader(
                 new InputStreamReader(new FileInputStream(dotEnv), StandardCharsets.UTF_8))) {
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
                    if (v.length() >= 2
                        && ((v.startsWith("\"") && v.endsWith("\"")) || (v.startsWith("'") && v.endsWith("'")))) {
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
