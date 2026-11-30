package my.um.fop;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import my.um.fop.ai.PiHarnessService;
import my.um.fop.exception.CorruptedDataFileException;
import my.um.fop.http.AiChatHandler;
import my.um.fop.http.BankHandler;
import my.um.fop.http.HealthHandler;
import my.um.fop.http.KnowledgeHandler;
import my.um.fop.http.PaymentLoanHandler;
import my.um.fop.service.AccountService;
import my.um.fop.service.BankService;
import my.um.fop.service.KnowledgeRagService;
import my.um.fop.service.LoanService;
import my.um.fop.service.PaymentService;
import my.um.fop.service.StatementService;
import my.um.fop.service.TransactionService;

/**
 * Entry point for the FOP Malaysian Fintech & Personal Finance Harness backend.
 * Starts a multi-threaded HttpServer connected to PiHarnessService and KnowledgeRagService.
 */
public class Main {
    public static void main(String[] args) throws IOException {
        KnowledgeRagService knowledgeRagService = new KnowledgeRagService();
        PiHarnessService harnessService = new PiHarnessService(90L, null, knowledgeRagService);

        // Support interactive CLI menu: java ... my.um.fop.Main --bank-menu
        if (args != null && args.length >= 1 && "--bank-menu".equals(args[0])) {
            my.um.fop.cli.BankMenu.start();
            return;
        }

        // Support one-shot CLI query: java ... my.um.fop.Main --chat "prompt"
        if (args != null && args.length >= 2 && ("--chat".equals(args[0]) || "--ask".equals(args[0]))) {
            PiHarnessService.AiChatResult result = harnessService.chat(args[1]);
            System.out.println(result.toJson());
            return;
        }

        startServer(harnessService, knowledgeRagService);
        System.out.println("FOP Java Backend started");
        System.out.println("  POST /api/ai/chat            -> PiHarnessService (ilmu/ilmu-glm-5.3 + MCP + pi-web-access)");
        System.out.println("  GET  /api/knowledge/search   -> KnowledgeRagService (Java keyword RAG over knowledge/*.md)");
        System.out.println("  GET  /api/knowledge/document -> KnowledgeRagService (Java keyword RAG over knowledge/*.md)");
        System.out.println("  GET  /api/health             -> Backend & Pi agent configuration status");
        System.out.println("  /api/accounts, /api/transactions       -> BankHandler (accounts & transactions)");
        System.out.println("  /api/payments, /api/payees, /api/loans -> PaymentLoanHandler (payments & loans)");
        System.out.println("  CLI: --bank-menu             -> Interactive FOP Mock Bank menu");
    }

    public static HttpServer startServer(final PiHarnessService harnessService) throws IOException {
        KnowledgeRagService ragService =
            harnessService != null ? harnessService.getKnowledgeRagService() : new KnowledgeRagService();
        return startServer(harnessService, ragService);
    }

    public static HttpServer startServer(
        final PiHarnessService harnessService, final KnowledgeRagService knowledgeRagService)
        throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("0.0.0.0", 8080), 0);
        server.setExecutor(r -> new Thread(r).start());

        BankService core;
        try {
            core = BankService.fromEnvironment();
        } catch (CorruptedDataFileException e) {
            throw new IOException(e.getMessage());
        }
        AccountService accountService = new AccountService(core);
        TransactionService transactionService = new TransactionService(core);
        PaymentService paymentService = new PaymentService(core);
        LoanService loanService = new LoanService(core);
        StatementService statementService = new StatementService(core, transactionService);

        BankHandler bankHandler = new BankHandler(accountService, transactionService, statementService);
        server.createContext("/api/accounts", bankHandler);
        server.createContext("/api/transactions", bankHandler);

        PaymentLoanHandler paymentLoanHandler = new PaymentLoanHandler(paymentService, loanService);
        server.createContext("/api/payments", paymentLoanHandler);
        server.createContext("/api/payees", paymentLoanHandler);
        server.createContext("/api/loans", paymentLoanHandler);

        AiChatHandler chatHandler = new AiChatHandler(harnessService);
        server.createContext("/api/ai/chat", chatHandler);

        KnowledgeHandler knowledgeHandler = new KnowledgeHandler(knowledgeRagService);
        server.createContext("/api/knowledge/search", knowledgeHandler);
        server.createContext("/api/knowledge/document", knowledgeHandler);

        HealthHandler healthHandler = new HealthHandler(harnessService);
        server.createContext("/api/health", healthHandler);
        server.createContext("/", healthHandler);

        server.start();
        return server;
    }
}
