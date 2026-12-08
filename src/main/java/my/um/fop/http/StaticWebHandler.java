package my.um.fop.http;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * HTTP handler that serves the two-tab web GUI (src/main/resources/web) on "/" so a
 * browser opening http://127.0.0.1:8080 gets index.html instead of the JSON health payload.
 * Non-API GET requests that do not map to a web asset fall back to HealthHandler.
 *
 * Zero FOP-rule constructs: no java.util collections, no var, file bytes are read into
 * plain byte[] arrays via FileInputStream (never Files.readAllLines).
 */
public class StaticWebHandler implements HttpHandler {
    private static final String WEB_DIR = "src/main/resources/web";
    private final HttpHandler fallbackHandler;

    public StaticWebHandler(HttpHandler fallbackHandler) {
        this.fallbackHandler = fallbackHandler;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod();
        String path = exchange.getRequestURI().getPath();
        if (path == null) {
            path = "/";
        }
        if (path.contains("..")) {
            AiChatHandler.sendJson(exchange, 404, "{\"error\":\"NotFound\",\"message\":\"Invalid path\"}");
            return;
        }

        String asset = resolveAssetName(path);
        if (asset != null && "GET".equalsIgnoreCase(method)) {
            byte[] bytes = readWebAsset(asset);
            if (bytes != null) {
                exchange.getResponseHeaders().set("Content-Type", contentTypeFor(asset));
                exchange.sendResponseHeaders(200, bytes.length);
                OutputStream out = exchange.getResponseBody();
                out.write(bytes);
                out.flush();
                out.close();
                return;
            }
        }

        // Non-asset or non-GET requests keep the previous behavior (JSON status page).
        fallbackHandler.handle(exchange);
    }

    /**
     * Maps a request path to a web asset file name, or null when the path is not a
     * servable GUI asset (API paths, unknown files, etc.).
     */
    private static String resolveAssetName(String path) {
        if ("/".equals(path) || "/index.html".equals(path) || "/index.htm".equals(path)) {
            return "index.html";
        }
        if (!path.startsWith("/api/")) {
            String name = path.substring(1);
            for (int i = 0; i < name.length(); i++) {
                char c = name.charAt(i);
                boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || c == '.' || c == '-' || c == '_' || c == '/';
                if (!ok) {
                    return null;
                }
            }
            return name;
        }
        return null;
    }

    /**
     * Reads a web asset from disk (relative "src/main/resources/web") and falls back to the
     * classpath resource ("web/...") for run layouts where the source tree is absent.
     * Returns null when the asset cannot be found (caller then falls back to HealthHandler).
     */
    private static byte[] readWebAsset(String assetName) throws IOException {
        File file = new File(WEB_DIR, assetName);
        if (file.isFile()) {
            FileInputStream in = new FileInputStream(file);
            try {
                return readAllBytes(in);
            } finally {
                in.close();
            }
        }
        InputStream res = StaticWebHandler.class.getClassLoader().getResourceAsStream("web/" + assetName);
        if (res != null) {
            try {
                return readAllBytes(res);
            } finally {
                res.close();
            }
        }
        return null;
    }

    /**
     * Reads a stream fully into a manually resized byte[] (no java.util collections).
     */
    private static byte[] readAllBytes(InputStream in) throws IOException {
        byte[] data = new byte[0];
        byte[] chunk = new byte[8192];
        int total = 0;
        int read = in.read(chunk);
        while (read > 0) {
            if (total + read > data.length) {
                int newLen = data.length == 0 ? 8192 : data.length;
                while (newLen < total + read) {
                    newLen = newLen * 2;
                }
                byte[] bigger = new byte[newLen];
                for (int i = 0; i < total; i++) {
                    bigger[i] = data[i];
                }
                data = bigger;
            }
            for (int i = 0; i < read; i++) {
                data[total + i] = chunk[i];
            }
            total += read;
            read = in.read(chunk);
        }
        byte[] exact = new byte[total];
        for (int i = 0; i < total; i++) {
            exact[i] = data[i];
        }
        return exact;
    }

    private static String contentTypeFor(String assetName) {
        String lower = assetName.toLowerCase(java.util.Locale.ROOT);
        if (lower.endsWith(".html") || lower.endsWith(".htm")) {
            return "text/html; charset=utf-8";
        }
        if (lower.endsWith(".css")) {
            return "text/css; charset=utf-8";
        }
        if (lower.endsWith(".js")) {
            return "application/javascript; charset=utf-8";
        }
        if (lower.endsWith(".svg")) {
            return "image/svg+xml";
        }
        if (lower.endsWith(".json")) {
            return "application/json; charset=utf-8";
        }
        if (lower.endsWith(".webmanifest")) {
            return "application/manifest+json; charset=utf-8";
        }
        if (lower.endsWith(".png")) {
            return "image/png";
        }
        if (lower.endsWith(".ico")) {
            return "image/x-icon";
        }
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) {
            return "image/jpeg";
        }
        if (lower.endsWith(".webp")) {
            return "image/webp";
        }
        if (lower.endsWith(".woff2")) {
            return "font/woff2";
        }
        return "application/octet-stream";
    }
}
