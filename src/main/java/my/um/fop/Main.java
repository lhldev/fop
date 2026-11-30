package my.um.fop;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import my.um.fop.ai.PiHarnessService;
import my.um.fop.http.AiChatHandler;
import my.um.fop.http.HealthHandler;
import my.um.fop.http.KnowledgeHandler;
import my.um.fop.service.KnowledgeRagService;

/**
 * Entry point for the FOP Malaysian Fintech & Personal Finance Harness backend.
 * Starts a multi-threaded HttpServer on 127.0.0.1:8080 connected to PiHarnessService and KnowledgeRagService.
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

        int port = parsePort(PiHarnessService.resolveSetting("FOP_PORT", "8080"), 8080);
        HttpServer server = startServer(port, harnessService, knowledgeRagService);
        System.out.println("FOP Java Backend listening on http://127.0.0.1:" + server.getAddress().getPort());
        System.out.println("  POST /api/ai/chat            -> PiHarnessService (ilmu/ilmu-glm-5.3 + MCP + pi-web-access)");
        System.out.println("  GET  /api/knowledge/search   -> KnowledgeRagService (unimplemented)");
        System.out.println("  GET  /api/knowledge/document -> KnowledgeRagService (unimplemented)");
        System.out.println("  GET  /api/health             -> Backend & Pi agent configuration status");
    }

    public static HttpServer startServer(int port, final PiHarnessService harnessService) throws IOException {
        KnowledgeRagService ragService =
            harnessService != null ? harnessService.getKnowledgeRagService() : new KnowledgeRagService();
        return startServer(port, harnessService, ragService);
    }

    public static HttpServer startServer(
        int port, final PiHarnessService harnessService, final KnowledgeRagService knowledgeRagService)
        throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        server.setExecutor(r -> new Thread(r).start());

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

    private static int parsePort(String raw, int fallback) {
        if (raw == null || raw.isEmpty()) {
            return fallback;
        }
        try {
            int parsed = Integer.parseInt(raw.trim());
            return parsed >= 0 && parsed <= 65535 ? parsed : fallback;
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }
}
