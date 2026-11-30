package my.um.fop.http;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.DateTimeException;
import my.um.fop.exception.FinanceException;
import my.um.fop.service.LedgerService;
import my.um.fop.util.FinanceInput;
import static my.um.fop.util.Json.quote;

/** HTTP boundary for the bank and analyzer tools. All finance routes share one ledger. */
public final class FinanceHandler implements HttpHandler {
    private final LedgerService ledger;
    public FinanceHandler(LedgerService ledger) { this.ledger = ledger; }

    @Override public void handle(HttpExchange exchange) throws IOException {
        String body;
        int status = 200;
        try {
            String path = exchange.getRequestURI().getPath();
            String method = exchange.getRequestMethod();
            body = dispatch(method, path, exchange);
            if ("POST".equals(method) && ("/api/accounts".equals(path) || "/api/transactions".equals(path)
                    || "/api/budgets".equals(path))) status = 201;
        } catch (FinanceException ex) {
            status = ex.status;
            body = error(ex.getClass().getSimpleName(), ex.getMessage());
        } catch (IllegalArgumentException | DateTimeException ex) {
            status = 400;
            body = error("InvalidRequest", ex.getMessage());
        } catch (IOException ex) {
            status = 500;
            body = error("PersistenceError", ex.getMessage());
        }
        AiChatHandler.sendJson(exchange, status, body);
    }

    private String dispatch(String method, String path, HttpExchange exchange) throws IOException {
        if (path.equals("/api/system/persistence-status") && method.equals("GET")) return ledger.status();
        if (path.equals("/api/system/reload") && method.equals("POST")) return ledger.reload();
        if (path.equals("/api/analytics/summary") && method.equals("GET")) return ledger.list("summary");

        String[] parts = path.split("/", -1);
        if (parts.length < 3 || parts.length > 4) throw new FinanceException(404, "Unknown financial endpoint.");
        String id = parts.length == 4 ? parts[3] : null;
        if ("".equals(id)) throw new FinanceException(404, "Missing record ID.");
        switch (parts[2]) {
            case "accounts" -> {
                if (id == null && method.equals("GET")) return ledger.list("accounts");
                if (id == null && method.equals("POST")) return ledger.edit("createAccount", null, input(exchange));
                if (id != null && method.equals("DELETE")) return ledger.edit("deleteAccount", id, null);
            }
            case "transactions" -> {
                if (id == null && method.equals("GET")) {
                    String query = exchange.getRequestURI().getRawQuery();
                    return ledger.transactions(param(query, "accountId"), param(query, "category"), param(query, "type"),
                        param(query, "q"), param(query, "sortBy"), param(query, "order"));
                }
                if (id == null && method.equals("POST")) return ledger.edit("createTransaction", null, input(exchange));
                if ("sync-duitnow".equals(id) && method.equals("POST")) return ledger.edit("sync", null, input(exchange));
                if (id != null && method.equals("DELETE")) return ledger.edit("deleteTransaction", id, null);
            }
            case "budgets" -> {
                if (id == null && method.equals("GET")) return ledger.list("budgets");
                if (id == null && method.equals("POST")) return ledger.edit("createBudget", null, input(exchange));
                if (id != null && method.equals("PUT")) return ledger.edit("updateBudget", id, input(exchange));
                if (id != null && method.equals("DELETE")) return ledger.edit("deleteBudget", id, null);
            }
            default -> {
                if (!path.equals("/api/analytics/summary") && !path.equals("/api/system/reload")
                    && !path.equals("/api/system/persistence-status")) throw new FinanceException(404, "Unknown financial endpoint.");
            }
        }
        throw new FinanceException(405, "Unsupported method for " + path);
    }

    private static FinanceInput input(HttpExchange exchange) throws IOException {
        String type = exchange.getRequestHeaders().getFirst("Content-Type");
        if (type == null || !type.split(";", 2)[0].trim().equalsIgnoreCase("application/json")) {
            throw new FinanceException(415, "Expected application/json.");
        }
        byte[] raw = exchange.getRequestBody().readNBytes(65537);
        if (raw.length > 65536) throw new FinanceException(413, "Request exceeds 64 KiB.");
        try {
            return new FinanceInput(StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(raw)).toString());
        } catch (java.nio.charset.CharacterCodingException ex) {
            throw new IllegalArgumentException("Request body must be valid UTF-8.");
        }
    }

    private static String param(String query, String key) {
        if (query == null) return "";
        for (String pair : query.split("&", -1)) {
            String[] parts = pair.split("=", 2);
            if (URLDecoder.decode(parts[0], StandardCharsets.UTF_8).equals(key)) {
                return parts.length == 2 ? URLDecoder.decode(parts[1], StandardCharsets.UTF_8) : "";
            }
        }
        return "";
    }

    private static String error(String name, String message) {
        return "{\"error\":" + quote(name) + ",\"message\":" + quote(message) + ",\"timestamp\":" + quote(Instant.now().toString()) + "}";
    }
}
