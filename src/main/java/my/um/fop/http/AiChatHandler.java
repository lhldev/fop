package my.um.fop.http;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import my.um.fop.ai.PiHarnessService;
import my.um.fop.exception.AIServiceException;
import my.um.fop.util.Json;

/**
 * HTTP handler for /api/ai/chat connecting HTTP/JSON requests to PiHarnessService.
 */
public class AiChatHandler implements HttpHandler {
    private final PiHarnessService harnessService;

    public AiChatHandler(PiHarnessService harnessService) {
        this.harnessService = harnessService;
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

        if ("POST".equalsIgnoreCase(method)) {
            String body = readRequestBody(exchange);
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
        boolean isStream = path != null && path.endsWith("/stream");
        if (isStream) {
            handleStream(exchange, prompt, history, historyCount);
            return;
        }

        try {
            PiHarnessService.AiChatResult result = harnessService.chat(prompt, history, historyCount);
            sendJson(exchange, 200, result.toJson());
        } catch (AIServiceException ex) {
            // No offline fallback: surface the harness failure as a structured error.
            sendJson(exchange, ex.status, error(ex.getClass().getSimpleName(), ex.getMessage()));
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
