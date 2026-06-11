package claudio;

import claudio.handler.ApiHandler;
import claudio.handler.SseHandler;
import claudio.service.MusicService;
import com.sun.net.httpserver.HttpContext;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Bootstrap the HTTP server using JDK built-in HttpServer (com.sun.net.httpserver).
 *
 * Routes:
 *   /api/*    → ApiHandler
 *   /stream   → SseHandler (SSE)
 *   /*        → Static file handler (public/ directory)
 */
public class HttpServerBootstrap {

    private static final Logger LOG = Logger.getLogger(HttpServerBootstrap.class.getName());

    private static final Map<String, String> MIME_TYPES = Map.ofEntries(
        Map.entry("html", "text/html; charset=utf-8"),
        Map.entry("css",  "text/css; charset=utf-8"),
        Map.entry("js",   "application/javascript; charset=utf-8"),
        Map.entry("json", "application/json; charset=utf-8"),
        Map.entry("png",  "image/png"),
        Map.entry("jpg",  "image/jpeg"),
        Map.entry("jpeg", "image/jpeg"),
        Map.entry("gif",  "image/gif"),
        Map.entry("svg",  "image/svg+xml"),
        Map.entry("ico",  "image/x-icon"),
        Map.entry("mp3",  "audio/mpeg"),
        Map.entry("wav",  "audio/wav"),
        Map.entry("ogg",  "audio/ogg"),
        Map.entry("woff", "font/woff"),
        Map.entry("woff2","font/woff2"),
        Map.entry("map",  "application/json")
    );

    private final HttpServer server;
    private final SseHandler sseHandler;

    public HttpServerBootstrap(int port, ApiHandler apiHandler, SseHandler sseHandler) throws IOException {
        this.sseHandler = sseHandler;
        this.server = HttpServer.create(new InetSocketAddress(port), 0);

        // Use a thread pool for concurrent requests
        server.setExecutor(Executors.newFixedThreadPool(
            Runtime.getRuntime().availableProcessors() * 2));

        // Register routes
        server.createContext("/api/", apiHandler);
        server.createContext("/stream", sseHandler);
        server.createContext("/", new StaticFileHandler());

        LOG.info("HTTP server configured on port " + port);
    }

    public void start() {
        server.start();
        LOG.info("Claudio HTTP server started on " + server.getAddress());
    }

    public void stop() {
        server.stop(3);
        sseHandler.closeAll();
        LOG.info("HTTP server stopped");
    }

    public SseHandler getSseHandler() {
        return sseHandler;
    }

    // ── static file handler ──

    static class StaticFileHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            String path = exchange.getRequestURI().getPath();

            // Default to index.html for root
            if ("/".equals(path)) path = "/index.html";

            // Security: prevent directory traversal
            if (path.contains("..")) {
                sendError(exchange, 403, "Forbidden");
                return;
            }

            // Resolve file in public/ directory
            Path file = Paths.get("public", path);
            if (!Files.exists(file)) {
                // Try claudio/public/ for when running from parent dir
                file = Paths.get("claudio", "public", path);
            }

            if (!Files.exists(file) || Files.isDirectory(file)) {
                // SPA fallback: serve index.html for unknown paths
                file = Paths.get("public", "index.html");
                if (!Files.exists(file)) {
                    file = Paths.get("claudio", "public", "index.html");
                }
                if (!Files.exists(file)) {
                    sendError(exchange, 404, "Not found");
                    return;
                }
            }

            // Determine content type
            String fileName = file.getFileName().toString();
            String ext = fileName.substring(fileName.lastIndexOf('.') + 1).toLowerCase();
            String contentType = MIME_TYPES.getOrDefault(ext, "application/octet-stream");

            // Serve file
            byte[] bytes = Files.readAllBytes(file);
            exchange.getResponseHeaders().set("Content-Type", contentType);
            // Never cache — always fetch latest (important for app.js updates)
            exchange.getResponseHeaders().set("Cache-Control", "no-cache, no-store, must-revalidate");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        }

        private void sendError(HttpExchange exchange, int code, String msg) throws IOException {
            byte[] bytes = ("{\"error\":\"" + msg + "\"}").getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(code, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        }
    }
}
