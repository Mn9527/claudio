package claudio;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Reads .env file and provides typed configuration access.
 * Values can be overridden by system properties or OS environment variables.
 */
public class Config {

    private static final Logger LOG = Logger.getLogger(Config.class.getName());

    private final Map<String, String> props = new HashMap<>();

    // ── known keys ──
    public static final String PORT              = "PORT";
    public static final String DEEPSEEK_API_KEY  = "DEEPSEEK_API_KEY";
    public static final String DEEPSEEK_BASE_URL = "DEEPSEEK_BASE_URL";
    public static final String DEEPSEEK_MODEL    = "DEEPSEEK_MODEL";
    public static final String FISH_API_KEY      = "FISH_API_KEY";
    public static final String FISH_VOICE_ID     = "FISH_VOICE_ID";
    public static final String WEATHER_API_KEY   = "WEATHER_API_KEY";
    public static final String NCM_API_BASE      = "NCM_API_BASE";
    public static final String LAT               = "LAT";
    public static final String LON               = "LON";
    public static final String CITY              = "CITY";
    public static final String DB_PATH           = "DB_PATH";
    public static final String LOG_LEVEL         = "LOG_LEVEL";

    // ── defaults ──
    private static final Map<String, String> DEFAULTS = new HashMap<>();
    static {
        DEFAULTS.put(PORT,              "31337");
        DEFAULTS.put(DEEPSEEK_API_KEY,  "");
        DEFAULTS.put(DEEPSEEK_BASE_URL, "https://api.deepseek.com/v1");
        DEFAULTS.put(DEEPSEEK_MODEL,    "deepseek-chat");
        DEFAULTS.put(FISH_VOICE_ID,     "7f92f8afb8ec43bf81429cc1c9199cb1");
        DEFAULTS.put(NCM_API_BASE,      "https://www.qqmp3.vip");
        DEFAULTS.put(LAT,               "31.2304");
        DEFAULTS.put(LON,               "121.4737");
        DEFAULTS.put(CITY,              "Shanghai");
        DEFAULTS.put(DB_PATH,           "claudio.db");
        DEFAULTS.put(LOG_LEVEL,         "INFO");
    }

    private static Config INSTANCE;

    private Config() {
        loadDotEnv();
        applySystemOverrides();
    }

    /** Singleton accessor */
    public static synchronized Config getInstance() {
        if (INSTANCE == null) {
            INSTANCE = new Config();
        }
        return INSTANCE;
    }

    /** Primary constructor for testing or explicit path */
    public static synchronized Config load(Path dotEnvPath) {
        INSTANCE = new Config();
        if (Files.exists(dotEnvPath)) {
            INSTANCE.loadDotEnv(dotEnvPath);
        }
        INSTANCE.applySystemOverrides();
        return INSTANCE;
    }

    // ── public accessors ──

    public int getPort()                { return getInt(PORT); }
    public String getDeepseekApiKey()   { return get(DEEPSEEK_API_KEY); }
    public String getDeepseekBaseUrl()  { return get(DEEPSEEK_BASE_URL); }
    public String getDeepseekModel()    { return get(DEEPSEEK_MODEL); }
    public String getFishApiKey()       { return get(FISH_API_KEY); }
    public String getFishVoiceId()      { return get(FISH_VOICE_ID); }
    public String getWeatherApiKey()    { return get(WEATHER_API_KEY); }
    public String getNcmApiBase()       { return get(NCM_API_BASE); }
    public double getLat()              { return getDouble(LAT); }
    public double getLon()              { return getDouble(LON); }
    public String getCity()             { return get(CITY); }
    public String getDbPath()           { return get(DB_PATH); }
    public Level getLogLevel()          { return Level.parse(get(LOG_LEVEL)); }

    public String get(String key) {
        return props.getOrDefault(key, DEFAULTS.getOrDefault(key, ""));
    }

    public int getInt(String key) {
        try { return Integer.parseInt(get(key)); }
        catch (NumberFormatException e) { return 0; }
    }

    public double getDouble(String key) {
        try { return Double.parseDouble(get(key)); }
        catch (NumberFormatException e) { return 0.0; }
    }

    public boolean has(String key) {
        String v = props.get(key);
        return v != null && !v.isEmpty();
    }

    // ── loading ──

    private void loadDotEnv() {
        // Look for .env in working directory, then project root
        Path[] candidates = {
            Paths.get(".env"),
            Paths.get("claudio", ".env"),
            Paths.get(System.getProperty("user.dir"), ".env")
        };
        for (Path p : candidates) {
            if (Files.exists(p)) {
                loadDotEnv(p);
                return;
            }
        }
        LOG.info("No .env file found, using defaults");
    }

    private void loadDotEnv(Path path) {
        try {
            for (String line : Files.readAllLines(path)) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                int eq = line.indexOf('=');
                if (eq < 0) continue;
                String key = line.substring(0, eq).trim();
                String value = line.substring(eq + 1).trim();
                // Strip surrounding quotes if present
                if (value.length() >= 2) {
                    char first = value.charAt(0);
                    char last = value.charAt(value.length() - 1);
                    if ((first == '"' && last == '"') || (first == '\'' && last == '\'')) {
                        value = value.substring(1, value.length() - 1);
                    }
                }
                props.put(key, value);
            }
            LOG.info("Loaded config from " + path);
        } catch (IOException e) {
            LOG.log(Level.WARNING, "Failed to read .env: " + path, e);
        }
    }

    /** System properties and env vars override .env values */
    private void applySystemOverrides() {
        for (String key : DEFAULTS.keySet()) {
            String sysVal = System.getProperty(key);
            if (sysVal != null && !sysVal.isEmpty()) {
                props.put(key, sysVal);
            } else {
                String envVal = System.getenv(key);
                if (envVal != null && !envVal.isEmpty()) {
                    props.put(key, envVal);
                }
            }
        }
    }
}
