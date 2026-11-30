package my.um.fop.http;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;
import my.um.fop.ai.PiHarnessService;
import my.um.fop.util.Json;

/**
 * HTTP handler for /api/health and / reporting backend and Pi agent configuration status.
 */
public class HealthHandler implements HttpHandler {
    private final PiHarnessService harnessService;

    public HealthHandler(PiHarnessService harnessService) {
        this.harnessService = harnessService;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        String agentDir = PiHarnessService.resolveSetting("PI_CODING_AGENT_DIR", "pi-config");
        String model = PiHarnessService.resolveSetting("ILMU_MODEL", "ilmu/ilmu-glm-5.3");
        boolean webAccess = PiHarnessService.isWebAccessConfigured(agentDir);

        StringBuilder json = new StringBuilder(256);
        json.append("{");
        json.append("\"status\":\"ok\",");
        json.append("\"service\":\"fop-java-pi-backend\",");
        json.append("\"agentDir\":").append(Json.quote(agentDir)).append(",");
        json.append("\"model\":").append(Json.quote(model)).append(",");
        json.append("\"fallbackPolicy\":\"automatic\",");
        json.append("\"apiKeyConfigured\":").append(harnessService.isApiKeyConfigured()).append(",");
        json.append("\"webAccessExtension\":").append(webAccess);
        json.append("}");
        AiAdviceHandler.sendJson(exchange, 200, json.toString());
    }
}
