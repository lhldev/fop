package my.um.fop;

import com.sun.net.httpserver.HttpServer;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import my.um.fop.ai.PiHarnessService;
import my.um.fop.util.Json;

/**
 * Zero-dependency test runner verifying Json helpers, PiHarnessService,
 * pi-web-access configuration, deterministic RAG fallback, and HTTP endpoints.
 */
public class TestRunner {
    public static void main(String[] args) throws Exception {
        testJsonUtilities();
        testPiHarnessConfigurationAndFallback();
        testHttpAdviceEndpoint();
        System.out.println("ALL FOP TESTS PASSED");
    }

    private static void testJsonUtilities() {
        String payload = "{\"prompt\":\"Check PIDM\\nlimit\",\"category\":\"Savings\"}";
        assert "Check PIDM\nlimit".equals(Json.extractString(payload, "prompt")) : "Failed to extract prompt";
        assert "Savings".equals(Json.extractString(payload, "category")) : "Failed to extract category";

        String[] items = new String[] {"BNM", "PIDM", "Unused"};
        String arrJson = Json.toJsonStringArray(items, 2);
        assert "[\"BNM\",\"PIDM\"]".equals(arrJson) : "Unexpected array JSON: " + arrJson;
    }

    private static void testPiHarnessConfigurationAndFallback() {
        PiHarnessService service = new PiHarnessService(15L, "");
        assert PiHarnessService.isWebAccessConfigured("pi-config")
            : "Expected pi-config/settings.json to configure pi-web-access";
        assert !service.isApiKeyConfigured() : "Expected apiKeyConfigured=false when override is empty";

        PiHarnessService.AiAdviceResult result =
            service.ask("What is the PIDM protection limit and how does PTPTN repayment work?");
        assert PiHarnessService.MODE_OFFLINE.equals(result.getMode()) : "Expected automatic offline fallback mode";
        assert "ILMU_API_KEY is not set".equals(result.getFallbackReason())
            : "Expected automatic fallback reason ILMU_API_KEY is not set, got: "
            + result.getFallbackReason();
        assert result.isWebAccessEnabled() : "Expected webAccessEnabled=true";
        assert result.getCitationCount() > 0 : "Expected knowledge citations from knowledge/*.md";
        assert result.getAnswer().contains("250,000")
            || result.getAnswer().contains("PIDM") : "Expected PIDM details in answer: " + result.getAnswer();
    }

    private static void testHttpAdviceEndpoint() throws Exception {
        PiHarnessService service = new PiHarnessService(15L, "");
        HttpServer server = Main.startServer(0, service);
        int port = server.getAddress().getPort();
        try {
            URI uri = URI.create("http://127.0.0.1:" + port + "/api/ai/advice");
            HttpURLConnection conn = (HttpURLConnection) uri.toURL().openConnection();
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");

            byte[] reqBytes =
                "{\"prompt\":\"Explain DuitNow QR and PIDM protection\"}".getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(reqBytes);
            }

            int status = conn.getResponseCode();
            assert status == 200 : "Expected HTTP 200, got " + status;

            StringBuilder resp = new StringBuilder();
            try (BufferedReader reader =
                     new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    resp.append(line);
                }
            }
            String body = resp.toString();
            assert PiHarnessService.MODE_OFFLINE.equals(Json.extractString(body, "mode"))
                : "Unexpected mode in HTTP response: "
                + body;
            assert "ILMU_API_KEY is not set".equals(Json.extractString(body, "fallbackReason"))
                : "Unexpected fallbackReason in HTTP response: "
                + body;
            assert body.contains("\"webAccessEnabled\":true") : "Expected webAccessEnabled:true in HTTP response";

            URI healthUri = URI.create("http://127.0.0.1:" + port + "/api/health");
            HttpURLConnection healthConn = (HttpURLConnection) healthUri.toURL().openConnection();
            healthConn.setRequestMethod("GET");
            assert healthConn.getResponseCode() == 200 : "Expected HTTP 200 from /api/health";
            StringBuilder healthResp = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(
                     new InputStreamReader(healthConn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    healthResp.append(line);
                }
            }
            String healthBody = healthResp.toString();
            assert "automatic".equals(Json.extractString(healthBody, "fallbackPolicy"))
                : "Expected fallbackPolicy=automatic in /api/health: "
                + healthBody;
            assert healthBody.contains("\"apiKeyConfigured\":false")
                : "Expected apiKeyConfigured:false in /api/health: "
                + healthBody;
        } finally {
            server.stop(0);
        }
    }
}
