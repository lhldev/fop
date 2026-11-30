package my.um.fop.http;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import my.um.fop.service.KnowledgeRagService;
import my.um.fop.util.Json;

/**
 * HTTP handler for /api/knowledge/search and /api/knowledge/document delegating to KnowledgeRagService.
 */
public class KnowledgeHandler implements HttpHandler {
    private final KnowledgeRagService knowledgeRagService;

    public KnowledgeHandler(KnowledgeRagService knowledgeRagService) {
        this.knowledgeRagService = knowledgeRagService != null ? knowledgeRagService : new KnowledgeRagService();
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        exchange.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, OPTIONS");
        exchange.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type");

        String method = exchange.getRequestMethod();
        if ("OPTIONS".equalsIgnoreCase(method)) {
            exchange.sendResponseHeaders(204, -1);
            exchange.getResponseBody().close();
            return;
        }

        if (!"GET".equalsIgnoreCase(method)) {
            AiChatHandler.sendJson(exchange, 405,
                "{\"error\":\"MethodNotAllowed\",\"message\":\"Use GET /api/knowledge/search or /api/knowledge/document\"}");
            return;
        }

        String path = exchange.getRequestURI().getPath();
        String rawQuery = exchange.getRequestURI().getRawQuery();

        if (path != null && path.endsWith("/document")) {
            String filename = extractQueryParam(rawQuery, "filename");
            if (filename == null || filename.isEmpty()) {
                filename = extractQueryParam(rawQuery, "document");
            }
            String section = extractQueryParam(rawQuery, "section");
            String body = knowledgeRagService.getDocument(filename, section);
            // The service returns a JSON body only; map its error field to the
            // matching HTTP status so the GUI banner shows the right code.
            int status = 200;
            String error = Json.extractString(body, "error");
            if ("EntityNotFoundException".equals(error)) {
                status = 404;
            }
            AiChatHandler.sendJson(exchange, status, body);
            return;
        }

        String query = extractQueryParam(rawQuery, "query");
        if (query == null || query.isEmpty()) {
            query = extractQueryParam(rawQuery, "q");
        }
        String limitRaw = extractQueryParam(rawQuery, "limit");
        if (limitRaw == null || limitRaw.isEmpty()) {
            limitRaw = extractQueryParam(rawQuery, "topK");
        }
        if (query == null || query.trim().isEmpty()) {
            AiChatHandler.sendJson(exchange, 400,
                "{\"error\":\"InvalidRequest\",\"message\":\"query must not be empty\",\"timestamp\":\""
                    + Instant.now() + "\"}");
            return;
        }
        int limit = parseLimit(limitRaw, 5);
        String sourceFilter = extractQueryParam(rawQuery, "sourceFilter");

        String body = knowledgeRagService.searchKnowledge(query, limit, sourceFilter);
        AiChatHandler.sendJson(exchange, 200, body);
    }

    private static int parseLimit(String raw, int fallback) {
        if (raw == null || raw.isEmpty()) {
            return fallback;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException ex) {
            return fallback;
        }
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
}
