package my.um.fop.ai;

import java.io.BufferedWriter;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import my.um.fop.exception.AIServiceException;
import my.um.fop.service.KnowledgeRagService;
import my.um.fop.util.ConfigService;
import my.um.fop.util.Json;

/**
 * Wraps the Pi CLI agent (@earendil-works/pi-coding-agent) configured via pi-config/
 * (ilmu/ilmu-glm-5.3 + MCP servers + pi-web-access extension). There is NO deterministic
 * offline fallback: a missing/blank ILMU_API_KEY or any Pi process failure (timeout,
 * non-zero exit, API/quota/auth error, empty output, missing CLI) throws
 * {@link my.um.fop.exception.AIServiceException} so callers surface a real error instead
 * of a fabricated answer.
 */
public class PiHarnessService {
    public static final String MODE_LIVE = "Pi Harness + ILMU-GLM-5.3 RAG (Live)";

    private static final int MAX_OUTPUT_CHARS = 262144;
    private static final int MAX_TOOL_RESULT_CHARS = 1500;
    private static final int MAX_HISTORY_CHARS = 12000;
    private static final int MAX_TURN_CHARS = 2000;
    private static final long DEFAULT_TIMEOUT_SECONDS = 150L;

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

    /**
     * Resolves the effective ILMU API key. A non-null constructor override is used verbatim
     * (trimmed); an empty-string override therefore means "explicitly unconfigured" and
     * yields a deterministic HTTP 503 — this is what tests use. {@code null} means "no
     * override": the environment / system property / .env / config.txt chain decides.
     */
    private String resolveApiKey() {
        if (apiKeyOverride != null) {
            return apiKeyOverride.trim();
        }
        return resolveSetting("ILMU_API_KEY", "");
    }

    public boolean isApiKeyConfigured() {
        return !resolveApiKey().isEmpty();
    }

    public static final class ToolAction {
        private final String toolCallId;
        private final String tool;
        private String args;
        private String result;
        private boolean isError;
        private long durationMs;

        public ToolAction(String toolCallId, String tool, String args) {
            this.toolCallId = toolCallId != null ? toolCallId : "";
            this.tool = tool != null ? tool : "unknown_tool";
            this.args = args != null ? args : "{}";
            this.result = "";
            this.isError = false;
            this.durationMs = -1L;
        }

        public String getToolCallId() {
            return toolCallId;
        }

        public String getTool() {
            return tool;
        }

        public String getArgs() {
            return args;
        }

        public String getResult() {
            return result;
        }

        public boolean isError() {
            return isError;
        }

        public long getDurationMs() {
            return durationMs;
        }

        public String toJson() {
            StringBuilder sb = new StringBuilder(256);
            sb.append("{");
            sb.append("\"toolCallId\":").append(Json.quote(toolCallId)).append(",");
            sb.append("\"tool\":").append(Json.quote(tool)).append(",");
            sb.append("\"args\":").append(Json.quote(args)).append(",");
            sb.append("\"result\":").append(Json.quote(result)).append(",");
            sb.append("\"isError\":").append(isError).append(",");
            sb.append("\"durationMs\":").append(durationMs);
            sb.append("}");
            return sb.toString();
        }
    }

    public static final class AiChatResult {
        private final String mode;
        private final String model;
        private final String agentDir;
        private final boolean webAccessEnabled;
        private final String answer;
        private final String[] citations;
        private final int citationCount;
        private final ToolAction[] toolActions;
        private final int toolActionCount;

        public AiChatResult(String mode, String model, String agentDir, boolean webAccessEnabled, String answer,
            String[] citations, int citationCount) {
            this(mode, model, agentDir, webAccessEnabled, answer, citations, citationCount,
                new ToolAction[0], 0);
        }

        public AiChatResult(String mode, String model, String agentDir, boolean webAccessEnabled, String answer,
            String[] citations, int citationCount, ToolAction[] toolActions,
            int toolActionCount) {
            this.mode = mode;
            this.model = model;
            this.agentDir = agentDir;
            this.webAccessEnabled = webAccessEnabled;
            this.answer = answer;
            this.citations = citations;
            this.citationCount = citationCount;
            this.toolActions = toolActions != null ? toolActions : new ToolAction[0];
            this.toolActionCount = toolActionCount;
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

        public ToolAction[] getToolActions() {
            return toolActions;
        }

        public int getToolActionCount() {
            return toolActionCount;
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
            sb.append("\"toolActions\":[");
            int limit = toolActionCount < toolActions.length ? toolActionCount : toolActions.length;
            for (int i = 0; i < limit; i++) {
                if (i > 0) {
                    sb.append(",");
                }
                sb.append(toolActions[i].toJson());
            }
            sb.append("],");
            sb.append("\"fallbackReason\":null");
            sb.append("}");
            return sb.toString();
        }
    }

    public static final class ChatTurn {
        private final String role;
        private final String content;

        public ChatTurn(String role, String content) {
            this.role = role != null ? role.trim() : "user";
            this.content = content != null ? content.trim() : "";
        }

        public String getRole() {
            return role;
        }

        public String getContent() {
            return content;
        }
    }

    public interface StreamListener {
        void onEvent(String eventType, String jsonData);
    }

    public AiChatResult chat(String rawPrompt) {
        return chatInternal(rawPrompt, null, 0, null);
    }

    public AiChatResult chat(String rawPrompt, ChatTurn[] history, int historyCount) {
        return chatInternal(rawPrompt, history, historyCount, null);
    }

    public AiChatResult chatStream(String rawPrompt, StreamListener listener) {
        return chatInternal(rawPrompt, null, 0, listener);
    }

    public AiChatResult chatStream(String rawPrompt, ChatTurn[] history, int historyCount, StreamListener listener) {
        return chatInternal(rawPrompt, history, historyCount, listener);
    }

    private AiChatResult chatInternal(String rawPrompt, ChatTurn[] history, int historyCount, StreamListener listener) {
        String prompt = rawPrompt == null ? "" : rawPrompt.trim();
        if (prompt.isEmpty()) {
            prompt = "Give a short overview of Malaysian student budgeting rules and PIDM protection.";
        }

        String agentDir = resolveSetting("PI_CODING_AGENT_DIR", "pi-config");
        String model = resolveSetting("ILMU_MODEL", "ilmu/ilmu-glm-5.3");
        String apiKey = resolveApiKey();
        boolean webAccess = isWebAccessConfigured(agentDir);

        if (apiKey.isEmpty()) {
            emitDone(listener, null);
            throw new AIServiceException(503, "ILMU_API_KEY is not configured. Set it in the environment, .env, "
                + "or config.txt (KEY=VALUE) — no offline fallback is available.");
        }

        String contextualPrompt = buildContextualPrompt(prompt, history, historyCount);
        emitEvent(listener, "mode",
            "{\"mode\":" + Json.quote(MODE_LIVE) + ",\"model\":" + Json.quote(model) + ",\"agentDir\":"
                + Json.quote(agentDir) + ",\"webAccessEnabled\":" + webAccess + "}");
        AiChatResult result =
            runPiProcess(contextualPrompt, agentDir, model, apiKey, webAccess, listener);
        emitDone(listener, result);
        appendAiLog(model, prompt, result.getAnswer());
        return result;
    }

    /**
     * Appends a single pipe-delimited audit line {@code ISO_TIMESTAMP|MODEL|PROMPT|REPLY}
     * to {@code <FOP_DATA_DIR>/ai_log.txt} (default {@code data/ai_log.txt}) for every
     * successful AI reply shown to a user. Newlines and pipe characters are sanitized so
     * each entry stays on one line; failures never break the chat response path.
     */
    public static synchronized void appendAiLog(String model, String prompt, String reply) {
        String safeModel = sanitizeAiLogField(model);
        String safePrompt = sanitizeAiLogField(prompt);
        String safeReply = sanitizeAiLogField(reply);
        String dataDir = System.getenv("FOP_DATA_DIR");
        if (dataDir == null || dataDir.trim().isEmpty()) {
            dataDir = "data";
        }
        File dir = new File(dataDir);
        if (!dir.exists() && !dir.mkdirs()) {
            return;
        }
        appendAiLogToFile(new File(dir, "ai_log.txt"), model, prompt, reply);
    }

    /** Writes one sanitized pipe-delimited line to the given log file; used by tests. */
    public static synchronized void appendAiLogToFile(File logFile, String model, String prompt, String reply) {
        String safeModel = sanitizeAiLogField(model);
        String safePrompt = sanitizeAiLogField(prompt);
        String safeReply = sanitizeAiLogField(reply);
        String timestamp = LocalDateTime.now(ZoneId.of("Asia/Kuala_Lumpur")).toString();
        try (BufferedWriter writer = new BufferedWriter(
                 new OutputStreamWriter(new FileOutputStream(logFile, true), StandardCharsets.UTF_8))) {
            writer.write(timestamp + "|" + safeModel + "|" + safePrompt + "|" + safeReply);
            writer.newLine();
            writer.flush();
        } catch (IOException ignored) {
            // Logging must never break the chat response path.
        }
    }

    private static String sanitizeAiLogField(String value) {
        String text = value == null ? "" : value;
        text = text.replace("\r", " ").replace("\n", " ").replace("|", "/");
        return text.length() > 2000 ? text.substring(0, 2000) + "..." : text;
    }

    public static String buildContextualPrompt(String currentPrompt, ChatTurn[] history, int historyCount) {
        String prompt = currentPrompt == null ? "" : currentPrompt.trim();
        if (history == null || historyCount <= 0) {
            return prompt;
        }
        int limit = historyCount < history.length ? historyCount : history.length;
        String[] formattedTurns = new String[limit];
        int validCount = 0;
        for (int i = 0; i < limit; i++) {
            ChatTurn turn = history[i];
            if (turn == null || turn.getContent().isEmpty()) {
                continue;
            }
            String roleLabel = "assistant".equalsIgnoreCase(turn.getRole()) ? "Assistant" : "User";
            String content = turn.getContent();
            if (content.length() > MAX_TURN_CHARS) {
                content = content.substring(0, MAX_TURN_CHARS) + "...";
            }
            formattedTurns[validCount++] = roleLabel + ": " + content;
        }
        if (validCount == 0) {
            return prompt;
        }

        int startIdx = validCount;
        int usedChars = 0;
        for (int i = validCount - 1; i >= 0; i--) {
            int nextLen = formattedTurns[i].length() + 1;
            if (usedChars > 0 && usedChars + nextLen > MAX_HISTORY_CHARS) {
                break;
            }
            usedChars += nextLen;
            startIdx = i;
        }

        StringBuilder sb = new StringBuilder(usedChars + prompt.length() + 128);
        sb.append("Previous conversation context:\n");
        for (int i = startIdx; i < validCount; i++) {
            sb.append(formattedTurns[i]).append('\n');
        }
        sb.append("\nCurrent user message:\n").append(prompt);
        return sb.toString();
    }

    private static void emitEvent(StreamListener listener, String eventType, String jsonData) {
        if (listener != null) {
            listener.onEvent(eventType, jsonData);
        }
    }

    private static void emitDone(StreamListener listener, AiChatResult result) {
        if (listener == null) {
            return;
        }
        if (result != null) {
            listener.onEvent("done", result.toJson());
        } else {
            // Failure path (chatInternal throws AIServiceException immediately after):
            // emit a terminal error frame so clients do not hang waiting for a done payload.
            listener.onEvent("done", "{\"error\":\"AIServiceException\"}");
        }
    }

    public ProcessBuilder createPiProcessBuilder(String prompt, String agentDir, String model, String apiKey) {
        String currentDate = LocalDate.now(ZoneId.of("Asia/Kuala_Lumpur")).toString();
        ProcessBuilder pb = new ProcessBuilder(
            resolvePiCommand(), "--print", "--no-session", "--mode", "json", "--agent-dir", agentDir, "--model", model,
            "--no-builtin-tools", "--no-context-files", "--no-skills", "--no-prompt-templates", "--no-themes",
            "--no-approve", "--append-system-prompt",
            "Current date: " + currentDate + " (Asia/Kuala_Lumpur, MYR).", "--", " " + prompt);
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

    /**
     * Resolves the Pi CLI command Java can actually launch. ProcessBuilder on Windows
     * only appends ".exe" when resolving bare names, so npm's extensionless "pi" shim
     * fails with CreateProcess error=2; the "pi.cmd" shim in the same directory works.
     * Searches the augmented PATH (node_modules/.bin, ~/.pi/agent/bin, inherited PATH)
     * and returns an absolute path when found, falling back to "pi" for Unix hosts.
     */
    static String resolvePiCommand() {
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        String path = System.getenv("PATH");
        String userHome = System.getProperty("user.home", "");
        String extraPaths = "./node_modules/.bin";
        if (!userHome.isEmpty()) {
            extraPaths = extraPaths + File.pathSeparator + userHome + "/.pi/agent/bin";
        }
        String fullSearchPath = path == null || path.isEmpty()
            ? extraPaths
            : extraPaths + File.pathSeparator + path;

        String[] segments = fullSearchPath.split(File.pathSeparator);
        for (int i = 0; i < segments.length; i++) {
            String dir = segments[i].trim();
            if (dir.isEmpty()) {
                continue;
            }
            if (windows) {
                String candidate = dir + File.separator + "pi.cmd";
                if (new File(candidate).isFile()) {
                    return candidate;
                }
            } else {
                String candidate = dir + File.separator + "pi";
                if (new File(candidate).canExecute()) {
                    return candidate;
                }
            }
        }
        return windows ? "pi.cmd" : "pi";
    }

    private AiChatResult runPiProcess(String contextualPrompt, String agentDir,
        String model, String apiKey, boolean webAccess, StreamListener listener) {
        Process process = null;
        try {
            ProcessBuilder pb = createPiProcessBuilder(contextualPrompt, agentDir, model, apiKey);
            process = pb.start();
            process.getOutputStream().close();

            final InputStream inputStream = process.getInputStream();
            final InputStream errorStream = process.getErrorStream();
            final StringBuilder outputBuffer = new StringBuilder(2048);
            final StringBuilder errorBuffer = new StringBuilder(512);
            final StreamJsonAccumulator accumulator = new StreamJsonAccumulator(listener);
            Thread readerThread = new Thread(new Runnable() {
                @Override
                public void run() {
                    drainJsonLineStream(inputStream, outputBuffer, accumulator);
                }
            }, "pi-stdout-drainer");
            Thread stderrThread = new Thread(new Runnable() {
                @Override
                public void run() {
                    drainStream(errorStream, errorBuffer);
                }
            }, "pi-stderr-drainer");
            readerThread.setDaemon(true);
            stderrThread.setDaemon(true);
            readerThread.start();
            stderrThread.start();

            boolean finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                readerThread.join(1000L);
                stderrThread.join(1000L);
                throw new AIServiceException(502, "Pi process timed out after " + timeoutSeconds
                    + "s (agentDir=" + agentDir + ", model=" + model + ").");
            }

            readerThread.join(2000L);
            stderrThread.join(2000L);
            int exitCode = process.exitValue();
            String rawStdout = outputBuffer.toString().trim();
            String rawStderr = errorBuffer.toString().trim();

            ParsedJsonStream parsed = accumulator.toParsedResult();
            String finalAnswer = parsed.answer;
            if (finalAnswer.isEmpty() && !parsed.sawJsonEvent) {
                finalAnswer = rawStdout;
            }

            String combinedErr = parsed.errorMessage.isEmpty() ? rawStderr : parsed.errorMessage;
            if (exitCode != 0 || finalAnswer.isEmpty() || isApiErrorOutput(finalAnswer)
                || isApiErrorOutput(combinedErr)) {
                String reason;
                if (isApiErrorOutput(combinedErr)) {
                    reason = "Live API error or quota exhausted (" + summarizeFirstLine(combinedErr) + ")";
                } else if (isApiErrorOutput(finalAnswer)) {
                    reason = "Live API error or quota exhausted (" + summarizeFirstLine(finalAnswer) + ")";
                } else if (finalAnswer.isEmpty() && !combinedErr.isEmpty()) {
                    reason = summarizeFirstLine(combinedErr);
                } else if (finalAnswer.isEmpty()) {
                    reason = "Pi returned empty output";
                } else {
                    reason = summarizeFirstLine(combinedErr.isEmpty() ? finalAnswer : combinedErr);
                }
                throw new AIServiceException(502, "Pi harness failure (exit code " + exitCode
                    + ", agentDir=" + agentDir + ", model=" + model + "): " + reason);
            }

            String[] citations = extractCitationsFromToolActions(parsed.toolActions, parsed.toolActionCount);
            return new AiChatResult(MODE_LIVE, model, agentDir, webAccess, finalAnswer, citations, citations.length,
                parsed.toolActions, parsed.toolActionCount);
        } catch (IOException ex) {
            throw new AIServiceException(502, "Pi CLI unavailable on host (agentDir=" + agentDir
                + ", model=" + model + "): " + ex.getMessage());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            if (process != null) {
                process.destroyForcibly();
            }
            throw new AIServiceException(502, "Pi invocation interrupted.");
        }
    }

    public static String[] extractCitationsFromToolActions(ToolAction[] actions, int actionCount) {
        if (actions == null || actionCount <= 0) {
            return new String[0];
        }
        int limit = actionCount < actions.length ? actionCount : actions.length;
        String[] citations = new String[4];
        int citationCount = 0;
        for (int i = 0; i < limit; i++) {
            ToolAction action = actions[i];
            if (action == null || action.isError || action.result == null || action.result.trim().isEmpty()) {
                continue;
            }
            String tool = action.tool != null ? action.tool.trim() : "";
            String body = action.result.trim();
            if (!body.startsWith("{")) {
                continue;
            }
            if (tool.endsWith("search_knowledge")) {
                String[] found = Json.extractTopLevelStringArray(body, "citations");
                for (int j = 0; j < found.length; j++) {
                    String item = found[j];
                    if (item != null && !item.trim().isEmpty() && !containsString(citations, citationCount, item)) {
                        if (citationCount == citations.length) {
                            citations = growStringArray(citations);
                        }
                        citations[citationCount++] = item;
                    }
                }
            } else if (tool.endsWith("get_document")) {
                String foundFlag = Json.extractTopLevelString(body, "found");
                if (!"true".equalsIgnoreCase(foundFlag)) {
                    continue;
                }
                String source = Json.extractTopLevelString(body, "source");
                String title = Json.extractTopLevelString(body, "title");
                String url = Json.extractTopLevelString(body, "url");
                if ((source != null && !source.trim().isEmpty()) || (title != null && !title.trim().isEmpty())) {
                    String formatted = (source != null ? source.trim() : "")
                        + "|" + (title != null ? title.trim() : "")
                        + "|" + (url != null ? url.trim() : "");
                    if (!containsString(citations, citationCount, formatted)) {
                        if (citationCount == citations.length) {
                            citations = growStringArray(citations);
                        }
                        citations[citationCount++] = formatted;
                    }
                }
            }
        }
        String[] exact = new String[citationCount];
        for (int i = 0; i < citationCount; i++) {
            exact[i] = citations[i];
        }
        return exact;
    }

    private static boolean containsString(String[] items, int count, String candidate) {
        for (int i = 0; i < count; i++) {
            if (candidate.equals(items[i])) {
                return true;
            }
        }
        return false;
    }

    private static String[] growStringArray(String[] items) {
        String[] grown = new String[items.length == 0 ? 4 : items.length * 2];
        for (int i = 0; i < items.length; i++) {
            grown[i] = items[i];
        }
        return grown;
    }

    public static final class ParsedJsonStream {
        public final String answer;
        public final String errorMessage;
        public final boolean sawJsonEvent;
        public final ToolAction[] toolActions;
        public final int toolActionCount;

        public ParsedJsonStream(String answer, String errorMessage, boolean sawJsonEvent, ToolAction[] toolActions,
            int toolActionCount) {
            this.answer = answer;
            this.errorMessage = errorMessage;
            this.sawJsonEvent = sawJsonEvent;
            this.toolActions = toolActions;
            this.toolActionCount = toolActionCount;
        }
    }

    public static final class StreamJsonAccumulator {
        private final StreamListener listener;
        private ToolAction[] actions = new ToolAction[4];
        private int actionCount = 0;
        private final StringBuilder assistantMessages = new StringBuilder();
        private final StringBuilder streamingDeltas = new StringBuilder();
        private String errorMessage = "";
        private boolean sawJsonEvent = false;

        public StreamJsonAccumulator(StreamListener listener) {
            this.listener = listener;
        }

        public void acceptLine(String rawLine) {
            if (rawLine == null) {
                return;
            }
            String line = rawLine;
            if (line.endsWith("\r")) {
                line = line.substring(0, line.length() - 1);
            }
            line = line.trim();
            if (!line.startsWith("{")) {
                return;
            }
            String type = Json.extractTopLevelString(line, "type");
            if (type == null || type.isEmpty()) {
                return;
            }
            sawJsonEvent = true;

            if ("tool_execution_start".equals(type)) {
                String callId = Json.extractTopLevelString(line, "toolCallId");
                String toolName = Json.extractTopLevelString(line, "toolName");
                String argsRaw = Json.extractTopLevelRawValue(line, "args");
                ToolAction action = new ToolAction(callId, toolName, argsRaw);
                appendAction(action);
                emitEvent(listener, "tool_start", action.toJson());
            } else if ("tool_execution_update".equals(type)) {
                String callId = Json.extractTopLevelString(line, "toolCallId");
                String toolName = Json.extractTopLevelString(line, "toolName");
                String partialRaw = Json.extractTopLevelRawValue(line, "partialResult");
                String partialText = extractToolResultText(partialRaw);
                ToolAction target = findOrCreateAction(callId, toolName);
                target.result = partialText;
                emitEvent(listener, "tool_update", target.toJson());
            } else if ("tool_execution_end".equals(type)) {
                String callId = Json.extractTopLevelString(line, "toolCallId");
                String toolName = Json.extractTopLevelString(line, "toolName");
                String resultRaw = Json.extractTopLevelRawValue(line, "result");
                String isErrorStr = Json.extractTopLevelString(line, "isError");
                String durationStr = Json.extractTopLevelString(line, "durationMs");

                ToolAction target = findOrCreateAction(callId, toolName);
                target.isError = "true".equalsIgnoreCase(isErrorStr);
                if (durationStr != null && !durationStr.isEmpty()) {
                    try {
                        target.durationMs = Long.parseLong(durationStr);
                    } catch (NumberFormatException ignored) {
                        target.durationMs = -1L;
                    }
                }
                target.result = extractToolResultText(resultRaw);
                emitEvent(listener, "tool_end", target.toJson());
            } else if ("message_end".equals(type)) {
                String msgObj = Json.extractTopLevelRawValue(line, "message");
                if (msgObj != null) {
                    String role = Json.extractTopLevelString(msgObj, "role");
                    if ("assistant".equals(role)) {
                        String stopReason = Json.extractTopLevelString(msgObj, "stopReason");
                        String msgErr = Json.extractTopLevelString(msgObj, "errorMessage");
                        if (("error".equals(stopReason) || "aborted".equals(stopReason)) && msgErr != null
                            && !msgErr.isEmpty()) {
                            errorMessage = msgErr;
                        }
                        String contentArr = Json.extractTopLevelRawValue(msgObj, "content");
                        String turnText = extractTextFromContentArray(contentArr);
                        if (!turnText.isEmpty()) {
                            if (assistantMessages.length() > 0) {
                                assistantMessages.append("\n\n");
                            }
                            assistantMessages.append(turnText);
                        }
                    }
                }
            } else if ("message_update".equals(type)) {
                String evtObj = Json.extractTopLevelRawValue(line, "assistantMessageEvent");
                if (evtObj != null) {
                    String evtType = Json.extractTopLevelString(evtObj, "type");
                    if ("text_delta".equals(evtType)) {
                        String delta = Json.extractTopLevelString(evtObj, "delta");
                        if (delta != null && !delta.isEmpty()) {
                            streamingDeltas.append(delta);
                            emitEvent(listener, "text_delta", "{\"delta\":" + Json.quote(delta) + "}");
                        }
                    } else if ("thinking_delta".equals(evtType)) {
                        String delta = Json.extractTopLevelString(evtObj, "delta");
                        if (delta != null && !delta.isEmpty()) {
                            emitEvent(listener, "thinking_delta", "{\"delta\":" + Json.quote(delta) + "}");
                        }
                    } else if ("text_end".equals(evtType)) {
                        emitEvent(listener, "text_break", "{}");
                    }
                }
            }
        }

        private void appendAction(ToolAction action) {
            if (actionCount == actions.length) {
                ToolAction[] grown = new ToolAction[actions.length * 2];
                for (int k = 0; k < actionCount; k++) {
                    grown[k] = actions[k];
                }
                actions = grown;
            }
            actions[actionCount++] = action;
        }

        private ToolAction findOrCreateAction(String callId, String toolName) {
            if (callId != null && !callId.isEmpty()) {
                for (int k = 0; k < actionCount; k++) {
                    if (callId.equals(actions[k].toolCallId)) {
                        return actions[k];
                    }
                }
            }
            ToolAction target = new ToolAction(callId, toolName, "{}");
            appendAction(target);
            return target;
        }

        public ParsedJsonStream toParsedResult() {
            String finalAnswer = assistantMessages.toString().trim();
            if (finalAnswer.isEmpty()) {
                finalAnswer = streamingDeltas.toString().trim();
            }
            return new ParsedJsonStream(finalAnswer, errorMessage, sawJsonEvent, actions, actionCount);
        }
    }

    public static ParsedJsonStream parsePiJsonLines(String rawStdout) {
        StreamJsonAccumulator acc = new StreamJsonAccumulator(null);
        if (rawStdout == null || rawStdout.isEmpty()) {
            return acc.toParsedResult();
        }
        String[] lines = rawStdout.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            acc.acceptLine(lines[i]);
        }
        return acc.toParsedResult();
    }

    private static void drainJsonLineStream(
        InputStream stream, StringBuilder buffer, StreamJsonAccumulator accumulator) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            StringBuilder lineBuf = new StringBuilder(256);
            int ch;
            while ((ch = reader.read()) != -1) {
                char c = (char) ch;
                synchronized (buffer) {
                    if (buffer.length() < MAX_OUTPUT_CHARS) {
                        buffer.append(c);
                    }
                }
                if (c == '\n') {
                    accumulator.acceptLine(lineBuf.toString());
                    lineBuf.setLength(0);
                } else {
                    if (lineBuf.length() < MAX_OUTPUT_CHARS) {
                        lineBuf.append(c);
                    }
                }
            }
            if (lineBuf.length() > 0) {
                accumulator.acceptLine(lineBuf.toString());
            }
        } catch (IOException ignored) {
            // Stream closed on process exit or timeout
        }
    }

    private static String extractTextFromContentArray(String contentArr) {
        if (contentArr == null || !contentArr.trim().startsWith("[")) {
            return "";
        }
        String[] blocks = Json.splitJsonArray(contentArr);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < blocks.length; i++) {
            String block = blocks[i];
            String blockType = Json.extractTopLevelString(block, "type");
            if ("text".equals(blockType)) {
                String text = Json.extractTopLevelString(block, "text");
                if (text != null && !text.isEmpty()) {
                    if (sb.length() > 0) {
                        sb.append("\n");
                    }
                    sb.append(text);
                }
            }
        }
        return sb.toString();
    }

    private static String extractToolResultText(String resultRaw) {
        if (resultRaw == null || resultRaw.isEmpty() || "null".equals(resultRaw)) {
            return "";
        }
        String text = "";
        if (resultRaw.trim().startsWith("{")) {
            String contentArr = Json.extractTopLevelRawValue(resultRaw, "content");
            text = extractTextFromContentArray(contentArr);
        }
        if (text.isEmpty()) {
            text = resultRaw;
        }
        if (text.length() > MAX_TOOL_RESULT_CHARS) {
            return text.substring(0, MAX_TOOL_RESULT_CHARS) + "...";
        }
        return text;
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
        return ConfigService.resolveSetting(key, defaultValue);
    }
}
