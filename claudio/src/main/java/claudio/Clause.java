package claudio;

import claudio.model.ClaudeOutput;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * CLAUSE — LLM adapter via HTTP API (OpenAI-compatible).
 *
 * Calls DeepSeek (or any OpenAI-compatible endpoint) with system + user messages.
 * Parses the JSON response body and extracts ClaudeOutput.
 *
 * Timeout: 30 seconds for normal queries, 60 for plan generation.
 */
public class Clause {

    private static final Logger LOG = Logger.getLogger(Clause.class.getName());

    private final HttpClient http;
    private final Config config;
    private final Gson gson;

    public Clause() {
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
        this.config = Config.getInstance();
        this.gson = new Gson();
    }

    /**
     * Send a system prompt + user message to the LLM and parse the response.
     *
     * @param systemPrompt  Assembled system context (persona + taste + env + state)
     * @param userMessage   The user's query
     * @return parsed ClaudeOutput, or a fallback error output
     */
    public ClaudeOutput ask(String systemPrompt, String userMessage) {
        return ask(systemPrompt, userMessage, 30);
    }

    /**
     * Send with configurable timeout.
     */
    public ClaudeOutput ask(String systemPrompt, String userMessage, int timeoutSeconds) {
        try {
            String apiKey = config.getDeepseekApiKey();
            if (apiKey == null || apiKey.isEmpty()) {
                LOG.severe("DEEPSEEK_API_KEY not configured. Set it in .env or as environment variable.");
                return fallbackOutput("抱歉，AI 引擎未配置。请在 .env 中设置 DEEPSEEK_API_KEY。");
            }

            String model = config.getDeepseekModel();
            String baseUrl = config.getDeepseekBaseUrl();
            String url = baseUrl + "/chat/completions";

            // Build messages array
            JsonArray messages = new JsonArray();

            JsonObject sysMsg = new JsonObject();
            sysMsg.addProperty("role", "system");
            sysMsg.addProperty("content", systemPrompt);
            messages.add(sysMsg);

            JsonObject userMsg = new JsonObject();
            userMsg.addProperty("role", "user");
            userMsg.addProperty("content", userMessage);
            messages.add(userMsg);

            // Build request body
            JsonObject body = new JsonObject();
            body.addProperty("model", model);
            body.add("messages", messages);
            body.addProperty("temperature", 0.7);
            body.addProperty("max_tokens", 2048);

            String jsonBody = gson.toJson(body);
            LOG.fine("DeepSeek request: " + jsonBody.substring(0, Math.min(200, jsonBody.length())) + "...");

            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(timeoutSeconds))
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                    .build();

            HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());

            if (resp.statusCode() != 200) {
                LOG.warning("DeepSeek API returned " + resp.statusCode() + ": " + truncate(resp.body()));
                return fallbackOutput("抱歉，AI 引擎返回了错误 (HTTP " + resp.statusCode() + ")。请稍后再试。");
            }

            String content = extractContent(resp.body());
            if (content == null || content.isEmpty()) {
                LOG.warning("Empty content from DeepSeek response: " + truncate(resp.body()));
                return fallbackOutput("抱歉，AI 引擎返回了空内容。请稍后再试。");
            }

            LOG.info("DeepSeek response: " + truncate(content));

            return parseResponse(content);

        } catch (IOException e) {
            LOG.log(Level.SEVERE, "DeepSeek API call failed (network)", e);
            return fallbackOutput("抱歉，无法连接到 AI 引擎：" + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            LOG.log(Level.WARNING, "DeepSeek API call interrupted");
            return fallbackOutput("抱歉，请求被中断了。");
        }
    }

    /**
     * Legacy compatibility — single-string context (used by plan generation).
     * Treats the whole string as the system prompt.
     */
    public ClaudeOutput ask(String systemPrompt) {
        return ask(systemPrompt, "请开始。", 60);
    }

    /**
     * Generate a daily plan. Uses longer timeout.
     */
    public ClaudeOutput generatePlan(String planSystemPrompt) {
        return ask(planSystemPrompt, "请为今天生成完整的电台节目单。", 60);
    }

    // ── response parsing ──

    /**
     * Extract the "content" field from a chat completion response.
     * Format: {"choices":[{"message":{"content":"..."}}]}
     */
    static String extractContent(String responseBody) {
        try {
            JsonObject root = JsonParser.parseString(responseBody).getAsJsonObject();
            JsonArray choices = root.getAsJsonArray("choices");
            if (choices == null || choices.size() == 0) return null;
            JsonObject first = choices.get(0).getAsJsonObject();
            JsonObject message = first.getAsJsonObject("message");
            if (message == null) return null;
            return message.get("content").getAsString();
        } catch (Exception e) {
            LOG.log(Level.WARNING, "Failed to extract content from response", e);
            return null;
        }
    }

    ClaudeOutput parseResponse(String raw) {
        try {
            // Find the last complete JSON object in the output
            String json = extractLastJson(raw);
            if (json == null) {
                LOG.warning("No JSON found in LLM response: " + truncate(raw));
                // Treat the entire response as "say" text
                ClaudeOutput out = new ClaudeOutput();
                out.say = raw.trim();
                out.play = List.of();
                out.reason = "parsed from plain text";
                out.segue = "";
                return out;
            }

            return gson.fromJson(json, ClaudeOutput.class);
        } catch (Exception e) {
            LOG.log(Level.WARNING, "Failed to parse LLM JSON response", e);
            ClaudeOutput out = new ClaudeOutput();
            out.say = raw.trim();
            out.play = List.of();
            out.reason = "JSON parse failed: " + e.getMessage();
            out.segue = "";
            return out;
        }
    }

    /**
     * Extract the last valid JSON object from mixed output.
     * LLMs sometimes emit markdown, thinking tokens, or other text
     * before/after the actual JSON response.
     */
    static String extractLastJson(String text) {
        if (text == null || text.isEmpty()) return null;

        // Remove markdown code fences
        String cleaned = text
            .replaceAll("```json\\s*", "")
            .replaceAll("```\\s*", "");

        // Find outermost { } pairs
        List<Integer> starts = new ArrayList<>();
        int depth = 0;
        int bestStart = -1, bestEnd = -1;

        for (int i = 0; i < cleaned.length(); i++) {
            char c = cleaned.charAt(i);
            if (c == '{') {
                if (depth == 0) starts.add(i);
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0 && !starts.isEmpty()) {
                    bestStart = starts.get(starts.size() - 1);
                    bestEnd = i + 1;
                }
                if (depth < 0) depth = 0;
            }
        }

        if (bestStart >= 0 && bestEnd > bestStart) {
            String candidate = cleaned.substring(bestStart, bestEnd);
            try {
                JsonParser.parseString(candidate);
                return candidate;
            } catch (Exception e) {
                for (int i = starts.size() - 1; i >= 0; i--) {
                    int s = starts.get(i);
                    for (int j = bestEnd - 1; j > s; j--) {
                        if (cleaned.charAt(j) == '}') {
                            String shorter = cleaned.substring(s, j + 1);
                            try {
                                JsonParser.parseString(shorter);
                                return shorter;
                            } catch (Exception ignored) {}
                        }
                    }
                }
            }
        }

        return null;
    }

    private ClaudeOutput fallbackOutput(String say) {
        ClaudeOutput out = new ClaudeOutput();
        out.say = say;
        out.play = List.of();
        out.reason = "fallback";
        out.segue = "";
        out.autoPlay = false;
        return out;
    }

    private static String truncate(String s) {
        if (s == null) return "null";
        return s.length() > 300 ? s.substring(0, 300) + "..." : s;
    }

    /** No-op for HTTP-based adapter (no subprocess or temp files to clean) */
    public void cleanup() {}
}
