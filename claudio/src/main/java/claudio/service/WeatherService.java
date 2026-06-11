package claudio.service;

import claudio.Config;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Fetches current weather from OpenWeather API.
 * Used by ContextBuilder to inject environmental context into Claude's prompt.
 */
public class WeatherService {

    private static final Logger LOG = Logger.getLogger(WeatherService.class.getName());

    private final HttpClient http;
    private final Config config;

    // Cache: weather doesn't change that fast
    private WeatherInfo cached;
    private long cacheTime;
    private static final long CACHE_TTL_MS = 10 * 60 * 1000; // 10 minutes

    public WeatherService() {
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
        this.config = Config.getInstance();
    }

    /** Get current weather, using cache if fresh enough */
    public WeatherInfo getCurrent() {
        if (cached != null && System.currentTimeMillis() - cacheTime < CACHE_TTL_MS) {
            return cached;
        }
        try {
            cached = fetch();
            cacheTime = System.currentTimeMillis();
        } catch (Exception e) {
            LOG.log(Level.WARNING, "Weather fetch failed, using cached", e);
        }
        return cached != null ? cached : WeatherInfo.UNKNOWN;
    }

    private WeatherInfo fetch() throws IOException, InterruptedException {
        String apiKey = config.getWeatherApiKey();
        if (apiKey == null || apiKey.isEmpty()) {
            LOG.fine("No WEATHER_API_KEY configured, weather unavailable");
            return WeatherInfo.UNKNOWN;
        }

        String url = String.format(
            "https://api.openweathermap.org/data/2.5/weather?lat=%s&lon=%s&appid=%s&units=metric&lang=zh_cn",
            config.getLat(), config.getLon(), apiKey);

        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(10))
                .GET()
                .build();

        HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() != 200) {
            LOG.warning("Weather API returned " + resp.statusCode());
            return WeatherInfo.UNKNOWN;
        }

        return parseResponse(resp.body());
    }

    private WeatherInfo parseResponse(String body) {
        try {
            JsonObject root = JsonParser.parseString(body).getAsJsonObject();
            JsonObject main = root.getAsJsonObject("main");
            JsonArray weather = root.getAsJsonArray("weather");
            JsonObject w = weather.get(0).getAsJsonObject();
            JsonObject wind = root.getAsJsonObject("wind");

            WeatherInfo info = new WeatherInfo();
            info.temp = main.get("temp").getAsDouble();
            info.feelsLike = main.get("feels_like").getAsDouble();
            info.humidity = main.get("humidity").getAsInt();
            info.condition = w.get("description").getAsString();
            info.icon = w.get("icon").getAsString();
            info.windSpeed = wind.get("speed").getAsDouble();
            info.cityName = root.get("name").getAsString();
            return info;
        } catch (Exception e) {
            LOG.log(Level.WARNING, "Failed to parse weather response", e);
            return WeatherInfo.UNKNOWN;
        }
    }

    /** Weather data object */
    public static class WeatherInfo {
        public double temp;
        public double feelsLike;
        public int humidity;
        public String condition;      // e.g. "晴", "多云", "小雨"
        public String icon;           // OpenWeather icon code
        public double windSpeed;
        public String cityName;

        public static final WeatherInfo UNKNOWN = new WeatherInfo();

        static {
            UNKNOWN.temp = 20;
            UNKNOWN.feelsLike = 20;
            UNKNOWN.humidity = 50;
            UNKNOWN.condition = "未知";
            UNKNOWN.icon = "01d";
            UNKNOWN.windSpeed = 0;
            UNKNOWN.cityName = "Unknown";
        }

        /** Human-readable summary for context injection */
        public String summary() {
            return String.format("%s天气%s，温度%.0f°C，体感%.0f°C，湿度%d%%",
                cityName, condition, temp, feelsLike, humidity);
        }

        /** Suggested mood from weather */
        public String moodSuggestion() {
            if (condition.contains("雨")) return "cozy";
            if (condition.contains("雪")) return "dreamy";
            if (condition.contains("晴")) return "bright";
            if (condition.contains("云")) return "mellow";
            if (temp > 35) return "cool";
            if (temp < 5) return "warm";
            return "neutral";
        }

        @Override
        public String toString() {
            return summary();
        }
    }
}
