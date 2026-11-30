package my.um.fop.http;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import my.um.fop.service.LoanService;
import my.um.fop.service.PaymentService;
import my.um.fop.util.Json;

/**
 * HTTP handler exposing /api/payments, /api/payees and /api/loans routes over the payment and loan services.
 */
public class PaymentLoanHandler implements HttpHandler {
    private final PaymentService payments;
    private final LoanService loans;

    public PaymentLoanHandler(PaymentService payments, LoanService loans) {
        this.payments = payments;
        this.loans = loans;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        try {
            BankHandler.setCors(exchange);

            String method = exchange.getRequestMethod();
            if ("OPTIONS".equalsIgnoreCase(method)) {
                exchange.sendResponseHeaders(204, -1);
                exchange.getResponseBody().close();
                return;
            }

            String path = exchange.getRequestURI().getPath();
            String[] segments = path != null ? path.split("/") : new String[0];
            String resource = segments.length > 2 ? segments[2] : "";

            if ("payments".equals(resource)) {
                handlePayments(exchange, method, segments);
                return;
            }
            if ("payees".equals(resource)) {
                handlePayees(exchange, method, segments);
                return;
            }
            if ("loans".equals(resource)) {
                handleLoans(exchange, method, segments);
                return;
            }

            sendNotFound(exchange);
        } catch (Exception e) {
            BankHandler.sendError(exchange, e);
        }
    }

    /** Dispatches /api/payments routes. */
    private void handlePayments(HttpExchange exchange, String method, String[] segments) throws Exception {
        if (segments.length == 4) {
            String action = segments[3];
            if ("bill".equals(action)) {
                if ("POST".equalsIgnoreCase(method)) {
                    String body = BankHandler.readBody(exchange);
                    String json = payments.payBill(
                        Json.extractString(body, "accountId"),
                        Json.extractString(body, "biller"),
                        Json.extractString(body, "billAccountNo"),
                        Json.extractString(body, "amount"),
                        Json.extractString(body, "date"));
                    AiChatHandler.sendJson(exchange, 201, json);
                } else {
                    methodNotAllowed(exchange);
                }
                return;
            }
            if ("duitnow".equals(action)) {
                if ("POST".equalsIgnoreCase(method)) {
                    String body = BankHandler.readBody(exchange);
                    String json = payments.duitNowTransfer(
                        Json.extractString(body, "accountId"),
                        Json.extractString(body, "payeeId"),
                        Json.extractString(body, "amount"),
                        Json.extractString(body, "description"),
                        Json.extractString(body, "date"));
                    AiChatHandler.sendJson(exchange, 201, json);
                } else {
                    methodNotAllowed(exchange);
                }
                return;
            }
            sendNotFound(exchange);
            return;
        }

        sendNotFound(exchange);
    }

    /** Dispatches /api/payees routes. */
    private void handlePayees(HttpExchange exchange, String method, String[] segments) throws Exception {
        if (segments.length == 3) {
            if ("GET".equalsIgnoreCase(method)) {
                AiChatHandler.sendJson(exchange, 200, payments.listPayees());
                return;
            }
            if ("POST".equalsIgnoreCase(method)) {
                String body = BankHandler.readBody(exchange);
                String json = payments.addPayee(
                    Json.extractString(body, "id"),
                    Json.extractString(body, "name"),
                    Json.extractString(body, "proxyType"),
                    Json.extractString(body, "proxyValue"),
                    Json.extractString(body, "bankName"));
                AiChatHandler.sendJson(exchange, 201, json);
                return;
            }
            methodNotAllowed(exchange);
            return;
        }

        if (segments.length == 4) {
            String id = urlDecode(segments[3]);
            if ("DELETE".equalsIgnoreCase(method)) {
                AiChatHandler.sendJson(exchange, 200, payments.deletePayee(id));
                return;
            }
            methodNotAllowed(exchange);
            return;
        }

        sendNotFound(exchange);
    }

    /** Dispatches /api/loans routes. */
    private void handleLoans(HttpExchange exchange, String method, String[] segments) throws Exception {
        if (segments.length == 3) {
            if ("GET".equalsIgnoreCase(method)) {
                AiChatHandler.sendJson(exchange, 200, loans.listLoans());
                return;
            }
            if ("POST".equalsIgnoreCase(method)) {
                String body = BankHandler.readBody(exchange);
                String json = loans.applyLoan(
                    Json.extractString(body, "accountId"),
                    Json.extractString(body, "loanType"),
                    Json.extractString(body, "principal"),
                    Json.extractString(body, "termMonths"));
                AiChatHandler.sendJson(exchange, 201, json);
                return;
            }
            methodNotAllowed(exchange);
            return;
        }

        if (segments.length == 4) {
            String id = urlDecode(segments[3]);
            if ("GET".equalsIgnoreCase(method)) {
                AiChatHandler.sendJson(exchange, 200, loans.getLoan(id));
                return;
            }
            methodNotAllowed(exchange);
            return;
        }

        if (segments.length == 5) {
            String id = urlDecode(segments[3]);
            String action = segments[4];
            if ("pay".equals(action)) {
                if ("POST".equalsIgnoreCase(method)) {
                    String body = BankHandler.readBody(exchange);
                    String json = loans.payLoan(id,
                        Json.extractString(body, "accountId"),
                        Json.extractString(body, "amount"),
                        Json.extractString(body, "date"));
                    AiChatHandler.sendJson(exchange, 201, json);
                } else {
                    methodNotAllowed(exchange);
                }
                return;
            }
            sendNotFound(exchange);
            return;
        }

        sendNotFound(exchange);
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
