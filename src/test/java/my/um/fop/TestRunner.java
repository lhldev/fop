package my.um.fop;

import com.sun.net.httpserver.HttpServer;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import my.um.fop.ai.PiHarnessService;
import my.um.fop.service.KnowledgeRagService;
import my.um.fop.util.Json;

/**
 * Zero-dependency test runner verifying Json helpers, KnowledgeRagService,
 * PiHarnessService, pi-web-access configuration, and HTTP endpoints.
 */
public class TestRunner {
    public static void main(String[] args) throws Exception {
        testJsonUtilities();
        testKnowledgeRagServiceUnimplemented();
        testPiHarnessConfigurationAndFallback();
        testHttpEndpoints();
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

    private static void testKnowledgeRagServiceUnimplemented() {
        KnowledgeRagService ragService = new KnowledgeRagService();
        assert KnowledgeRagService.UNIMPLEMENTED.equals(ragService.getFallbackAnswer("PIDM"))
            : "Expected unimplemented fallback answer";
        assert ragService.getFallbackCitations("PIDM").length == 0 : "Expected empty fallback citations";

        String searchJson = ragService.searchKnowledge("PIDM", 5, "PIDM-ASNB");
        assert KnowledgeRagService.UNIMPLEMENTED.equals(Json.extractString(searchJson, "status"))
            : "Expected status=unimplemented in searchKnowledge JSON: "
            + searchJson;
        assert KnowledgeRagService.UNIMPLEMENTED.equals(Json.extractString(searchJson, "message"))
            : "Expected message=unimplemented in searchKnowledge JSON: "
            + searchJson;

        String docJson = ragService.getDocument("pidm_asnb_savings.md", "1");
        assert KnowledgeRagService.UNIMPLEMENTED.equals(Json.extractString(docJson, "status"))
            : "Expected status=unimplemented in getDocument JSON: "
            + docJson;
        assert KnowledgeRagService.UNIMPLEMENTED.equals(Json.extractString(docJson, "message"))
            : "Expected message=unimplemented in getDocument JSON: "
            + docJson;
    }

    private static void testPiHarnessConfigurationAndFallback() {
        PiHarnessService service = new PiHarnessService(15L, "");
        assert PiHarnessService.isWebAccessConfigured("pi-config")
            : "Expected pi-config/settings.json to configure pi-web-access";
        assert !service.isApiKeyConfigured() : "Expected apiKeyConfigured=false when override is empty";

        PiHarnessService.AiChatResult result =
            service.chat("What is the PIDM protection limit and how does PTPTN repayment work?");
        assert PiHarnessService.MODE_OFFLINE.equals(result.getMode()) : "Expected automatic offline fallback mode";
        assert "ILMU_API_KEY is not set".equals(result.getFallbackReason())
            : "Expected automatic fallback reason ILMU_API_KEY is not set, got: "
            + result.getFallbackReason();
        assert result.isWebAccessEnabled() : "Expected webAccessEnabled=true";
        assert result.getCitationCount() == 0 : "Expected 0 citations when Java RAG is unimplemented";
        assert KnowledgeRagService.UNIMPLEMENTED.equals(result.getAnswer())
            : "Expected unimplemented answer, got: "
            + result.getAnswer();
    }

    private static boolean isServerAlreadyRunning() {
        try {
            URI healthUri = URI.create("http://127.0.0.1:8080/api/health");
            HttpURLConnection conn = (HttpURLConnection) healthUri.toURL().openConnection();
            conn.setConnectTimeout(500);
            conn.setReadTimeout(500);
            conn.setRequestMethod("GET");
            return conn.getResponseCode() == 200;
        } catch (Exception ex) {
            return false;
        }
    }

    private static void testHttpEndpoints() throws Exception {
        PiHarnessService service = new PiHarnessService(15L, "");
        HttpServer server = null;
        if (!isServerAlreadyRunning()) {
            server = Main.startServer(service);
        }
        try {
            if (server != null) {
                URI uri = URI.create("http://127.0.0.1:8080/api/ai/chat");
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

                String body = readBody(conn);
                assert PiHarnessService.MODE_OFFLINE.equals(Json.extractString(body, "mode"))
                    : "Unexpected mode in HTTP response: "
                    + body;
                assert "ILMU_API_KEY is not set".equals(Json.extractString(body, "fallbackReason"))
                    : "Unexpected fallbackReason in HTTP response: "
                    + body;
                assert KnowledgeRagService.UNIMPLEMENTED.equals(Json.extractString(body, "answer"))
                    : "Expected answer=unimplemented in HTTP response: "
                    + body;
                assert body.contains("\"webAccessEnabled\":true") : "Expected webAccessEnabled:true in HTTP response";
            }

            URI searchUri =
                URI.create("http://127.0.0.1:8080/api/knowledge/search?query=PIDM&limit=3");
            HttpURLConnection searchConn = (HttpURLConnection) searchUri.toURL().openConnection();
            searchConn.setRequestMethod("GET");
            assert searchConn.getResponseCode() == 200 : "Expected HTTP 200 from /api/knowledge/search";
            String searchBody = readBody(searchConn);
            assert KnowledgeRagService.UNIMPLEMENTED.equals(Json.extractString(searchBody, "status"))
                : "Expected status=unimplemented from /api/knowledge/search: "
                + searchBody;
            assert KnowledgeRagService.UNIMPLEMENTED.equals(Json.extractString(searchBody, "message"))
                : "Expected message=unimplemented from /api/knowledge/search: "
                + searchBody;
            assert "PIDM".equals(Json.extractString(searchBody, "query"))
                : "Expected query=PIDM from /api/knowledge/search: "
                + searchBody;

            URI docUri = URI.create(
                "http://127.0.0.1:8080/api/knowledge/document?filename=pidm_asnb_savings.md");
            HttpURLConnection docConn = (HttpURLConnection) docUri.toURL().openConnection();
            docConn.setRequestMethod("GET");
            assert docConn.getResponseCode() == 200 : "Expected HTTP 200 from /api/knowledge/document";
            String docBody = readBody(docConn);
            assert KnowledgeRagService.UNIMPLEMENTED.equals(Json.extractString(docBody, "status"))
                : "Expected status=unimplemented from /api/knowledge/document: "
                + docBody;
            assert KnowledgeRagService.UNIMPLEMENTED.equals(Json.extractString(docBody, "message"))
                : "Expected message=unimplemented from /api/knowledge/document: "
                + docBody;
            assert "pidm_asnb_savings.md".equals(Json.extractString(docBody, "filename"))
                : "Expected filename=pidm_asnb_savings.md from /api/knowledge/document: "
                + docBody;

            URI healthUri = URI.create("http://127.0.0.1:8080/api/health");
            HttpURLConnection healthConn = (HttpURLConnection) healthUri.toURL().openConnection();
            healthConn.setRequestMethod("GET");
            assert healthConn.getResponseCode() == 200 : "Expected HTTP 200 from /api/health";
            String healthBody = readBody(healthConn);
            assert "automatic".equals(Json.extractString(healthBody, "fallbackPolicy"))
                : "Expected fallbackPolicy=automatic in /api/health: "
                + healthBody;
            if (server != null) {
                assert healthBody.contains("\"apiKeyConfigured\":false")
                    : "Expected apiKeyConfigured:false in /api/health: "
                    + healthBody;
            }
        } finally {
            if (server != null) {
                server.stop(0);
            }
        }
    }

    private static String readBody(HttpURLConnection conn) throws Exception {
        StringBuilder resp = new StringBuilder();
        try (BufferedReader reader =
                 new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                resp.append(line);
            }
        }
        return resp.toString();
    }
}
