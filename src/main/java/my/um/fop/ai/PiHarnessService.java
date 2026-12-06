package my.um.fop.ai;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import my.um.fop.service.KnowledgeRagService;
import my.um.fop.service.AnalyticsService;
import my.um.fop.util.Json;

/**
 * Wraps the Pi CLI agent (@earendil-works/pi-coding-agent) configured via pi-config/
 * (ilmu/ilmu-glm-5.3 + MCP servers + pi-web-access extension) and delegates offline
 * RAG fallback to KnowledgeRagService.
 */
public class PiHarnessService {
    public static final String MODE_LIVE = "Pi Harness + ILMU-GLM-5.3 RAG (Live)";
    public static final String MODE_OFFLINE = "Deterministic RAG Fallback (Offline)";

    private static final int MAX_OUTPUT_CHARS = 262144;
    private static final int MAX_TOOL_RESULT_CHARS = 1500;
    private static final int MAX_HISTORY_CHARS = 12000;
    private static final int MAX_TURN_CHARS = 2000;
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

    public static final class ToolAction {
        private final String toolCallId;
        private final String tool;
        private String args;
        private String result;
        private boolean isError;
        private long durationMs;
        private final long startedAt = System.nanoTime();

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
        private final String fallbackReason;
        private final ToolAction[] toolActions;
        private final int toolActionCount;

        public AiChatResult(String mode, String model, String agentDir, boolean webAccessEnabled, String answer,
            String[] citations, int citationCount, String fallbackReason) {
            this(mode, model, agentDir, webAccessEnabled, answer, citations, citationCount, fallbackReason,
                new ToolAction[0], 0);
        }

        public AiChatResult(String mode, String model, String agentDir, boolean webAccessEnabled, String answer,
            String[] citations, int citationCount, String fallbackReason, ToolAction[] toolActions,
            int toolActionCount) {
            this.mode = mode;
            this.model = model;
            this.agentDir = agentDir;
            this.webAccessEnabled = webAccessEnabled;
            this.answer = answer;
            this.citations = citations;
            this.citationCount = citationCount;
            this.fallbackReason = fallbackReason;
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

        public String getFallbackReason() {
            return fallbackReason;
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
            sb.append("\"fallbackReason\":").append(Json.quote(fallbackReason));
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
        return chatInternal(rawPrompt, null, 0, null, null);
    }

    public AiChatResult chat(String rawPrompt, ChatTurn[] history, int historyCount) {
        return chatInternal(rawPrompt, history, historyCount, null, null);
    }

    public AiChatResult chat(String rawPrompt, ChatTurn[] history, int historyCount,
        AnalyticsService.BudgetSnapshot budget) {
        return chatInternal(rawPrompt, history, historyCount, budget, null);
    }

    public AiChatResult chatStream(String rawPrompt, StreamListener listener) {
        return chatInternal(rawPrompt, null, 0, null, listener);
    }

    public AiChatResult chatStream(String rawPrompt, ChatTurn[] history, int historyCount, StreamListener listener) {
        return chatInternal(rawPrompt, history, historyCount, null, listener);
    }

    public AiChatResult chatStream(String rawPrompt, ChatTurn[] history, int historyCount,
        AnalyticsService.BudgetSnapshot budget, StreamListener listener) {
        return chatInternal(rawPrompt, history, historyCount, budget, listener);
    }

    private AiChatResult chatInternal(String rawPrompt, ChatTurn[] history, int historyCount,
        AnalyticsService.BudgetSnapshot budget, StreamListener listener) {
        String prompt = rawPrompt == null ? "" : rawPrompt.trim();
        if (prompt.isEmpty()) {
            prompt = "Give a short overview of Malaysian student budgeting rules and PIDM protection.";
        }

        String agentDir = resolveSetting("PI_CODING_AGENT_DIR", "pi-config");
        String model = resolveSetting("ILMU_MODEL", "ilmu/ilmu-glm-5.3");
        String apiKey = apiKeyOverride != null ? apiKeyOverride.trim() : resolveSetting("ILMU_API_KEY", "");
        boolean webAccess = isWebAccessConfigured(agentDir);

        if (apiKey.isEmpty()) {
            AiChatResult fallback = budget == null
                ? runDeterministicFallback(prompt, model, agentDir, webAccess, "ILMU_API_KEY is not set")
                : budgetFallback(prompt, budget, model, agentDir, webAccess, "ILMU_API_KEY is not set");
            emitDone(listener, fallback);
            return fallback;
        }

        String contextualPrompt = buildContextualPrompt(prompt, history, historyCount);
        if (budget != null) contextualPrompt += "\n\n" + budget.promptContext();
        emitEvent(listener, "mode",
            "{\"mode\":" + Json.quote(MODE_LIVE) + ",\"model\":" + Json.quote(model) + ",\"agentDir\":"
                + Json.quote(agentDir) + ",\"webAccessEnabled\":" + webAccess + "}");
        AiChatResult result =
            runPiProcessOrFallback(prompt, contextualPrompt, agentDir, model, apiKey, webAccess, budget, listener);
        emitDone(listener, result);
        return result;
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
        if (listener != null && result != null) {
            listener.onEvent("done", result.toJson());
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

    private AiChatResult runPiProcessOrFallback(String fallbackPrompt, String contextualPrompt, String agentDir,
        String model, String apiKey, boolean webAccess, AnalyticsService.BudgetSnapshot budget, StreamListener listener) {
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
                String reason = "Pi process timed out after " + timeoutSeconds + "s";
                return budget == null ? runDeterministicFallback(fallbackPrompt, model, agentDir, webAccess, reason)
                    : budgetFallback(fallbackPrompt, budget, model, agentDir, webAccess, reason);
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
                String reason = "Pi exited with code " + exitCode;
                if (isApiErrorOutput(combinedErr)) {
                    reason = "Live API error or quota exhausted (" + summarizeFirstLine(combinedErr) + ")";
                } else if (isApiErrorOutput(finalAnswer)) {
                    reason = "Live API error or quota exhausted (" + summarizeFirstLine(finalAnswer) + ")";
                } else if (finalAnswer.isEmpty()) {
                    reason = combinedErr.isEmpty() ? "Pi returned empty output" : summarizeFirstLine(combinedErr);
                }
                return budget == null ? runDeterministicFallback(fallbackPrompt, model, agentDir, webAccess, reason)
                    : budgetFallback(fallbackPrompt, budget, model, agentDir, webAccess, reason);
            }

            return new AiChatResult(MODE_LIVE, model, agentDir, webAccess, finalAnswer,
                parsed.citations, parsed.citationCount, null,
                parsed.toolActions, parsed.toolActionCount);
        } catch (IOException ex) {
            String reason = "Pi CLI unavailable on host: " + ex.getMessage();
            return budget == null ? runDeterministicFallback(fallbackPrompt, model, agentDir, webAccess, reason)
                : budgetFallback(fallbackPrompt, budget, model, agentDir, webAccess, reason);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            if (process != null) {
                process.destroyForcibly();
            }
            String reason = "Pi invocation interrupted";
            return budget == null ? runDeterministicFallback(fallbackPrompt, model, agentDir, webAccess, reason)
                : budgetFallback(fallbackPrompt, budget, model, agentDir, webAccess, reason);
        }
    }

    public static final class ParsedJsonStream {
        public final String answer;
        public final String errorMessage;
        public final boolean sawJsonEvent;
        public final ToolAction[] toolActions;
        public final int toolActionCount;
        public final String[] citations;
        public final int citationCount;

        public ParsedJsonStream(String answer, String errorMessage, boolean sawJsonEvent, ToolAction[] toolActions,
            int toolActionCount, String[] citations, int citationCount) {
            this.answer = answer;
            this.errorMessage = errorMessage;
            this.sawJsonEvent = sawJsonEvent;
            this.toolActions = toolActions;
            this.toolActionCount = toolActionCount;
            this.citations = citations;
            this.citationCount = citationCount;
        }
    }

    public static final class StreamJsonAccumulator {
        private final StreamListener listener;
        private ToolAction[] actions = new ToolAction[4];
        private int actionCount = 0;
        private String[] citations = new String[4];
        private int citationCount;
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
                target.durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - target.startedAt);
                if (durationStr != null && !durationStr.isEmpty()) {
                    try {
                        target.durationMs = Long.parseLong(durationStr);
                    } catch (NumberFormatException ignored) { /* Keep the measured duration. */ }
                }
                target.result = extractToolResultText(resultRaw);
                String normalizedTool = target.tool.replace('-', '_');
                if (!target.isError && normalizedTool.startsWith("mcp__malaysian_finance_rag__")) {
                    collectCitations(normalizedTool, resultRaw);
                }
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
            return new ParsedJsonStream(finalAnswer, errorMessage, sawJsonEvent, actions, actionCount,
                citations, citationCount);
        }

        private void collectCitations(String tool, String result) {
            if (result == null) return;
            // Read each full MCP text block before the activity preview is truncated.
            String[] blocks = Json.splitJsonArray(Json.extractTopLevelRawValue(result, "content"));
            for (String block : blocks) {
                if ("text".equals(Json.extractTopLevelString(block, "type"))) {
                    String payload = Json.extractTopLevelString(block, "text");
                    if (tool.endsWith("__search_knowledge")) {
                        for (String hit : Json.splitJsonArray(Json.extractTopLevelRawValue(payload, "results"))) {
                            addCitation(hit);
                        }
                    } else if (tool.endsWith("__get_document")
                        && "true".equals(Json.extractTopLevelString(payload, "found"))) {
                        addCitation(payload);
                    }
                }
            }
        }

        private void addCitation(String document) {
            String source = Json.extractTopLevelString(document, "source");
            String title = Json.extractTopLevelString(document, "title");
            String url = Json.extractTopLevelString(document, "url");
            if (source == null || title == null || url == null) return;
            String citation = source + "|" + title + "|" + url;
            for (int i = 0; i < citationCount; i++) {
                if (citations[i].equals(citation)) return;
            }
            if (citationCount == citations.length) {
                String[] grown = new String[citations.length * 2];
                for (int i = 0; i < citationCount; i++) grown[i] = citations[i];
                citations = grown;
            }
            citations[citationCount++] = citation;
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

    public AiChatResult runDeterministicFallback(
        String prompt, String model, String agentDir, boolean webAccess, String reason) {
        String answer = knowledgeRagService.getFallbackAnswer(prompt);
        String[] citations = knowledgeRagService.getFallbackCitations(prompt);
        return new AiChatResult(MODE_OFFLINE, model, agentDir, webAccess, answer, citations, citations.length, reason);
    }

    private AiChatResult budgetFallback(String prompt, AnalyticsService.BudgetSnapshot budget, String model,
        String agentDir, boolean webAccess, String reason) {
        return new AiChatResult(MODE_OFFLINE, model, agentDir, webAccess, budget.offlineAnswer(),
            new String[0], 0, reason);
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
