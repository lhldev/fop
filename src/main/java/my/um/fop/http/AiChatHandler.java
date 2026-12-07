package my.um.fop.http;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import my.um.fop.ai.PiHarnessService;
import my.um.fop.exception.AIServiceException;
import my.um.fop.service.AnalyticsService;
import my.um.fop.service.LedgerService;
import my.um.fop.util.Json;

/**
 * HTTP handler for /api/ai/chat connecting HTTP/JSON requests to PiHarnessService.
 * Optional budgetId/budgetMonth parameters resolve a LedgerService budget snapshot so the
 * Assistant can ground its answer in the current Java ledger figures.
 */
public class AiChatHandler implements HttpHandler {
    private final PiHarnessService harnessService;
    private final LedgerService ledgerService;

    public AiChatHandler(PiHarnessService harnessService) {
        this(harnessService, null);
    }

    public AiChatHandler(PiHarnessService harnessService, LedgerService ledgerService) {
        this.harnessService = harnessService;
        this.ledgerService = ledgerService;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        exchange.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
        exchange.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type");

        String method = exchange.getRequestMethod();
        if ("OPTIONS".equalsIgnoreCase(method)) {
            exchange.sendResponseHeaders(204, -1);
            exchange.getResponseBody().close();
            return;
        }

        if (!"POST".equalsIgnoreCase(method) && !"GET".equalsIgnoreCase(method)) {
            sendJson(exchange, 405, "{\"error\":\"MethodNotAllowed\",\"message\":\"Use POST or GET /api/ai/chat\"}");
            return;
        }

        String rawQuery = exchange.getRequestURI().getRawQuery();
        String prompt = extractQueryParam(rawQuery, "prompt");
        if (prompt == null || prompt.trim().isEmpty()) {
            prompt = extractQueryParam(rawQuery, "query");
        }
        if (prompt == null || prompt.trim().isEmpty()) {
            prompt = extractQueryParam(rawQuery, "message");
        }

        PiHarnessService.ChatTurn[] history = new PiHarnessService.ChatTurn[0];
        int historyCount = 0;
        String budgetId = null;
        String budgetMonth = null;

        if ("POST".equalsIgnoreCase(method)) {
            String body = readRequestBody(exchange);
            budgetId = Json.extractString(body, "budgetId");
            budgetMonth = Json.extractString(body, "budgetMonth");
            String bodyPrompt = Json.extractString(body, "prompt");
            if (bodyPrompt == null || bodyPrompt.trim().isEmpty()) {
                bodyPrompt = Json.extractString(body, "query");
            }
            if (bodyPrompt == null || bodyPrompt.trim().isEmpty()) {
                bodyPrompt = Json.extractString(body, "message");
            }

            String historyRaw = Json.extractTopLevelRawValue(body, "history");
            if (historyRaw == null || historyRaw.trim().isEmpty() || "null".equals(historyRaw.trim())) {
                historyRaw = Json.extractTopLevelRawValue(body, "messages");
            }
            if (historyRaw != null && historyRaw.trim().startsWith("[")) {
                String[] items = Json.splitJsonArray(historyRaw);
                history = new PiHarnessService.ChatTurn[items.length > 0 ? items.length : 1];
                for (int i = 0; i < items.length; i++) {
                    String item = items[i];
                    if (item == null || !item.trim().startsWith("{")) {
                        continue;
                    }
                    String role = Json.extractTopLevelString(item, "role");
                    String content = Json.extractTopLevelString(item, "content");
                    if (content != null && !content.trim().isEmpty()) {
                        if (historyCount == history.length) {
                            PiHarnessService.ChatTurn[] grown = new PiHarnessService.ChatTurn[history.length * 2];
                            for (int k = 0; k < historyCount; k++) {
                                grown[k] = history[k];
                            }
                            history = grown;
                        }
                        history[historyCount++] = new PiHarnessService.ChatTurn(role, content);
                    }
                }
            }

            if (bodyPrompt != null && !bodyPrompt.trim().isEmpty()) {
                prompt = bodyPrompt;
            } else if ((prompt == null || prompt.trim().isEmpty()) && historyCount > 0
                && !"assistant".equalsIgnoreCase(history[historyCount - 1].getRole())) {
                prompt = history[historyCount - 1].getContent();
                history[--historyCount] = null;
            } else if ((prompt == null || prompt.trim().isEmpty()) && !body.trim().isEmpty()
                && !body.trim().startsWith("{")) {
                prompt = body.trim();
            }
        }

        String path = exchange.getRequestURI().getPath();
        AnalyticsService.BudgetSnapshot budget = null;
        if (budgetId != null || budgetMonth != null) {
            if (budgetId == null || budgetMonth == null) {
                sendJson(exchange, 400, error("InvalidRequest", "Both budgetId and budgetMonth are required."));
                return;
            }
            try {
                budget = ledgerService.budgetSnapshot(budgetId, budgetMonth);
            } catch (IllegalArgumentException | DateTimeException ex) {
                sendJson(exchange, 400, error("InvalidRequest", ex.getMessage()));
                return;
            } catch (IOException ex) {
                sendJson(exchange, 500, error("LedgerUnavailable", ex.getMessage()));
                return;
            }
            if (budget == null) {
                sendJson(exchange, 404, error("BudgetUnavailable",
                    "This budget is no longer available for the selected month. Return to Monthly budgets and choose an available budget."));
                return;
            }
        }
        boolean isStream = path != null && path.endsWith("/stream");
        String proposal = null;
        if (budget == null && ledgerService != null) {
            try {
                proposal = ledgerService.suggestBudget(prompt);
            } catch (IOException | my.um.fop.exception.FinanceException ignored) {
                // The Assistant can still answer from the local knowledge base.
            }
        }
        if (proposal != null) {
            respondWithBudgetProposal(exchange, isStream, proposal);
            return;
        }
        if (isStream) {
            handleStream(exchange, prompt, history, historyCount);
            return;
        }

        try {
            PiHarnessService.AiChatResult result = budget == null
                ? harnessService.chat(prompt, history, historyCount)
                : budgetScopedChat(prompt, history, historyCount, budget);
            sendJson(exchange, 200, result.toJson());
        } catch (AIServiceException ex) {
            // No offline fallback: surface the harness failure as a structured error.
            sendJson(exchange, ex.status, error(ex.getClass().getSimpleName(), ex.getMessage()));
        }
    }

    /**
     * Sends the budget snapshot as the answer context. The live harness is still attempted
     * first; when it is unavailable the snapshot's own deterministic figures answer directly,
     * which is a ledger computation (not a RAG fallback), so fail-fast semantics are preserved.
     */
    private PiHarnessService.AiChatResult budgetScopedChat(String prompt, PiHarnessService.ChatTurn[] history, int historyCount,
        AnalyticsService.BudgetSnapshot budget) throws AIServiceException {
        try {
            return harnessService.chat(prompt + "\n\n" + budget.promptContext(), history, historyCount);
        } catch (AIServiceException ex) {
            // Budget-scoped questions answer from the authoritative Java snapshot even when
            // the live harness is unavailable: this is a ledger computation, not a RAG fallback.
            return new PiHarnessService.AiChatResult("Ledger budget figures (offline)", "ledger", "pi-config",
                PiHarnessService.isWebAccessConfigured("pi-config"), budget.offlineAnswer(), new String[0], 0);
        }
    }

    private static void respondWithBudgetProposal(HttpExchange exchange, boolean stream, String proposal) throws IOException {
        String answer = "Review the Java ledger figures and save the budget if the amount fits your plan.";
        String result = "{\"mode\":\"Ledger budget preview\",\"answer\":" + Json.quote(answer)
            + ",\"citations\":[],\"toolActions\":[],\"proposal\":" + proposal + "}";
        if (!stream) {
            sendJson(exchange, 200, result);
            return;
        }
        byte[] payload = ("event: done\ndata: " + result + "\n\n").getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-cache");
        exchange.sendResponseHeaders(200, payload.length);
        try (OutputStream response = exchange.getResponseBody()) {
            response.write(payload);
        }
    }

    private void handleStream(
        HttpExchange exchange, String prompt, PiHarnessService.ChatTurn[] history, int historyCount) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-cache");
        exchange.getResponseHeaders().set("Connection", "keep-alive");
        exchange.sendResponseHeaders(200, 0);

        final OutputStream os = exchange.getResponseBody();
        final Object writeLock = new Object();
        try {
            harnessService.chatStream(prompt, history, historyCount, new PiHarnessService.StreamListener() {
                @Override
                public void onEvent(String eventType, String jsonData) {
                    String safeType = eventType != null ? eventType : "message";
                    String safeData = jsonData != null ? jsonData : "{}";
                    String frame = "event: " + safeType + "\ndata: " + safeData.replace("\n", " ") + "\n\n";
                    byte[] bytes = frame.getBytes(StandardCharsets.UTF_8);
                    synchronized (writeLock) {
                        try {
                            os.write(bytes);
                            os.flush();
                        } catch (IOException ignored) {
                            // Client disconnected
                        }
                    }
                }
            });
        } catch (AIServiceException ex) {
            // No offline fallback on the SSE path either: emit a terminal error frame.
            byte[] errFrame = ("event: error\ndata: " + error(ex.getClass().getSimpleName(), ex.getMessage())
                .replace("\n", " ") + "\n\n").getBytes(StandardCharsets.UTF_8);
            try {
                os.write(errFrame);
                os.flush();
            } catch (IOException ignored) {
                // Client disconnected
            }
        } finally {
            try {
                os.close();
            } catch (IOException ignored) {
                // Already closed
            }
        }
    }

    private static String readRequestBody(HttpExchange exchange) throws IOException {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader reader =
                 new BufferedReader(new InputStreamReader(exchange.getRequestBody(), StandardCharsets.UTF_8))) {
            char[] buf = new char[1024];
            int n;
            while ((n = reader.read(buf, 0, buf.length)) != -1) {
                sb.append(buf, 0, n);
            }
        }
        return sb.toString();
    }

    private static String extractQueryParam(String rawQuery, String key) {
        if (rawQuery == null || rawQuery.isEmpty()) {
            return null;
        }
        String[] pairs = rawQuery.split("&", -1);
        for (int i = 0; i < pairs.length; i++) {
            String pair = pairs[i];
            int eq = pair.indexOf('=');
            String k = eq >= 0 ? pair.substring(0, eq) : pair;
            String v = eq >= 0 ? pair.substring(eq + 1) : "";
            if (key.equals(urlDecode(k))) {
                return urlDecode(v);
            }
        }
        return null;
    }

    private static String urlDecode(String value) {
        try {
            return URLDecoder.decode(value, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ex) {
            return value;
        }
    }

    public static void sendJson(HttpExchange exchange, int statusCode, String jsonBody) throws IOException {
        byte[] bytes = jsonBody.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(statusCode, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    /** Shared JSON error body used by the assistant boundary. */
    public static String error(String name, String message) {
        return "{\"error\":" + my.um.fop.util.Json.quote(name) + ",\"message\":"
            + my.um.fop.util.Json.quote(message) + ",\"timestamp\":"
            + my.um.fop.util.Json.quote(java.time.Instant.now().toString()) + "}";
    }
}
