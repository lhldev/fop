package my.um.fop;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.File;
import java.net.InetSocketAddress;
import java.util.Scanner;
import java.util.UUID;
import my.um.fop.cli.BankMenu;
import my.um.fop.ai.PiHarnessService;
import my.um.fop.http.AiChatHandler;
import my.um.fop.http.AssistantHandler;
import my.um.fop.http.HealthHandler;
import my.um.fop.http.FinanceHandler;
import my.um.fop.service.AssistantService;
import my.um.fop.service.LedgerService;
import my.um.fop.http.KnowledgeHandler;
import my.um.fop.http.StaticWebHandler;
import my.um.fop.service.KnowledgeRagService;
import my.um.fop.util.ConfigService;

/**
 * Entry point for the FOP Malaysian Fintech & Personal Finance Harness backend.
 * Starts a multi-threaded HttpServer connected to PiHarnessService and KnowledgeRagService.
 * With {@code --bank-menu} it also runs the Scanner text menu in the same JVM, sharing one LedgerService with the server.
 */
public class Main {
    public static void main(String[] args) throws IOException {
        KnowledgeRagService knowledgeRagService = new KnowledgeRagService();
        PiHarnessService harnessService = new PiHarnessService(90L, null, knowledgeRagService);

        // Support one-shot CLI query: java ... my.um.fop.Main --chat "prompt"
        if (args != null && args.length >= 2 && ("--chat".equals(args[0]) || "--ask".equals(args[0]))) {
            PiHarnessService.AiChatResult result = harnessService.chat(args[1]);
            System.out.println(result.toJson());
            return;
        }

        String configuredToken = PiHarnessService.resolveSetting("FOP_OFFICER_TOKEN", null);
        String officerToken = configuredToken != null ? configuredToken : UUID.randomUUID().toString();
        boolean bankMenu = args != null && args.length >= 1 && "--bank-menu".equals(args[0]);
        LedgerService menuLedger = null;
        HttpServer server;
        if (bankMenu) {
            String dataDirectory = PiHarnessService.resolveSetting("FOP_DATA_DIR", "data");
            menuLedger = new LedgerService(new File(dataDirectory));
            server = startServer(harnessService, knowledgeRagService, officerToken, menuLedger);
        } else {
            server = startServer(harnessService, knowledgeRagService, officerToken);
        }
        System.out.println("FOP Java Backend started on port " + server.getAddress().getPort());
        if (configuredToken == null) {
            System.out.println("  Bank officer token for this run: " + officerToken);
        } else {
            System.out.println("  Bank officer token: set from FOP_OFFICER_TOKEN");
        }
        System.out.println("  POST /api/ai/chat            -> PiHarnessService (ilmu/ilmu-glm-5.3 + MCP + pi-web-access)");
        System.out.println("  GET  /api/knowledge/search   -> KnowledgeRagService (Java keyword RAG over knowledge/*.md)");
        System.out.println("  GET  /api/knowledge/document -> KnowledgeRagService (Java keyword RAG over knowledge/*.md)");
        System.out.println("  GET  /api/health             -> Backend & Pi agent configuration status");
        System.out.println("  /api/accounts, /api/transactions, /api/budgets -> ledger CRUD (accounts also: deposit, withdraw, statement)");
        System.out.println("  /api/payments, /api/payees, /api/loans       -> bills, DuitNow payees, loan apply/approve/pay");
        System.out.println("  POST /api/interest          -> monthly savings interest (officer token)");
        System.out.println("  GET  /api/analytics/summary  -> AnalyticsService aggregation for the visualizer");
        System.out.println("  Config file: " + ConfigService.getConfigFilePath()
            + " (override with FOP_CONFIG_FILE; env vars take precedence)"
            + (ConfigService.getFileLoadError() != null ? " [load error: " + ConfigService.getFileLoadError() + "]" : ""));
        if (bankMenu) {
            try {
                new BankMenu(new Scanner(System.in), menuLedger, officerToken).run();
            } finally {
                server.stop(0);
            }
        }
    }

    public static HttpServer startServer(final PiHarnessService harnessService) throws IOException {
        KnowledgeRagService ragService =
            harnessService != null ? harnessService.getKnowledgeRagService() : new KnowledgeRagService();
        return startServer(harnessService, ragService);
    }

    public static HttpServer startServer(
        final PiHarnessService harnessService, final KnowledgeRagService knowledgeRagService)
        throws IOException {
        return startServer(harnessService, knowledgeRagService, null);
    }

    private static HttpServer startServer(PiHarnessService harnessService, KnowledgeRagService knowledgeRagService,
                                          String officerToken) throws IOException {
        String dataDirectory = PiHarnessService.resolveSetting("FOP_DATA_DIR", "data");
        return startServer(harnessService, knowledgeRagService, officerToken, new LedgerService(new File(dataDirectory)));
    }

    /** Starts the server on an existing ledger, so the text menu and HTTP clients share the same state. */
    private static HttpServer startServer(PiHarnessService harnessService, KnowledgeRagService knowledgeRagService,
                                          String officerToken, LedgerService ledger) throws IOException {
        String bindAddress = PiHarnessService.resolveSetting("FOP_BIND_ADDRESS", "127.0.0.1");
        String dataDirectory = PiHarnessService.resolveSetting("FOP_DATA_DIR", "data");
        InetSocketAddress address = new InetSocketAddress(bindAddress, Integer.getInteger("fop.port", 8080));
        return startServer(harnessService, knowledgeRagService, officerToken, ledger, new File(dataDirectory), address);
    }

    static HttpServer startServer(PiHarnessService harnessService, KnowledgeRagService knowledgeRagService,
                                  String officerToken, LedgerService ledger, File dataDirectory,
                                  InetSocketAddress address) throws IOException {
        AssistantService assistantService = new AssistantService(dataDirectory, ledger);
        ledger.attachAssistant(assistantService);
        ledger.attachDirector(new my.um.fop.service.DemoDirectorService(ledger));
        FinanceHandler finance = new FinanceHandler(ledger, officerToken);
        HttpServer server = HttpServer.create(address, 0);
        server.setExecutor(r -> new Thread(r).start());
        for (String route : new String[] {"accounts", "transactions", "budgets", "analytics/summary",
                "analytics/safe-to-spend-bills", "transactions/expense-preview", "bills",
                "bills/payment-preview",
                "system/persistence-status", "system/reload", "system/personas",
                "system/personas/director", "system/personas/director/approve",
                "system/personas/director/reject", "system/personas/director/log",
                "payments", "payees", "loans", "interest", "goals"}) {
            server.createContext("/api/" + route, finance);
        }

        AssistantHandler assistantHandler = new AssistantHandler(assistantService);
        server.createContext("/api/assistant", assistantHandler);

        AiChatHandler chatHandler = new AiChatHandler(harnessService, ledger);
        server.createContext("/api/ai/chat", chatHandler);

        KnowledgeHandler knowledgeHandler = new KnowledgeHandler(knowledgeRagService);
        server.createContext("/api/knowledge/search", knowledgeHandler);
        server.createContext("/api/knowledge/document", knowledgeHandler);

        HealthHandler healthHandler = new HealthHandler(harnessService);
        server.createContext("/api/health", healthHandler);
        server.createContext("/", new StaticWebHandler(healthHandler));

        server.start();
        return server;
    }
}
