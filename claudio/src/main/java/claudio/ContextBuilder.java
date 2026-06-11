package claudio;

import claudio.model.DailyPlan;
import claudio.model.Preferences;
import claudio.model.Segment;
import claudio.service.CalendarService;
import claudio.service.WeatherService;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * CONTEXT — Assembles the system prompt from 5 context fragments.
 *
 * Fragments:
 *   1. DJ Persona (prompts/dj-persona.md)
 *   2. User Taste (user/taste.md + mood-rules.md)
 *   3. User Routines (user/routines.md)
 *   4. Environment (weather + calendar + time)
 *   5. Current State (active segment + recent plays + history)
 *
 * The user message is NOT included — it's passed separately to the LLM
 * as a user-role message in the chat completion API.
 */
public class ContextBuilder {

    private static final Logger LOG = Logger.getLogger(ContextBuilder.class.getName());

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");

    private final Db db;
    private final WeatherService weather;
    private final CalendarService calendar;

    // Cached file contents (re-read on change)
    private String personaCache;
    private String tasteCache;
    private String routinesCache;
    private String moodRulesCache;

    public ContextBuilder(Db db) {
        this.db = db;
        this.weather = new WeatherService();
        this.calendar = new CalendarService();
    }

    /**
     * Build the system prompt for chat completion.
     * Contains persona + taste + routines + environment + current state + output format.
     * Does NOT include the user message — that goes as a separate chat message.
     */
    public String buildSystemPrompt() {
        return buildSystemPrompt(null);
    }

    /**
     * Build system prompt with an active segment hint.
     */
    public String buildSystemPrompt(Segment activeSegment) {
        StringBuilder ctx = new StringBuilder();

        // Fragment 1: DJ Persona
        ctx.append(loadPersona()).append("\n\n");

        // Fragment 2: User Taste
        ctx.append(loadTaste()).append("\n\n");

        // Fragment 3: Routines
        ctx.append(loadRoutines()).append("\n\n");

        // Fragment 4: Environment
        ctx.append(buildEnvironment()).append("\n\n");

        // Fragment 5: Current State
        ctx.append(buildCurrentState(activeSegment)).append("\n\n");

        // Output instruction (goes in system prompt for chat models)
        ctx.append(buildOutputInstruction());

        return ctx.toString();
    }

    /**
     * Legacy: returns system prompt. User message should be passed separately
     * to Clause.ask(systemPrompt, userMessage).
     */
    public String build(String userMessage) {
        return buildSystemPrompt(null);
    }

    /**
     * Legacy: returns system prompt with segment hint.
     */
    public String build(String userMessage, Segment activeSegment) {
        return buildSystemPrompt(activeSegment);
    }

    /**
     * Build the system prompt specifically for daily plan generation.
     */
    public String buildForPlanGeneration() {
        StringBuilder ctx = new StringBuilder();

        ctx.append(loadPersona()).append("\n\n");
        ctx.append(loadTaste()).append("\n\n");
        ctx.append(loadRoutines()).append("\n\n");
        ctx.append(buildEnvironment()).append("\n\n");

        ctx.append("## 任务：生成今日电台节目计划\n\n");
        ctx.append("请根据以上用户信息、当前环境和时间，为今天设计一份电台节目单。\n");
        ctx.append("一天分为 4-6 个时段（segment），每个时段约 30-60 分钟。\n");
        ctx.append("每个时段包含：时间、名称、情绪标签、音乐风格方向、DJ 串词主题。\n\n");

        ctx.append("请以 JSON 格式输出节目单：\n");
        ctx.append("{\n");
        ctx.append("  \"date\": \"YYYY-MM-DD\",\n");
        ctx.append("  \"greeting\": \"开场问候语\",\n");
        ctx.append("  \"weatherSummary\": \"天气带来的心情\",\n");
        ctx.append("  \"overarchingMood\": \"今日主情绪\",\n");
        ctx.append("  \"segments\": [\n");
        ctx.append("    {\"time\": \"07:30\", \"label\": \"早安唤醒\", \"mood\": \"energetic\", ");
        ctx.append("\"description\": \"...\", \"genre\": \"pop\", \"durationMinutes\": 30}\n");
        ctx.append("  ]\n");
        ctx.append("}\n");

        return ctx.toString();
    }

    // ── fragment builders ──

    private String loadPersona() {
        if (personaCache == null) {
            personaCache = readFile("prompts/dj-persona.md");
        }
        return personaCache;
    }

    private String loadTaste() {
        if (tasteCache == null) {
            tasteCache = readFile("user/taste.md");
        }
        if (moodRulesCache == null) {
            moodRulesCache = readFile("user/mood-rules.md");
        }
        return tasteCache + "\n\n" + moodRulesCache;
    }

    private String loadRoutines() {
        if (routinesCache == null) {
            routinesCache = readFile("user/routines.md");
        }
        return routinesCache;
    }

    private String buildEnvironment() {
        StringBuilder env = new StringBuilder();
        env.append("当前时间: ").append(calendar.todayChinese())
           .append(" ").append(LocalTime.now().format(TIME_FMT)).append("\n");
        env.append("天气: ").append(weather.getCurrent().summary()).append("\n");
        env.append("日历: ").append(calendar.todaySummary()).append("\n");

        Preferences prefs = db.getPreferences();
        env.append("DJ名称: ").append(prefs.djName).append("\n");
        env.append("用户语言偏好: ").append(prefs.language).append("\n");

        return env.toString();
    }

    private String buildCurrentState(Segment activeSegment) {
        StringBuilder state = new StringBuilder();

        if (activeSegment != null) {
            state.append("当前时段: ").append(activeSegment.label)
                 .append(" (").append(activeSegment.mood).append(")\n");
            state.append("时段描述: ").append(activeSegment.description).append("\n");
        }

        DailyPlan plan = db.getDailyPlan(Db.today());
        if (plan != null && plan.segments != null && !plan.segments.isEmpty()) {
            state.append("今日节目单:\n");
            for (Segment seg : plan.segments) {
                String marker = (activeSegment != null && seg.id == activeSegment.id) ? " ← 当前" : "";
                state.append("  ").append(seg.time).append(" ").append(seg.label)
                     .append(" [").append(seg.mood).append("]").append(marker).append("\n");
            }
        }

        List<String> recent = db.recentMessages(10);
        if (!recent.isEmpty()) {
            state.append("最近对话:\n");
            for (String msg : recent) {
                state.append("  ").append(msg).append("\n");
            }
        }

        List<Long> recentIds = db.recentlyPlayedIds(20);
        if (!recentIds.isEmpty()) {
            state.append("最近播放的歌曲ID(避免重复): ");
            state.append(recentIds.toString()).append("\n");
        }

        return state.toString();
    }

    private String buildOutputInstruction() {
        return "请以严格 JSON 格式回复，不要包含 markdown 代码块标记。\n" +
               "格式: {\"say\": \"DJ要说的话\", \"play\": [{\"title\": \"准确的歌名\", " +
               "\"artist\": \"准确的歌手名\", \"why\": \"选歌理由\"}], " +
               "\"reason\": \"推荐逻辑简述\", \"segue\": \"转场描述\"}\n" +
               "如果用户只是聊天没有要歌，play 可以为空数组。\n" +
               "重要: title 和 artist 必须使用真实的歌曲名称，不要编造。\n" +
               "say 字段请用中文，保持 DJ 人格风格。";
    }

    /** Reload cached file contents (called when user modifies taste/routines) */
    public void invalidateCache() {
        personaCache = null;
        tasteCache = null;
        routinesCache = null;
        moodRulesCache = null;
    }

    private String readFile(String relativePath) {
        Path[] candidates = {
            Paths.get(relativePath),
            Paths.get("claudio", relativePath)
        };
        for (Path p : candidates) {
            if (Files.exists(p)) {
                try {
                    return Files.readString(p);
                } catch (IOException e) {
                    LOG.log(Level.WARNING, "Failed to read " + p, e);
                }
            }
        }
        LOG.warning("File not found: " + relativePath);
        return "(未找到文件: " + relativePath + ")";
    }
}
