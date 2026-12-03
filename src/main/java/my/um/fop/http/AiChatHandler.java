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

        if ("POST".equalsIgnoreCase(method)) {
            String body = readRequestBody(exchange);
            String bodyPrompt = Json.extractString(body, "prompt");
            if (bodyPrompt == null || bodyPrompt.trim().isEmpty()) {
                bodyPrompt = Json.extractString(body, "query");
            }
            if (bodyPrompt == null || bodyPrompt.trim().isEmpty()) {
                bodyPrompt = Json.extractString(body, "message");
            }
            if (bodyPrompt != null && !bodyPrompt.trim().isEmpty()) {
                prompt = bodyPrompt;
            } else if ((prompt == null || prompt.trim().isEmpty()) && !body.trim().isEmpty()
                && !body.trim().startsWith("{")) {
                prompt = body.trim();
            }
        }

        String path = exchange.getRequestURI().getPath();
        boolean isStream = path != null && path.endsWith("/stream");
        if (isStream) {
            handleStream(exchange, prompt);
            return;
        }

        PiHarnessService.AiChatResult result = harnessService.chat(prompt);
        sendJson(exchange, 200, result.toJson());
    }

    private void handleStream(HttpExchange exchange, String prompt) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-cache");
        exchange.getResponseHeaders().set("Connection", "keep-alive");
        exchange.sendResponseHeaders(200, 0);

        final OutputStream os = exchange.getResponseBody();
        final Object writeLock = new Object();
        try {
            harnessService.chatStream(prompt, new PiHarnessService.StreamListener() {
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
}
