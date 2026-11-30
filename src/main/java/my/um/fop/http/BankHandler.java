package my.um.fop.http;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import my.um.fop.exception.CorruptedDataFileException;
import my.um.fop.exception.DuplicateAccountException;
import my.um.fop.exception.EntityNotFoundException;
import my.um.fop.exception.InsufficientBalanceException;
import my.um.fop.exception.InvalidRequestException;
import my.um.fop.exception.InvalidTransactionAmountException;
import my.um.fop.service.AccountService;
import my.um.fop.service.StatementService;
import my.um.fop.service.TransactionService;
import my.um.fop.util.Json;

/**
 * HTTP handler exposing /api/accounts and /api/transactions routes over the bank services.
 */
public class BankHandler implements HttpHandler {
    private final AccountService accounts;
    private final TransactionService transactions;
    private final StatementService statements;

    public BankHandler(AccountService accounts, TransactionService transactions, StatementService statements) {
        this.accounts = accounts;
        this.transactions = transactions;
        this.statements = statements;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        try {
            setCors(exchange);

            String method = exchange.getRequestMethod();
            if ("OPTIONS".equalsIgnoreCase(method)) {
                exchange.sendResponseHeaders(204, -1);
                exchange.getResponseBody().close();
                return;
            }

            String path = exchange.getRequestURI().getPath();
            String rawQuery = exchange.getRequestURI().getRawQuery();
            String[] segments = path != null ? path.split("/") : new String[0];
            String resource = segments.length > 2 ? segments[2] : "";

            if ("accounts".equals(resource)) {
                handleAccounts(exchange, method, segments, rawQuery);
                return;
            }
            if ("transactions".equals(resource)) {
                handleTransactions(exchange, method, segments, rawQuery);
                return;
            }

            sendNotFound(exchange);
        } catch (Exception e) {
            sendError(exchange, e);
        }
    }

    /** Dispatches /api/accounts routes. */
    private void handleAccounts(HttpExchange exchange, String method, String[] segments, String rawQuery) throws Exception {
        if (segments.length == 3) {
            if ("GET".equalsIgnoreCase(method)) {
                AiChatHandler.sendJson(exchange, 200, accounts.listAccounts());
                return;
            }
            if ("POST".equalsIgnoreCase(method)) {
                String body = readBody(exchange);
                String json = accounts.createAccount(
                    Json.extractString(body, "id"),
                    Json.extractString(body, "type"),
                    Json.extractString(body, "name"),
                    Json.extractString(body, "balance"),
                    Json.extractString(body, "extraField"));
                AiChatHandler.sendJson(exchange, 201, json);
                return;
            }
            methodNotAllowed(exchange);
            return;
        }

        if (segments.length == 4) {
            String id = urlDecode(segments[3]);
            if ("GET".equalsIgnoreCase(method)) {
                AiChatHandler.sendJson(exchange, 200, accounts.getAccount(id));
                return;
            }
            if ("DELETE".equalsIgnoreCase(method)) {
                AiChatHandler.sendJson(exchange, 200, accounts.deleteAccount(id));
                return;
            }
            methodNotAllowed(exchange);
            return;
        }

        if (segments.length == 5) {
            String id = urlDecode(segments[3]);
            String action = segments[4];
            if ("deposit".equals(action) && "POST".equalsIgnoreCase(method)) {
                String body = readBody(exchange);
                String json = accounts.deposit(id,
                    Json.extractString(body, "amount"),
                    Json.extractString(body, "description"),
                    Json.extractString(body, "date"));
                AiChatHandler.sendJson(exchange, 201, json);
                return;
            }
            if ("withdraw".equals(action) && "POST".equalsIgnoreCase(method)) {
                String body = readBody(exchange);
                String json = accounts.withdraw(id,
                    Json.extractString(body, "amount"),
                    Json.extractString(body, "description"),
                    Json.extractString(body, "date"));
                AiChatHandler.sendJson(exchange, 201, json);
                return;
            }
            if ("statement".equals(action) && "GET".equalsIgnoreCase(method)) {
                String month = queryParam(rawQuery, "month");
                String json = statements.getStatement(id, month);
                AiChatHandler.sendJson(exchange, 200, json);
                return;
            }
            if ("deposit".equals(action) || "withdraw".equals(action) || "statement".equals(action)) {
                methodNotAllowed(exchange);
                return;
            }
            sendNotFound(exchange);
            return;
        }

        sendNotFound(exchange);
    }

    /** Dispatches /api/transactions routes. */
    private void handleTransactions(HttpExchange exchange, String method, String[] segments, String rawQuery) throws Exception {
        if (segments.length == 3) {
            if ("GET".equalsIgnoreCase(method)) {
                String json = transactions.listTransactions(
                    queryParam(rawQuery, "accountId"),
                    queryParam(rawQuery, "category"),
                    queryParam(rawQuery, "type"),
                    queryParam(rawQuery, "q"),
                    queryParam(rawQuery, "sortBy"),
                    queryParam(rawQuery, "order"));
                AiChatHandler.sendJson(exchange, 200, json);
                return;
            }
            if ("POST".equalsIgnoreCase(method)) {
                String body = readBody(exchange);
                String json = transactions.createTransaction(
                    Json.extractString(body, "type"),
                    Json.extractString(body, "id"),
                    Json.extractString(body, "accountId"),
                    Json.extractString(body, "category"),
                    Json.extractString(body, "amount"),
                    Json.extractString(body, "date"),
                    Json.extractString(body, "description"),
                    Json.extractString(body, "extraField"),
                    Json.extractString(body, "targetAccountId"));
                AiChatHandler.sendJson(exchange, 201, json);
                return;
            }
            methodNotAllowed(exchange);
            return;
        }

        if (segments.length == 4) {
            String idOrAction = segments[3];
            if ("sync-duitnow".equals(idOrAction)) {
                if ("POST".equalsIgnoreCase(method)) {
                    String body = readBody(exchange);
                    String json = transactions.syncDuitNowFeed(Json.extractString(body, "accountId"));
                    AiChatHandler.sendJson(exchange, 201, json);
                    return;
                }
                methodNotAllowed(exchange);
                return;
            }
            if ("GET".equalsIgnoreCase(method)) {
                AiChatHandler.sendJson(exchange, 200, transactions.getTransaction(urlDecode(idOrAction)));
                return;
            }
            methodNotAllowed(exchange);
            return;
        }

        sendNotFound(exchange);
    }

    /** Sends the CORS headers for this handler. */
    public static void setCors(HttpExchange exchange) {
        exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        exchange.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, DELETE, OPTIONS");
        exchange.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type");
    }

    /** Reads the request body as UTF-8 text. */
    public static String readBody(HttpExchange exchange) throws IOException {
        return new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    }

    /** Returns the URL-decoded value of a query parameter, or null when absent. */
    public static String queryParam(String rawQuery, String key) {
        if (rawQuery == null || rawQuery.isEmpty()) {
            return null;
        }
        String[] pairs = rawQuery.split("&", -1);
        for (int i = 0; i < pairs.length; i++) {
            String[] kv = pairs[i].split("=", 2);
            String k = kv[0];
            if (key.equals(urlDecode(k))) {
                return kv.length > 1 ? urlDecode(kv[1]) : "";
            }
        }
        return null;
    }

    /** Maps an exception to a status code and sends the error JSON body. */
    public static void sendError(HttpExchange exchange, Exception e) {
        int status;
        if (e instanceof InvalidRequestException || e instanceof InvalidTransactionAmountException) {
            status = 400;
        } else if (e instanceof EntityNotFoundException) {
            status = 404;
        } else if (e instanceof DuplicateAccountException) {
            status = 409;
        } else if (e instanceof InsufficientBalanceException || e instanceof CorruptedDataFileException) {
            status = 422;
        } else {
            status = 500;
        }
        String body = "{\"error\":" + Json.quote(e.getClass().getSimpleName())
            + ",\"message\":" + Json.quote(String.valueOf(e.getMessage()))
            + ",\"timestamp\":" + Json.quote(Instant.now().toString()) + "}";
        try {
            AiChatHandler.sendJson(exchange, status, body);
        } catch (IOException io) {
            // response stream already closed; nothing further to do
        }
    }

    private static void sendNotFound(HttpExchange exchange) throws IOException {
        String body = "{\"error\":\"NotFound\",\"message\":" + Json.quote("No such route")
            + ",\"timestamp\":" + Json.quote(Instant.now().toString()) + "}";
        AiChatHandler.sendJson(exchange, 404, body);
    }

    private static void methodNotAllowed(HttpExchange exchange) throws IOException {
        String body = "{\"error\":\"MethodNotAllowed\",\"message\":" + Json.quote("Method not allowed on this route")
            + ",\"timestamp\":" + Json.quote(Instant.now().toString()) + "}";
        AiChatHandler.sendJson(exchange, 405, body);
    }

    private static String urlDecode(String value) {
        try {
            return URLDecoder.decode(value, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ex) {
            return value;
        }
    }
}
