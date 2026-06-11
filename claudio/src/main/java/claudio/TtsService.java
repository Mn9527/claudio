package claudio;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * TTS — Text-to-Speech via Fish Audio API.
 * Caches generated MP3 files locally to avoid re-synthesizing the same text.
 *
 * Cache location: cache/tts/<md5hash>.mp3
 *
 * Fallback: if Fish API is unavailable, returns null (frontend shows text only).
 */
public class TtsService {

    private static final Logger LOG = Logger.getLogger(TtsService.class.getName());

    private final HttpClient http;
    private final Config config;
    private final Path cacheDir;

    /** Fish Audio TTS API endpoint */
    private static final String FISH_API_URL = "https://api.fish.audio/v1/tts";

    public TtsService() {
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .build();
        this.config = Config.getInstance();
        this.cacheDir = Paths.get("cache", "tts");
        try {
            Files.createDirectories(cacheDir);
        } catch (IOException e) {
            LOG.log(Level.WARNING, "Cannot create TTS cache directory", e);
        }
    }

    /**
     * Synthesize speech for the given text.
     *
     * @param text  Text to speak (Chinese + English mixed supported)
     * @return base64-encoded MP3 data, or null if TTS is unavailable
     */
    public String synthesize(String text) {
        if (text == null || text.isBlank()) return null;

        String apiKey = config.getFishApiKey();
        if (apiKey == null || apiKey.isEmpty()) {
            LOG.fine("No FISH_API_KEY configured, TTS disabled");
            return null;
        }

        // Check cache first
        Path cached = cacheFile(text);
        if (Files.exists(cached)) {
            try {
                byte[] bytes = Files.readAllBytes(cached);
                LOG.fine("TTS cache hit: " + cached.getFileName());
                return Base64.getEncoder().encodeToString(bytes);
            } catch (IOException e) {
                LOG.log(Level.FINE, "Failed to read TTS cache", e);
            }
        }

        // Call Fish Audio API
        try {
            byte[] audio = callFishApi(text);
            if (audio == null || audio.length == 0) {
                LOG.warning("Fish Audio returned empty response");
                return null;
            }

            // Cache to disk
            Files.write(cached, audio);
            LOG.info("TTS synthesized and cached: " + text.substring(0, Math.min(text.length(), 40)));

            return Base64.getEncoder().encodeToString(audio);

        } catch (IOException | InterruptedException e) {
            LOG.log(Level.WARNING, "TTS synthesis failed", e);
            return null;
        }
    }

    /**
     * Synthesize and save to file. Returns the file path, or null.
     */
    public Path synthesizeToFile(String text) {
        if (text == null || text.isBlank()) return null;

        String apiKey = config.getFishApiKey();
        if (apiKey == null || apiKey.isEmpty()) return null;

        Path cached = cacheFile(text);
        if (Files.exists(cached)) return cached;

        try {
            byte[] audio = callFishApi(text);
            if (audio == null || audio.length == 0) return null;
            Files.write(cached, audio);
            return cached;
        } catch (IOException | InterruptedException e) {
            LOG.log(Level.WARNING, "TTS to file failed", e);
            return null;
        }
    }

    // ── Fish Audio API call ──

    private byte[] callFishApi(String text) throws IOException, InterruptedException {
        String voiceId = config.getFishVoiceId();

        // Build request body
        JsonObject body = new JsonObject();
        body.addProperty("text", text);
        body.addProperty("voice_id", voiceId);
        body.addProperty("format", "mp3");
        // Fish Audio-specific parameters
        body.addProperty("speed", 1.0);
        body.addProperty("volume", 1.0);

        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(FISH_API_URL))
                .timeout(Duration.ofSeconds(30))
                .header("Authorization", "Bearer " + config.getFishApiKey())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build();

        HttpResponse<byte[]> resp = http.send(req, HttpResponse.BodyHandlers.ofByteArray());

        if (resp.statusCode() == 200) {
            return resp.body();
        } else {
            String responseBody = new String(resp.body());
            LOG.warning("Fish Audio API returned " + resp.statusCode() + ": " + responseBody);
            return null;
        }
    }

    // ── caching ──

    private Path cacheFile(String text) {
        String hash = md5(text);
        return cacheDir.resolve(hash + ".mp3");
    }

    private static String md5(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] digest = md.digest(input.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            // MD5 is guaranteed to exist
            return Integer.toHexString(input.hashCode());
        }
    }

    /** Check if a cached file exists for this text */
    public boolean isCached(String text) {
        return Files.exists(cacheFile(text));
    }

    /** Get the cached audio file path if it exists */
    public Path getCachedFile(String text) {
        Path p = cacheFile(text);
        return Files.exists(p) ? p : null;
    }
}
