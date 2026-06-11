package claudio.handler;

import claudio.*;
import claudio.model.*;
import claudio.service.MusicService;
import com.google.gson.Gson;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;

/**
 * REST API handler — dispatches /api/* requests.
 *
 * GET  /api/now           → current snapshot
 * GET  /api/taste         → user corpus files
 * GET  /api/plan/today    → today's plan
 * POST /api/chat          → send message → {say, play[], audio?}
 * POST /api/plan/generate → force plan generation
 * GET  /api/prefs         → get preferences
 * PUT  /api/prefs         → save preferences
 * GET  /api/history       → recent chat history
 */
public class ApiHandler implements HttpHandler {

    private static final Logger LOG = Logger.getLogger(ApiHandler.class.getName());
    private static final Gson gson = new Gson();

    private final Db db;
    private final Router router;
    private final ContextBuilder contextBuilder;
    private final Clause clause;
    private final TtsService tts;
    private final MusicService musicService;
    private final Scheduler scheduler;

    public ApiHandler(Db db, Router router, ContextBuilder contextBuilder,
                      Clause clause, TtsService tts, MusicService musicService,
                      Scheduler scheduler) {
        this.db = db;
        this.router = router;
        this.contextBuilder = contextBuilder;
        this.clause = clause;
        this.tts = tts;
        this.musicService = musicService;
        this.scheduler = scheduler;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        // Add CORS headers
        addCors(exchange);

        if ("OPTIONS".equals(exchange.getRequestMethod())) {
            send(exchange, 204, "");
            return;
        }

        String path = exchange.getRequestURI().getPath();
        String method = exchange.getRequestMethod();

        // Strip query string for routing
        String routePath = path.contains("?") ? path.substring(0, path.indexOf('?')) : path;

        try {
            switch (routePath) {
                case "/api/now":           handleNow(exchange); break;
                case "/api/taste":         handleTaste(exchange); break;
                case "/api/plan/today":    handlePlanToday(exchange); break;
                case "/api/chat":          handleChat(exchange); break;
                case "/api/plan/generate": handlePlanGenerate(exchange); break;
                case "/api/prefs":         handlePrefs(exchange, method); break;
                case "/api/history":       handleHistory(exchange); break;
                case "/api/weather":       handleWeather(exchange); break;
                case "/api/song/url":      handleSongUrl(exchange); break;
                case "/api/resolve":       handleResolve(exchange); break;
                case "/api/search":        handleSearch(exchange); break;
                case "/api/debug/ncm":     handleDebugNcm(exchange); break;
                default:
                    sendJson(exchange, 404, Map.of("error", "Not found: " + path));
            }
        } catch (Exception e) {
            LOG.log(Level.WARNING, "API error for " + path, e);
            sendJson(exchange, 500, Map.of("error", e.getMessage()));
        } finally {
            db.releaseConnection();
        }
    }

    // ── handlers ──

    private void handleNow(HttpExchange exchange) throws IOException {
        var result = new java.util.HashMap<String, Object>();
        result.put("time", java.time.Instant.now().toString());
        result.put("segment", scheduler.getCurrentSegment());
        result.put("plan", scheduler.getActivePlan());
        result.put("totalPlays", db.totalPlays());
        sendJson(exchange, 200, result);
    }

    private void handleTaste(HttpExchange exchange) throws IOException {
        // Return all user corpus files as a JSON map
        var taste = new java.util.HashMap<String, String>();
        taste.put("taste", readFile("user/taste.md"));
        taste.put("routines", readFile("user/routines.md"));
        taste.put("moodRules", readFile("user/mood-rules.md"));
        taste.put("playlists", readFile("user/playlists.json"));
        sendJson(exchange, 200, taste);
    }

    private void handlePlanToday(HttpExchange exchange) throws IOException {
        DailyPlan plan = scheduler.getActivePlan();
        if (plan == null || plan.segments == null || plan.segments.isEmpty()) {
            plan = db.getDailyPlan(Db.today());
        }
        sendJson(exchange, 200, plan);
    }

    private void handleChat(HttpExchange exchange) throws IOException {
        if (!"POST".equals(exchange.getRequestMethod())) {
            sendJson(exchange, 405, Map.of("error", "Method not allowed"));
            return;
        }

        // Parse request body
        String body = readBody(exchange);
        Map<?, ?> reqMap = gson.fromJson(body, Map.class);
        String message = (String) reqMap.get("message");

        if (message == null || message.isBlank()) {
            sendJson(exchange, 400, Map.of("error", "message is required"));
            return;
        }

        // Save user message
        db.saveMessage("user", message);

        // Route intent
        Router.Intent intent = router.route(message);
        LOG.info("Routed '" + truncate(message) + "' → " + intent);

        // Handle locally if possible
        if (router.isLocal(intent)) {
            ClaudeOutput out = handleLocalIntent(intent, message);
            sendJson(exchange, 200, out);
            return;
        }

        // Build system prompt and call LLM
        Segment activeSegment = scheduler.getCurrentSegment();
        String systemPrompt = contextBuilder.buildSystemPrompt(activeSegment);
        ClaudeOutput output = clause.ask(systemPrompt, message);

        // Synthesize TTS for the "say" part
        if (output != null && output.say != null && !output.say.isBlank()) {
            String audio = tts.synthesize(output.say);
            if (audio != null) {
                output.audio = audio;
            }
            db.saveMessage("assistant", output.say, activeSegment != null ? activeSegment.label : null);
        }

        if (output == null) {
            output = new ClaudeOutput();
            output.say = "抱歉，我现在脑子有点乱，请稍后再试。";
            output.play = List.of();
            output.reason = "Claude returned null";
        }

        // Log plays
        if (output.play != null) {
            for (ClaudeOutput.Play play : output.play) {
                long tid = play.id > 0 ? play.id : 0;
                db.logPlay(tid, play.title, play.artist, play.album,
                          play.duration, play.why, output.segue);
            }
        }

        sendJson(exchange, 200, output);
    }

    private void handlePlanGenerate(HttpExchange exchange) throws IOException {
        if (!"POST".equals(exchange.getRequestMethod())) {
            sendJson(exchange, 405, Map.of("error", "Method not allowed"));
            return;
        }

        scheduler.forceRegeneratePlan();
        sendJson(exchange, 202, Map.of("status", "generating", "message", "计划正在生成中"));
    }

    private void handlePrefs(HttpExchange exchange, String method) throws IOException {
        if ("GET".equals(method)) {
            Preferences prefs = db.getPreferences();
            sendJson(exchange, 200, prefs);
        } else if ("PUT".equals(method)) {
            String body = readBody(exchange);
            Preferences prefs = gson.fromJson(body, Preferences.class);
            db.savePreferences(prefs);
            contextBuilder.invalidateCache();
            sendJson(exchange, 200, Map.of("status", "saved"));
        } else {
            sendJson(exchange, 405, Map.of("error", "Method not allowed"));
        }
    }

    private void handleHistory(HttpExchange exchange) throws IOException {
        List<String> msgs = db.recentMessages(50);
        sendJson(exchange, 200, msgs);
    }

    private void handleWeather(HttpExchange exchange) throws IOException {
        var weather = new claudio.service.WeatherService().getCurrent();
        sendJson(exchange, 200, weather);
    }

    private void handleSongUrl(HttpExchange exchange) throws IOException {
        String query = exchange.getRequestURI().getQuery();
        if (query == null || !query.startsWith("id=")) {
            sendJson(exchange, 400, Map.of("error", "Missing ?id="));
            return;
        }
        long trackId;
        try {
            trackId = Long.parseLong(query.substring(3));
        } catch (NumberFormatException e) {
            sendJson(exchange, 400, Map.of("error", "Invalid track id"));
            return;
        }

        try {
            String url = musicService.getSongUrl(trackId);
            var result = new java.util.HashMap<String, Object>();
            result.put("id", trackId);
            if (url != null) {
                result.put("url", url);
            } else {
                result.put("url", null);
                result.put("hint", "NCM API not available. Start: docker run -d -p 3000:3000 binaryify/netease_cloud_music_api");
            }
            sendJson(exchange, 200, result);
        } catch (Exception e) {
            var result = new java.util.HashMap<String, Object>();
            result.put("id", trackId);
            result.put("url", null);
            result.put("hint", "NCM API error: " + e.getMessage());
            sendJson(exchange, 200, result);
        }
    }

    /** POST /api/resolve — search NCM for playable URL by title + artist */
    private void handleResolve(HttpExchange exchange) throws IOException {
        if (!"POST".equals(exchange.getRequestMethod())) {
            sendJson(exchange, 405, Map.of("error", "POST required"));
            return;
        }
        String body = readBody(exchange);
        Map<?, ?> req = gson.fromJson(body, Map.class);
        String title = (String) req.get("title");
        String artist = (String) req.get("artist");

        if (title == null || title.isBlank()) {
            sendJson(exchange, 400, Map.of("error", "title required"));
            return;
        }

        String keyword = title + (artist != null && !artist.isBlank() ? " " + artist : "");
        LOG.info("handleResolve: searching '" + keyword + "'");
        try {
            // Search via qqmp3
            var tracks = musicService.search(keyword, 10);
            LOG.info("handleResolve: found " + tracks.size() + " tracks for '" + keyword + "'");
            if (tracks.isEmpty()) {
                var result = new java.util.HashMap<String, Object>();
                result.put("url", null);
                result.put("found", false);
                result.put("keyword", keyword);
                result.put("hint", "未找到歌曲 \"" + keyword + "\"");
                sendJson(exchange, 200, result);
                return;
            }

            // Try each track until we get a playable URL
            String url = null;
            claudio.model.Track best = null;
            for (var t : tracks) {
                url = musicService.getSongUrl(t.id);
                if (url != null) {
                    best = t;
                    break;
                }
                LOG.fine("handleResolve: no URL for " + t.id + " " + t.title + " by " + t.artist + ", trying next...");
            }

            if (best == null) {
                best = tracks.get(0);
            }

            var result = new java.util.HashMap<String, Object>();
            result.put("title", best.title);
            result.put("artist", best.artist);
            result.put("album", best.album);
            result.put("duration", best.duration);
            result.put("coverUrl", best.coverUrl);
            result.put("found", true);
            if (url != null) {
                result.put("url", url);
            } else {
                result.put("url", null);
                result.put("hint", "找到歌曲但无法获取播放链接。");
            }
            sendJson(exchange, 200, result);
        } catch (Exception e) {
            var result = new java.util.HashMap<String, Object>();
            result.put("url", null);
            result.put("found", false);
            result.put("hint", "NCM API 不可用: " + e.getMessage());
            sendJson(exchange, 200, result);
        }
    }

    /** GET /api/search?q=keyword — search songs on NCM */
    private void handleSearch(HttpExchange exchange) throws IOException {
        String query = exchange.getRequestURI().getQuery();
        if (query == null || !query.startsWith("q=")) {
            sendJson(exchange, 400, Map.of("error", "Missing ?q="));
            return;
        }
        String keyword;
        try {
            keyword = java.net.URLDecoder.decode(query.substring(2), "UTF-8");
        } catch (Exception e) {
            keyword = query.substring(2);
        }

        try {
            var tracks = musicService.search(keyword, 10);
            sendJson(exchange, 200, tracks);
        } catch (Exception e) {
            sendJson(exchange, 500, Map.of("error", e.getMessage()));
        }
    }

    /** GET /api/debug/ncm?q=keyword — raw NCM search response for debugging */
    private void handleDebugNcm(HttpExchange exchange) throws IOException {
        String q = exchange.getRequestURI().getQuery();
        if (q == null || !q.startsWith("q=")) { sendJson(exchange, 400, Map.of("error","?q=keyword")); return; }
        String keyword;
        try { keyword = java.net.URLDecoder.decode(q.substring(2), "UTF-8"); }
        catch (Exception e) { keyword = q.substring(2); }
        try {
            var url = Config.getInstance().getNcmApiBase() + "/search?keywords="
                + java.net.URLEncoder.encode(keyword, "UTF-8") + "&limit=1";
            var client = java.net.http.HttpClient.newHttpClient();
            var req = java.net.http.HttpRequest.newBuilder()
                .uri(java.net.URI.create(url))
                .header("Accept", "application/json")
                .timeout(java.time.Duration.ofSeconds(10))
                .GET().build();
            var resp = client.send(req, java.net.http.HttpResponse.BodyHandlers.ofString());
            exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
            byte[] b = resp.body().getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, b.length);
            exchange.getResponseBody().write(b);
            exchange.close();
        } catch (Exception e) {
            sendJson(exchange, 500, Map.of("error", e.getClass().getSimpleName() + ": " + e.getMessage()));
        }
    }

    // ── local intent handlers ──

    private ClaudeOutput handleLocalIntent(Router.Intent intent, String message) {
        ClaudeOutput out = new ClaudeOutput();
        out.play = List.of();

        if (intent == Router.Intent.WEATHER) {
            var weather = new claudio.service.WeatherService().getCurrent();
            out.say = "现在的天气是：" + weather.summary() + "。" +
                      "根据天气，建议听一些" + weather.moodSuggestion() + "风格的音乐。";
            out.reason = "weather lookup";
            out.segue = "";
        }

        return out;
    }

    // ── HTTP helpers ──

    private void sendJson(HttpExchange exchange, int status, Object data) throws IOException {
        String json = gson.toJson(data);
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private void send(HttpExchange exchange, int status, String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private String readBody(HttpExchange exchange) throws IOException {
        InputStream is = exchange.getRequestBody();
        return new String(is.readAllBytes(), StandardCharsets.UTF_8);
    }

    private void addCors(HttpExchange exchange) {
        exchange.getResponseHeaders().add("Access-Control-Allow-Origin", "*");
        exchange.getResponseHeaders().add("Access-Control-Allow-Methods", "GET, POST, PUT, OPTIONS");
        exchange.getResponseHeaders().add("Access-Control-Allow-Headers", "Content-Type");
    }

    private String readFile(String path) {
        try {
            java.nio.file.Path p = java.nio.file.Paths.get(path);
            if (!java.nio.file.Files.exists(p)) {
                p = java.nio.file.Paths.get("claudio", path);
            }
            if (java.nio.file.Files.exists(p)) {
                return java.nio.file.Files.readString(p);
            }
        } catch (IOException e) {
            LOG.log(Level.FINE, "Could not read " + path, e);
        }
        return "";
    }

    private static String truncate(String s) {
        return s.length() > 80 ? s.substring(0, 80) + "..." : s;
    }

}
