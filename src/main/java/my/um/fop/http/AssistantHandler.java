package my.um.fop.http;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import my.um.fop.exception.FinanceException;
import my.um.fop.service.AssistantService;
import my.um.fop.util.FinanceInput;

/** HTTP boundary for the proactive assistant feed, settings, reviews and previews. */
public final class AssistantHandler implements HttpHandler {
    private final AssistantService assistant;

    public AssistantHandler(AssistantService assistant) {
        this.assistant = assistant;
    }

    @Override public void handle(HttpExchange exchange) throws IOException {
        String body;
        int status = 200;
        try {
            String path = exchange.getRequestURI().getPath();
            String method = exchange.getRequestMethod();
            body = dispatch(method, path, exchange);
            if ("POST".equals(method) || "PUT".equals(method)) status = 201;
        } catch (FinanceException ex) {
            status = ex.status;
            body = AiChatHandler.error(ex.getClass().getSimpleName(), ex.getMessage());
        } catch (IllegalArgumentException | DateTimeException ex) {
            status = 400;
            body = AiChatHandler.error("InvalidRequest", ex.getMessage());
        } catch (IOException ex) {
            status = 500;
            body = AiChatHandler.error("PersistenceError", ex.getMessage());
        }
        AiChatHandler.sendJson(exchange, status, body);
    }

    private String dispatch(String method, String path, HttpExchange exchange) throws IOException {
        if (path.equals("/api/assistant/feed") && method.equals("GET")) {
            // Cheap, in-Java feed poll. Also delivers due reviews on this visit.
            assistant.checkReviews();
            return assistant.feed();
        }
        if (path.equals("/api/assistant/settings") && method.equals("GET")) return assistant.settings();
        if (path.equals("/api/assistant/settings") && method.equals("PUT")) {
            FinanceInput input = FinanceHandler.readJsonBody(exchange);
            return assistant.setSettings(input.getBoolean("weeklyReview"), input.getBoolean("monthlyReview"));
        }
        if (path.equals("/api/assistant/preview") && method.equals("POST")) {
            FinanceInput input = FinanceHandler.readJsonBody(exchange);
            String category = required(input.get("category"), "category");
            String amount = required(input.get("amount"), "amount");
            return assistant.preview(category, amount, input.get("month"));
        }
        if (path.startsWith("/api/assistant/messages/") && path.endsWith("/read") && method.equals("POST")) {
            return assistant.markRead(messageId(path));
        }
        if (path.startsWith("/api/assistant/messages/") && path.endsWith("/dismiss") && method.equals("POST")) {
            return assistant.dismiss(messageId(path));
        }
        if (path.equals("/api/assistant/read-all") && method.equals("POST")) return assistant.markAllRead();
        if (path.equals("/api/assistant/today") && method.equals("GET")) {
            return "{\"today\":" + my.um.fop.util.Json.quote(assistant.today().toString()) + "}";
        }
        if (path.equals("/api/assistant/today") && method.equals("PUT")) {
            FinanceInput input = FinanceHandler.readJsonBody(exchange);
            if (!Boolean.getBoolean("fop.demo")) throw new FinanceException(403, "Date override requires -Dfop.demo=true.");
            assistant.setTodayOverride(input.get("date"));
            return "{\"today\":" + my.um.fop.util.Json.quote(assistant.today().toString()) + "}";
        }
        throw new FinanceException(404, "Unknown assistant endpoint: " + path);
    }

    private static String messageId(String path) {
        // /api/assistant/messages/{id}/read|dismiss
        String[] parts = path.split("/", -1);
        if (parts.length != 6) throw new FinanceException(404, "Missing assistant message ID.");
        return parts[4];
    }

    private static String required(String value, String field) {
        if (value == null || value.trim().isEmpty()) throw new IllegalArgumentException(field + " is required.");
        return value.trim();
    }
}
