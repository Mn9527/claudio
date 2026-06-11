package claudio.service;

import claudio.Config;
import claudio.model.Track;
import com.google.gson.*;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.lang.reflect.Type;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Music source client for qqmp3.vip (米兔音乐).
 *
 * Endpoints:
 *   GET /api/songs.php?type=search&keyword=...  — search songs
 *   GET /api/songs.php?type=new                  — new songs
 *   GET /api/songs.php                           — hot songs
 *   GET /api/kw.php?rid={id}&type=json&level=exhigh — get playable URL + lyrics
 *
 * No login/cookie required — much simpler than NCM.
 */
public class MusicService {

    private static final Logger LOG = Logger.getLogger(MusicService.class.getName());

    private final HttpClient http;
    private final Gson gson;
    private final String baseUrl;

    public MusicService() {
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
        this.gson = new Gson();
        this.baseUrl = Config.getInstance().getNcmApiBase();
    }

    // ── search ──

    /** Search tracks by keyword. Returns up to `limit` results. */
    public List<Track> search(String keyword, int limit) throws IOException, InterruptedException {
        String url = baseUrl + "/api/songs.php?type=search&keyword=" + urlEncode(keyword);
        JsonObject resp = get(url);
        if (resp == null) return Collections.emptyList();

        JsonArray data = resp.getAsJsonArray("data");
        if (data == null) return Collections.emptyList();

        List<Track> tracks = new ArrayList<>();
        for (JsonElement e : data) {
            Track t = parseTrack(e.getAsJsonObject());
            if (t != null) {
                tracks.add(t);
                if (tracks.size() >= limit) break;
            }
        }
        return tracks;
    }

    // ── song URL ──

    /** Get playable URL for a track by its rid. Level: exhigh/standard/lossless */
    public String getSongUrl(long trackId, String level) throws IOException, InterruptedException {
        String url = baseUrl + "/api/kw.php?rid=" + trackId + "&type=json&level=" + level;
        JsonObject resp = get(url);
        if (resp == null) return null;

        JsonObject data = resp.getAsJsonObject("data");
        if (data == null) return null;

        JsonElement urlEl = data.get("url");
        return urlEl != null && !urlEl.isJsonNull() ? urlEl.getAsString() : null;
    }

    /** Convenience: get exhigh quality URL */
    public String getSongUrl(long trackId) throws IOException, InterruptedException {
        return getSongUrl(trackId, "exhigh");
    }

    // ── song detail ──

    /** Get track detail by ID (uses search resolution via detail isn't available, so we just build minimal info) */
    public Track getTrackDetail(long trackId) throws IOException, InterruptedException {
        // qqmp3 doesn't have a single-song detail endpoint, but search by rid would work if needed.
        // Return a minimal track with the ID so getSongUrl can still work.
        Track t = new Track();
        t.id = trackId;
        t.title = "Track #" + trackId;
        t.artist = "";
        return t;
    }

    public List<Track> getTrackDetails(List<Long> ids) throws IOException, InterruptedException {
        List<Track> result = new ArrayList<>();
        for (Long id : ids) result.add(getTrackDetail(id));
        return result;
    }

    // ── hot / new songs ──

    /** Get hot songs (homepage list) */
    public List<Track> getHotSongs() throws IOException, InterruptedException {
        String url = baseUrl + "/api/songs.php";
        JsonObject resp = get(url);
        if (resp == null) return Collections.emptyList();

        JsonArray data = resp.getAsJsonArray("data");
        if (data == null) return Collections.emptyList();

        List<Track> tracks = new ArrayList<>();
        for (JsonElement e : data) {
            Track t = parseTrack(e.getAsJsonObject());
            if (t != null) tracks.add(t);
        }
        return tracks;
    }

    /** Get new songs */
    public List<Track> getNewSongs() throws IOException, InterruptedException {
        String url = baseUrl + "/api/songs.php?type=new";
        JsonObject resp = get(url);
        if (resp == null) return Collections.emptyList();

        JsonArray data = resp.getAsJsonArray("data");
        if (data == null) return Collections.emptyList();

        List<Track> tracks = new ArrayList<>();
        for (JsonElement e : data) {
            Track t = parseTrack(e.getAsJsonObject());
            if (t != null) tracks.add(t);
        }
        return tracks;
    }

    // ── playlist ──
    // qqmp3 doesn't have playlist APIs; use search as fallback

    public List<Track> getPlaylistTracks(long playlistId) throws IOException, InterruptedException {
        LOG.warning("qqmp3 doesn't support playlists, ignoring request for " + playlistId);
        return Collections.emptyList();
    }

    public List<Track> getDailyRecommendations() throws IOException, InterruptedException {
        return getHotSongs(); // fallback to hot songs
    }

    // ── internal helpers ──

    private Track parseTrack(JsonObject song) {
        try {
            Track t = new Track();
            // qqmp3 uses "rid" (string) as song ID
            String rid = getString(song, "rid");
            if (rid != null) {
                try { t.id = Long.parseLong(rid); }
                catch (NumberFormatException e) { t.id = rid.hashCode(); }
            }
            t.title = getString(song, "name");
            t.artist = getString(song, "artist");
            t.coverUrl = getString(song, "pic");
            t.duration = 0; // qqmp3 doesn't provide duration in search results
            return t;
        } catch (Exception e) {
            LOG.log(Level.WARNING, "Failed to parse track: " + song, e);
            return null;
        }
    }

    private JsonObject get(String url) throws IOException, InterruptedException {
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(15))
                    .header("Accept", "application/json")
                    .header("User-Agent", "Mozilla/5.0 Claudio/1.0")
                    .header("Referer", baseUrl + "/")
                    .GET()
                    .build();
            HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() != 200) {
                LOG.warning("qqmp3 API returned " + resp.statusCode() + " for " + url);
                return null;
            }
            return JsonParser.parseString(resp.body()).getAsJsonObject();
        } catch (Exception e) {
            LOG.log(Level.WARNING, "qqmp3 API call failed: " + url, e);
            return null;
        }
    }

    private static String getString(JsonObject obj, String key) {
        JsonElement el = obj.get(key);
        return el != null && !el.isJsonNull() ? el.getAsString() : null;
    }

    private static String urlEncode(String s) {
        try {
            return java.net.URLEncoder.encode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }
}
