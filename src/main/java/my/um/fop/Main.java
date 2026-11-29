package my.um.fop;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import my.um.fop.ai.PiHarnessService;
import my.um.fop.http.AiAdviceHandler;
import my.um.fop.util.Json;

/**
 * Entry point for the FOP Malaysian Fintech & Personal Finance Harness backend.
 * Starts a multi-threaded HttpServer on 0.0.0.0:8080 connected to
 * PiHarnessService.
 */
public class Main {
    public static void main(String[] args) throws IOException {
        PiHarnessService harnessService = new PiHarnessService();

        // Support one-shot CLI query: java ... my.um.fop.Main --ask "prompt"
        if (args != null && args.length >= 2 && "--ask".equals(args[0])) {
            PiHarnessService.AiAdviceResult result =
                harnessService.ask(args[1], null);
            System.out.println(result.toJson());
            return;
        }

        int port =
            parsePort(PiHarnessService.resolveSetting("FOP_PORT", "8080"), 8080);
        HttpServer server = startServer(port, harnessService);
        System.out.println("FOP Java Backend listening on http://0.0.0.0:" + server.getAddress().getPort());
        System.out.println("  POST /api/ai/advice  -> PiHarnessService "
            + "(ilmu/ilmu-glm-5.3 + MCP + pi-web-access)");
        System.out.println(
            "  GET  /api/health     -> Backend & Pi agent configuration status");
    }

    public static HttpServer startServer(int port,
        final PiHarnessService harnessService)
        throws IOException {
        HttpServer server =
            HttpServer.create(new InetSocketAddress("0.0.0.0", port), 0);
        server.setExecutor(r -> new Thread(r).start());

        AiAdviceHandler adviceHandler = new AiAdviceHandler(harnessService);
        server.createContext("/api/ai/advice", adviceHandler);

        HttpHandler statusHandler = new HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                String agentDir =
                    PiHarnessService.resolveSetting("PI_CODING_AGENT_DIR", "pi-config");
                String model =
                    PiHarnessService.resolveSetting("ILMU_MODEL", "ilmu/ilmu-glm-5.3");
                String mode = PiHarnessService.resolveSetting("ILMU_MODE", "auto");
                boolean webAccess = PiHarnessService.isWebAccessConfigured(agentDir);

                StringBuilder json = new StringBuilder(256);
                json.append("{");
                json.append("\"status\":\"ok\",");
                json.append("\"service\":\"fop-java-pi-backend\",");
                json.append("\"agentDir\":").append(Json.quote(agentDir)).append(",");
                json.append("\"model\":").append(Json.quote(model)).append(",");
                json.append("\"configuredMode\":").append(Json.quote(mode)).append(",");
                json.append("\"webAccessExtension\":").append(webAccess);
                json.append("}");
                AiAdviceHandler.sendJson(exchange, 200, json.toString());
            }
        };
        server.createContext("/api/health", statusHandler);
        server.createContext("/", statusHandler);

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
