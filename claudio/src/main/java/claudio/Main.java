package claudio;

import claudio.handler.ApiHandler;
import claudio.handler.SseHandler;
import claudio.service.MusicService;

import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Claudio — Personal AI Radio DJ
 * Main entry point: init DB → wire components → start server → register shutdown hook.
 *
 * Usage:
 *   java -jar claudio.jar           (reads .env from working dir)
 *   java -jar claudio.jar --port=9090
 */
public class Main {

    private static final Logger LOG = Logger.getLogger(Main.class.getName());

    public static void main(String[] args) {
        try {
            // Parse CLI args (simple --key=value format)
            for (String arg : args) {
                if (arg.startsWith("--")) {
                    String[] kv = arg.substring(2).split("=", 2);
                    if (kv.length == 2) {
                        System.setProperty(kv[0].toUpperCase(), kv[1]);
                    }
                }
            }

            // Load configuration
            Config config = Config.getInstance();
            LOG.setLevel(config.getLogLevel());
            LOG.info("╔══════════════════════════════════════╗");
            LOG.info("║   Claudio Personal AI Radio DJ      ║");
            LOG.info("║   v1.0.0 — Your local music mind    ║");
            LOG.info("╚══════════════════════════════════════╝");
            LOG.info("Starting Claudio...");
            LOG.info("Port: " + config.getPort());
            LOG.info("DB: " + config.getDbPath());
            LOG.info("LLM: " + config.getDeepseekModel() + " @ " + config.getDeepseekBaseUrl());

            // Initialize database
            Db db = new Db(config.getDbPath());
            LOG.info("Database ready");

            // Initialize services
            MusicService musicService = new MusicService();
            Router router = new Router();
            ContextBuilder contextBuilder = new ContextBuilder(db);
            Clause clause = new Clause();
            TtsService tts = new TtsService();

            // Initialize SSE handler (doubles as SseCallback)
            SseHandler sseHandler = new SseHandler();

            // Initialize scheduler
            Scheduler scheduler = new Scheduler(db, clause, contextBuilder, tts);
            scheduler.setSseCallback(sseHandler);

            // Initialize API handler
            ApiHandler apiHandler = new ApiHandler(
                db, router, contextBuilder, clause, tts, musicService, scheduler);

            // Bootstrap HTTP server
            HttpServerBootstrap bootstrap = new HttpServerBootstrap(
                config.getPort(), apiHandler, sseHandler);

            // Start scheduler (daily plan + segment timer)
            scheduler.start();

            // Start HTTP server
            bootstrap.start();

            LOG.info("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━");
            LOG.info("  Claudio is live!");
            LOG.info("  Open http://localhost:" + config.getPort());
            LOG.info("  SSE stream: http://localhost:" + config.getPort() + "/stream");
            LOG.info("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━");

            // Graceful shutdown hook
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                LOG.info("Shutting down Claudio...");
                scheduler.stop();
                bootstrap.stop();
                clause.cleanup();
                LOG.info("Goodbye! ♪");
            }, "claudio-shutdown"));

            // Keep main thread alive
            Thread.currentThread().join();

        } catch (Exception e) {
            LOG.log(Level.SEVERE, "Failed to start Claudio", e);
            System.exit(1);
        }
    }
}
