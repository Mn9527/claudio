package claudio;

import claudio.model.*;
import claudio.service.WeatherService;

import java.time.Duration;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * SCHEDULER — Circadian rhythm orchestration.
 *
 * Timers:
 *   - 07:00 → Generate daily plan
 *   - Every 30 minutes → Check if a new segment should start
 *   - Segment start → Notify SSE listeners, trigger Claude for intro
 *
 * Runs on a dedicated single-thread ScheduledExecutorService.
 */
public class Scheduler {

    private static final Logger LOG = Logger.getLogger(Scheduler.class.getName());

    private final ScheduledExecutorService executor;
    private final Db db;
    private final Clause clause;
    private final ContextBuilder contextBuilder;
    private final TtsService tts;

    /** Active daily plan, reloaded each morning */
    private final AtomicReference<DailyPlan> activePlan = new AtomicReference<>();

    /** Currently playing segment */
    private final AtomicReference<Segment> currentSegment = new AtomicReference<>();

    /** SSE event callback */
    private volatile SseCallback sseCallback;

    /** Scheduled task handles for cancellation on shutdown */
    private ScheduledFuture<?> planGenTask;
    private ScheduledFuture<?> checkTask;

    public Scheduler(Db db, Clause clause, ContextBuilder contextBuilder, TtsService tts) {
        this.db = db;
        this.clause = clause;
        this.contextBuilder = contextBuilder;
        this.tts = tts;
        this.executor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "claudio-scheduler");
            t.setDaemon(true);
            return t;
        });
    }

    // ── lifecycle ──

    /** Start all scheduled tasks */
    public void start() {
        LOG.info("Scheduler starting...");

        // Schedule daily plan generation at 07:00
        long delayTo7am = delayToNext(LocalTime.of(7, 0));
        planGenTask = executor.scheduleAtFixedRate(
            this::generateDailyPlan,
            delayTo7am,
            Duration.ofHours(24).toMinutes(),
            TimeUnit.MINUTES);

        // Schedule segment check every 30 minutes
        checkTask = executor.scheduleAtFixedRate(
            this::checkSegmentTransition,
            1, // start after 1 minute
            30,
            TimeUnit.MINUTES);

        // Generate plan immediately on startup if it's after 7am
        if (LocalTime.now().isAfter(LocalTime.of(7, 0))) {
            executor.submit(this::generateDailyPlan);
        }

        LOG.info("Scheduler started. Plan generation at 07:00, check every 30 min.");
    }

    /** Graceful shutdown */
    public void stop() {
        LOG.info("Scheduler stopping...");
        if (planGenTask != null) planGenTask.cancel(false);
        if (checkTask != null) checkTask.cancel(false);
        executor.shutdown();
        try {
            if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
        LOG.info("Scheduler stopped.");
    }

    // ── scheduled tasks ──

    /** Generate the daily plan via Claude */
    void generateDailyPlan() {
        try {
            LOG.info("Generating daily plan...");
            String ctx = contextBuilder.buildForPlanGeneration();
            ClaudeOutput output = clause.generatePlan(ctx);

            if (output == null) {
                LOG.warning("Plan generation returned null");
                return;
            }

            // The plan might be in the raw response; try to get it from the "say" field
            // as Claude might return the plan JSON in the response
            // For now, create a basic plan from segments
            DailyPlan plan = new DailyPlan();
            plan.date = Db.today();
            plan.generatedAt = java.time.Instant.now().toString();
            plan.generatedBy = Config.getInstance().getDeepseekModel();

            // Parse segments from output if available
            if (output.play == null && output.say != null) {
                // Claude might have returned plan JSON inline
                try {
                    com.google.gson.Gson gson = new com.google.gson.Gson();
                    plan = gson.fromJson(output.say, DailyPlan.class);
                } catch (Exception e) {
                    LOG.fine("Plan not in direct JSON format, using parsed output");
                }
            }

            // Save to DB
            if (plan.segments != null && !plan.segments.isEmpty()) {
                db.replaceSegments(plan.date, plan.segments);
                activePlan.set(plan);
                LOG.info("Daily plan generated: " + plan.segments.size() + " segments");

                // Notify SSE listeners
                emitSse(WsMessage.planGenerated(plan));
            } else {
                LOG.warning("Generated plan has no segments");
            }
        } catch (Exception e) {
            LOG.log(Level.SEVERE, "Daily plan generation failed", e);
        }
    }

    /** Check if we should transition to the next segment */
    void checkSegmentTransition() {
        try {
            DailyPlan plan = activePlan.get();
            if (plan == null) {
                plan = db.getDailyPlan(Db.today());
                activePlan.set(plan);
            }

            if (plan == null || plan.segments == null || plan.segments.isEmpty()) {
                return;
            }

            String now = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"));
            Segment next = plan.currentSegment(now);

            if (next == null) return;

            Segment current = currentSegment.get();
            if (current != null && current.id == next.id) {
                return; // already on this segment
            }

            // Transition!
            LOG.info("Segment transition: " + next.label + " at " + next.time);
            currentSegment.set(next);

            // Emit segment-start event
            emitSse(WsMessage.segmentStart(next));

            // Optionally generate DJ intro for this segment
            executor.submit(() -> generateSegmentIntro(next));

        } catch (Exception e) {
            LOG.log(Level.WARNING, "Segment check failed", e);
        }
    }

    /** Ask LLM to generate an intro for a new segment */
    private void generateSegmentIntro(Segment segment) {
        try {
            String prompt = "时段开始了: " + segment.label + " (" + segment.mood + ")\n" +
                           "描述: " + segment.description + "\n" +
                           "请以 DJ 身份说一段开场白（60字以内），然后推荐 2 首歌。\n" +
                           "音乐风格方向: " + (segment.genre != null ? segment.genre : "任何");

            String systemPrompt = contextBuilder.buildSystemPrompt(segment);
            ClaudeOutput output = clause.ask(systemPrompt, prompt);

            if (output != null && output.say != null) {
                // Synthesize speech
                String audio = tts.synthesize(output.say);
                if (audio != null) output.audio = audio;

                // Emit to SSE
                WsMessage msg = WsMessage.djSpeaking(output.say);
                msg.data = output; // attach full output including play[]
                emitSse(msg);

                // Log plays
                if (output.play != null) {
                    for (ClaudeOutput.Play play : output.play) {
                        db.logPlay(play.id, play.title, play.artist, play.album,
                                   play.duration, play.why, output.segue);
                    }
                }

                // Save to message history
                db.saveMessage("assistant", output.say, segment.label);
            }
        } catch (Exception e) {
            LOG.log(Level.WARNING, "Segment intro generation failed", e);
        }
    }

    // ── public API ──

    /** Get current active segment (for ContextBuilder) */
    public Segment getCurrentSegment() {
        return currentSegment.get();
    }

    /** Get active daily plan */
    public DailyPlan getActivePlan() {
        DailyPlan plan = activePlan.get();
        if (plan == null) {
            plan = db.getDailyPlan(Db.today());
            activePlan.set(plan);
        }
        return plan;
    }

    /** Register SSE callback for broadcasting events */
    public void setSseCallback(SseCallback callback) {
        this.sseCallback = callback;
    }

    /** Force regenerate the daily plan now */
    public void forceRegeneratePlan() {
        executor.submit(this::generateDailyPlan);
    }

    // ── helpers ──

    private long delayToNext(LocalTime target) {
        LocalTime now = LocalTime.now();
        long nowMin = now.toSecondOfDay() / 60;
        long targetMin = target.toSecondOfDay() / 60;
        if (targetMin <= nowMin) {
            targetMin += Duration.ofHours(24).toMinutes();
        }
        return targetMin - nowMin;
    }

    private void emitSse(WsMessage msg) {
        SseCallback cb = sseCallback;
        if (cb != null) {
            try {
                cb.onEvent(msg);
            } catch (Exception e) {
                LOG.log(Level.FINE, "SSE callback failed", e);
            }
        }
    }

    /** Functional interface for SSE event emission */
    @FunctionalInterface
    public interface SseCallback {
        void onEvent(WsMessage message);
    }
}
