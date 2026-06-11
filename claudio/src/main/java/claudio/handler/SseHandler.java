package claudio.handler;

import claudio.model.WsMessage;
import com.google.gson.Gson;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;

/**
 * SSE (Server-Sent Events) handler — /stream endpoint.
 *
 * Maintains a list of active SSE connections and broadcasts events to all.
 * Format: text/event-stream with "data: <json>\n\n" frames.
 *
 * Events:
 *   - heartbeat        every 30s keepalive
 *   - now-playing      track change
 *   - dj-speaking      DJ is about to talk
 *   - segment-start    new segment begins
 *   - plan-generated   daily plan was created
 *   - error            something went wrong
 */
public class SseHandler implements HttpHandler, claudio.Scheduler.SseCallback {

    private static final Logger LOG = Logger.getLogger(SseHandler.class.getName());
    private static final Gson gson = new Gson();

    /** Active SSE connections */
    private final List<SseConnection> connections = new CopyOnWriteArrayList<>();

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        if (!"GET".equals(exchange.getRequestMethod())) {
            exchange.sendResponseHeaders(405, -1);
            exchange.close();
            return;
        }

        // SSE headers
        exchange.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-cache");
        exchange.getResponseHeaders().set("Connection", "keep-alive");
        exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        exchange.sendResponseHeaders(200, 0); // chunked encoding

        OutputStream out = exchange.getResponseBody();
        SseConnection conn = new SseConnection(exchange, out);
        connections.add(conn);

        LOG.fine("SSE client connected, total: " + connections.size());

        // Send initial heartbeat
        conn.send(WsMessage.heartbeat("connected"));

        // Keep-alive loop (blocks until client disconnects)
        try {
            while (conn.isOpen()) {
                Thread.sleep(30000);
                conn.send(WsMessage.heartbeat("alive"));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException e) {
            // Client disconnected
            LOG.fine("SSE client disconnected: " + e.getMessage());
        } finally {
            connections.remove(conn);
            try { conn.close(); } catch (IOException ignored) {}
            LOG.fine("SSE client removed, total: " + connections.size());
        }
    }

    /** Broadcast an event to all connected SSE clients */
    @Override
    public void onEvent(WsMessage message) {
        broadcast(message);
    }

    public void broadcast(WsMessage message) {
        if (connections.isEmpty()) return;
        String sse = message.toSse();
        for (SseConnection conn : connections) {
            try {
                conn.sendRaw(sse);
            } catch (IOException e) {
                LOG.fine("Failed to send to SSE client, removing");
                connections.remove(conn);
                try { conn.close(); } catch (IOException ignored) {}
            }
        }
    }

    /** Number of connected clients */
    public int connectionCount() {
        return connections.size();
    }

    /** Close all connections (shutdown) */
    public void closeAll() {
        for (SseConnection conn : connections) {
            try { conn.close(); } catch (IOException ignored) {}
        }
        connections.clear();
    }

    // ── inner class ──

    private static class SseConnection {
        private final HttpExchange exchange;
        private final OutputStream out;
        private volatile boolean open = true;

        SseConnection(HttpExchange exchange, OutputStream out) {
            this.exchange = exchange;
            this.out = out;
        }

        synchronized void send(WsMessage msg) throws IOException {
            if (!open) throw new IOException("Connection closed");
            String sse = msg.toSse();
            out.write(sse.getBytes(StandardCharsets.UTF_8));
            out.flush();
        }

        synchronized void sendRaw(String sse) throws IOException {
            if (!open) throw new IOException("Connection closed");
            out.write(sse.getBytes(StandardCharsets.UTF_8));
            out.flush();
        }

        boolean isOpen() {
            return open;
        }

        synchronized void close() throws IOException {
            open = false;
            try {
                out.close();
            } catch (IOException ignored) {}
            exchange.close();
        }
    }
}
