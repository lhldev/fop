package my.um.fop.http;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.DateTimeException;
import my.um.fop.exception.FinanceException;
import my.um.fop.service.LedgerService;
import my.um.fop.service.StudentFinance;
import my.um.fop.util.FinanceInput;
import static my.um.fop.util.Json.quote;

/** HTTP boundary for the bank and analyzer tools. All finance routes share one ledger. */
public final class FinanceHandler implements HttpHandler {
    private final LedgerService ledger;
    private final byte[] officerAuthorization;

    public FinanceHandler(LedgerService ledger, String officerToken) {
        this.ledger = ledger;
        officerAuthorization = officerToken == null ? null : ("Bearer " + officerToken).getBytes(StandardCharsets.UTF_8);
    }

    @Override public void handle(HttpExchange exchange) throws IOException {
        String body;
        int status = 200;
        try {
            String path = exchange.getRequestURI().getPath();
            String method = exchange.getRequestMethod();
            body = dispatch(method, path, exchange);
            if ("POST".equals(method) && path.startsWith("/api/") && !path.startsWith("/api/system/")
                    && !path.startsWith("/api/ai/") && !path.startsWith("/api/knowledge/")) status = 201;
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
        if (path.equals("/api/system/personas") && method.equals("GET")) return ledger.listPersonas();
        if (path.equals("/api/system/personas") && method.equals("POST")) return personaAction(input(exchange));
        if (path.equals("/api/system/personas/director") && method.equals("GET")) return requireDirector().status();
        if (path.equals("/api/system/personas/director") && method.equals("POST")) return requireDirector().action(input(exchange));
        if (path.equals("/api/system/personas/director/approve") && method.equals("POST")) return requireDirector().approve();
        if (path.equals("/api/system/personas/director/reject") && method.equals("POST")) return requireDirector().reject();
        if (path.equals("/api/system/personas/director/log") && method.equals("GET")) return requireDirector().fullLog();
        if (path.equals("/api/analytics/summary") && method.equals("GET"))
            return ledger.summary(param(exchange.getRequestURI().getRawQuery(), "month"));
        if (path.equals("/api/analytics/safe-to-spend-bills") && method.equals("GET"))
            return ledger.safeToSpendAfterBills();
        if (path.equals("/api/transactions/expense-preview") && method.equals("GET"))
            return ledger.expenseBillPreview(param(exchange.getRequestURI().getRawQuery(), "amount"));
        if (path.equals("/api/bills/payment-preview") && method.equals("GET")) {
            String query = exchange.getRequestURI().getRawQuery();
            return ledger.billPaymentPreview(param(query, "billId"), param(query, "month"), param(query, "amount"));
        }
        if (path.equals("/api/transactions/duitnow/preview") && method.equals("GET"))
            return ledger.previewReviewedFeed(param(exchange.getRequestURI().getRawQuery(), "accountId"));
        if (path.equals("/api/transactions/duitnow/import") && method.equals("POST"))
            return ledger.edit("reviewedFeedImport", null, input(exchange));
        if (path.equals("/api/loans/ptptn-preview") && method.equals("GET")) {
            String query = exchange.getRequestURI().getRawQuery();
            return StudentFinance.ptptnPreview(param(query, "principal"), param(query, "termMonths"),
                param(query, "completionDate"), param(query, "outstanding"));
        }

        String[] parts = path.split("/", -1);
        if (parts.length < 3 || parts.length > 5) throw new FinanceException(404, "Unknown financial endpoint.");
        String id = parts.length >= 4 ? parts[3] : null;
        String action = parts.length == 5 ? parts[4] : null;
        if ("".equals(id) || "".equals(action)) throw new FinanceException(404, "Missing record ID.");
        switch (parts[2]) {
            case "accounts" -> {
                if (id == null && method.equals("GET")) return ledger.list("accounts");
                if (id == null && method.equals("POST")) return ledger.edit("createAccount", null, input(exchange));
                if (id != null && action == null && method.equals("GET")) return ledger.find("accounts", id);
                if (id != null && action == null && method.equals("DELETE")) return ledger.edit("deleteAccount", id, null);
                if (id != null && "deposit".equals(action) && method.equals("POST")) return ledger.edit("deposit", id, input(exchange));
                if (id != null && "withdraw".equals(action) && method.equals("POST")) return ledger.edit("withdraw", id, input(exchange));
                if (id != null && "statement".equals(action) && method.equals("GET"))
                    return ledger.statement(id, param(exchange.getRequestURI().getRawQuery(), "month"));
            }
            case "transactions" -> {
                if (id == null && method.equals("GET")) {
                    String query = exchange.getRequestURI().getRawQuery();
                    if ("csv".equals(param(query, "format"))) {
                        return ledger.exportTransactions(param(query, "accountId"), param(query, "category"), param(query, "type"),
                            param(query, "q"), param(query, "sortBy"), param(query, "order"), param(query, "month"));
                    }
                    return ledger.transactions(param(query, "accountId"), param(query, "category"), param(query, "type"),
                        param(query, "q"), param(query, "sortBy"), param(query, "order"), param(query, "month"));
                }
                if (id == null && method.equals("POST")) return ledger.edit("createTransaction", null, input(exchange));
                if ("sync-duitnow".equals(id) && method.equals("POST")) return ledger.edit("sync", null, input(exchange));
                if (id != null && method.equals("GET")) return ledger.find("transactions", id);
                if (id != null && method.equals("DELETE")) return ledger.edit("deleteTransaction", id, null);
            }
            case "budgets" -> {
                if (id == null && method.equals("GET")) return ledger.list("budgets");
                if (id == null && method.equals("POST")) return ledger.edit("createBudget", null, input(exchange));
                if (id != null && method.equals("PUT")) return ledger.edit("updateBudget", id, input(exchange));
                if (id != null && method.equals("DELETE")) return ledger.edit("deleteBudget", id, null);
                if (id != null && "review".equals(action) && method.equals("GET"))
                    return ledger.budgetReview(id, param(exchange.getRequestURI().getRawQuery(), "month"));
            }
            case "bills" -> {
                if (id == null && method.equals("GET"))
                    return ledger.list("bills", param(exchange.getRequestURI().getRawQuery(), "month"));
                if (id == null && method.equals("POST")) return ledger.edit("createBill", null, input(exchange));
                if (id != null && method.equals("PUT")) return ledger.edit("updateBill", id, input(exchange));
                if (id != null && method.equals("DELETE")) return ledger.edit("deleteBill", id, null);
                if (id != null && "record-payment".equals(action) && method.equals("POST"))
                    return ledger.edit("recordBillPayment", null, input(exchange));
                if (id != null && "link-expense".equals(action) && method.equals("POST"))
                    return ledger.edit("linkBillPayment", null, input(exchange));
            }
            case "payments" -> {
                if ("bill".equals(id) && method.equals("POST")) return ledger.edit("payBill", null, input(exchange));
                if ("duitnow".equals(id) && method.equals("POST")) return ledger.edit("duitNowTransfer", null, input(exchange));
            }
            case "payees" -> {
                if (id == null && method.equals("GET")) return ledger.list("payees");
                if (id == null && method.equals("POST")) return ledger.edit("addPayee", null, input(exchange));
                if (id != null && method.equals("DELETE")) return ledger.edit("deletePayee", id, null);
            }
            case "goals" -> {
                if (id == null && method.equals("GET")) return ledger.list("goals");
                if (id == null && method.equals("POST")) return ledger.edit("createGoal", null, input(exchange));
                if (id != null && action == null && method.equals("DELETE")) return ledger.edit("deleteGoal", id, null);
                if (id != null && "contribute".equals(action) && method.equals("POST"))
                    return ledger.edit("contributeGoal", id, input(exchange));
            }
            case "loans" -> {
                if (id == null && method.equals("GET")) return ledger.list("loans");
                if (id == null && method.equals("POST")) return ledger.edit("applyLoan", null, input(exchange));
                if (id != null && method.equals("POST") && ("approve".equals(action) || "reject".equals(action))) {
                    requireOfficer(exchange);
                    if ("approve".equals(action)) return ledger.edit("approveLoan", id, input(exchange));
                    return ledger.edit("rejectLoan", id, null);
                }
                if (id != null && "pay".equals(action) && method.equals("POST")) return ledger.edit("payLoan", id, input(exchange));
                if (id != null && "pay".equals(action) && method.equals("GET"))
                    return ledger.previewLoanPayment(id, param(exchange.getRequestURI().getRawQuery(), "amount"));
                if (id != null && action == null && method.equals("GET")) return ledger.find("loans", id);
            }
            case "interest" -> {
                if (id == null && method.equals("POST")) {
                    requireOfficer(exchange);
                    return ledger.edit("monthlyInterest", null, input(exchange));
                }
            }
            default -> throw new FinanceException(404, "Unknown financial endpoint.");
        }
        throw new FinanceException(405, "Unsupported method for " + path);
    }

    private void requireOfficer(HttpExchange exchange) {
        String authorization = exchange.getRequestHeaders().getFirst("Authorization");
        if (officerAuthorization == null || authorization == null ||
                !MessageDigest.isEqual(officerAuthorization, authorization.getBytes(StandardCharsets.UTF_8))) {
            throw new FinanceException(403, "Bank officer authorization required.");
        }
    }

    /** Director engine accessor; the server always attaches one before routes go live. */
    private my.um.fop.service.DemoDirectorService requireDirector() {
        my.um.fop.service.DemoDirectorService director = ledger.director();
        if (director == null) throw new FinanceException(503, "Director engine is not attached.");
        return director;
    }

    /**
     * Persona demo actions from POST /api/system/personas. Every action requires an explicit
     * confirm so a stray request can never swap the ledger; wrong payloads surface as the
     * normal FinanceException error banner in the GUI.
     */
    private String personaAction(FinanceInput fields) throws IOException {
        String action = fields.get("action");
        if (action == null || action.isBlank()) action = "activate";
        if (!"true".equals(fields.getBoolean("confirm"))) {
            throw new FinanceException(422, "Persona actions require \"confirm\": true.");
        }
        switch (action) {
            case "activate" -> {
                String persona = fields.get("persona");
                if (persona == null || persona.isBlank()) {
                    throw new FinanceException(400, "Activate requires a \"persona\" id.");
                }
                return ledger.activatePersona(persona.trim());
            }
            case "restore" -> { return ledger.activateOwnData(); }
            case "reset" -> {
                String persona = fields.get("persona");
                if (persona == null || persona.isBlank()) {
                    throw new FinanceException(400, "Reset requires a \"persona\" id.");
                }
                return ledger.resetPersona(persona.trim());
            }
            default -> throw new FinanceException(400, "Unknown persona action: " + action);
        }
    }

    private static FinanceInput input(HttpExchange exchange) throws IOException {
        return readJsonBody(exchange);
    }

    /** Shared strict JSON body reader for handlers outside this class. */
    static FinanceInput readJsonBody(HttpExchange exchange) throws IOException {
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
