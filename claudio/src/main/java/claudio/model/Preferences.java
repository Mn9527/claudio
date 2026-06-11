package claudio.model;

/**
 * User preferences stored in SQLite.
 * Controls DJ personality, volume, auto-play behavior, and notification settings.
 */
public class Preferences {

    // DJ personality tuning
    public String djName = "Claudio";
    public String voiceStyle = "warm";       // warm, crisp, dramatic, chill
    public String language = "zh-CN";        // primary language
    public boolean bilingual = true;         // mix Chinese and English

    // Music preferences
    public int songsPerBlock = 3;            // how many tracks per segment
    public boolean allowExplicit = false;
    public String[] favoriteGenres = {"pop", "electronic", "r&b"};
    public String[] blockedGenres = {};
    public int volumeDiscovery = 30;         // % of new/unheard tracks to mix in

    // Playback
    public int defaultVolume = 70;            // 0-100
    public boolean autoPlay = true;           // auto-play when a segment starts
    public boolean fadeBetweenTracks = true;  // cross-fade
    public int fadeDurationMs = 3000;

    // Schedule
    public String wakeTime = "07:00";
    public String sleepTime = "23:00";
    public boolean weekendMode = true;        // different schedule on weekends

    // Notifications
    public boolean notifySegmentStart = true;
    public boolean notifyTrackChange = false;

    public Preferences() {}

    /** Return a JSON string for the prefs table */
    public String toJson() {
        return new com.google.gson.Gson().toJson(this);
    }

    /** Parse from JSON string stored in DB */
    public static Preferences fromJson(String json) {
        if (json == null || json.isEmpty()) return new Preferences();
        return new com.google.gson.Gson().fromJson(json, Preferences.class);
    }
}
