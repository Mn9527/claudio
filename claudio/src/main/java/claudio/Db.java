package claudio;

import claudio.model.*;

import java.sql.*;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * SQLite persistence layer — STATE.DB.
 * Uses WAL mode and ThreadLocal connections for thread safety.
 *
 * Tables:
 *   meta      — key-value config store
 *   messages  — chat history
 *   plays     — play log
 *   plan_segments — daily plan segments
 *   prefs     — user preferences (single row)
 */
public class Db {

    private static final Logger LOG = Logger.getLogger(Db.class.getName());

    private final String url;
    private final ThreadLocal<Connection> localConn = new ThreadLocal<>();
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    public Db(String dbPath) {
        this.url = "jdbc:sqlite:" + dbPath;
        initSchema();
    }

    // ── connection management ──

    private Connection conn() throws SQLException {
        Connection c = localConn.get();
        if (c == null || c.isClosed()) {
            c = DriverManager.getConnection(url);
            c.setAutoCommit(true);
            // Enable WAL mode for concurrent reads
            try (Statement s = c.createStatement()) {
                s.execute("PRAGMA journal_mode=WAL");
                s.execute("PRAGMA busy_timeout=5000");
                s.execute("PRAGMA foreign_keys=ON");
            }
            localConn.set(c);
        }
        return c;
    }

    /** Must be called at end of each request/thread work */
    public void releaseConnection() {
        Connection c = localConn.get();
        if (c != null) {
            try { c.close(); } catch (SQLException ignored) {}
            localConn.remove();
        }
    }

    // ── schema ──

    private void initSchema() {
        try {
            Connection c = DriverManager.getConnection(url);
            try (Statement s = c.createStatement()) {
                s.execute("PRAGMA journal_mode=WAL");

                s.execute("CREATE TABLE IF NOT EXISTS meta (" +
                    "key   TEXT PRIMARY KEY," +
                    "value TEXT NOT NULL)");

                s.execute("CREATE TABLE IF NOT EXISTS messages (" +
                    "id        INTEGER PRIMARY KEY AUTOINCREMENT," +
                    "role      TEXT NOT NULL," +       // user, assistant, system
                    "content   TEXT NOT NULL," +
                    "segment   TEXT," +                 // optional segment label
                    "created_at INTEGER NOT NULL DEFAULT (strftime('%s','now')*1000))");

                s.execute("CREATE TABLE IF NOT EXISTS plays (" +
                    "id        INTEGER PRIMARY KEY AUTOINCREMENT," +
                    "track_id  INTEGER NOT NULL," +
                    "title     TEXT," +
                    "artist    TEXT," +
                    "album     TEXT," +
                    "duration  INTEGER," +
                    "reason    TEXT," +
                    "segue     TEXT," +
                    "played_at INTEGER NOT NULL DEFAULT (strftime('%s','now')*1000))");

                s.execute("CREATE TABLE IF NOT EXISTS plan_segments (" +
                    "id               INTEGER PRIMARY KEY AUTOINCREMENT," +
                    "date             TEXT NOT NULL," +
                    "time             TEXT NOT NULL," +
                    "label            TEXT," +
                    "mood             TEXT," +
                    "description      TEXT," +
                    "genre            TEXT," +
                    "duration_minutes INTEGER DEFAULT 30," +
                    "completed        INTEGER DEFAULT 0," +
                    "created_at       INTEGER NOT NULL DEFAULT (strftime('%s','now')*1000)," +
                    "completed_at     INTEGER)");

                s.execute("CREATE TABLE IF NOT EXISTS prefs (" +
                    "id   INTEGER PRIMARY KEY CHECK (id = 1)," +
                    "json TEXT NOT NULL)");

                // Ensure prefs row exists
                s.execute("INSERT OR IGNORE INTO prefs (id, json) VALUES (1, '{}')");
            }
            c.close();
            LOG.info("Database schema initialized");
        } catch (SQLException e) {
            LOG.log(Level.SEVERE, "Failed to initialize database", e);
            throw new RuntimeException("DB init failed", e);
        }
    }

    // ── meta ──

    public String getMeta(String key) {
        try {
            PreparedStatement ps = conn().prepareStatement("SELECT value FROM meta WHERE key=?");
            ps.setString(1, key);
            ResultSet rs = ps.executeQuery();
            if (rs.next()) return rs.getString("value");
        } catch (SQLException e) {
            LOG.log(Level.WARNING, "getMeta failed", e);
        }
        return null;
    }

    public void setMeta(String key, String value) {
        try {
            PreparedStatement ps = conn().prepareStatement(
                "INSERT OR REPLACE INTO meta (key, value) VALUES (?, ?)");
            ps.setString(1, key);
            ps.setString(2, value);
            ps.executeUpdate();
        } catch (SQLException e) {
            LOG.log(Level.WARNING, "setMeta failed", e);
        }
    }

    // ── messages ──

    public void saveMessage(String role, String content, String segment) {
        try {
            PreparedStatement ps = conn().prepareStatement(
                "INSERT INTO messages (role, content, segment) VALUES (?, ?, ?)");
            ps.setString(1, role);
            ps.setString(2, content);
            ps.setString(3, segment);
            ps.executeUpdate();
        } catch (SQLException e) {
            LOG.log(Level.WARNING, "saveMessage failed", e);
        }
    }

    public void saveMessage(String role, String content) {
        saveMessage(role, content, null);
    }

    /** Get recent conversation history for context window assembly */
    public List<String> recentMessages(int limit) {
        List<String> list = new ArrayList<>();
        try {
            PreparedStatement ps = conn().prepareStatement(
                "SELECT role, content FROM messages ORDER BY id DESC LIMIT ?");
            ps.setInt(1, limit);
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                list.add(0, rs.getString("role") + ": " + rs.getString("content"));
            }
        } catch (SQLException e) {
            LOG.log(Level.WARNING, "recentMessages failed", e);
        }
        return list;
    }

    // ── plays ──

    public void logPlay(long trackId, String title, String artist, String album,
                        long duration, String reason, String segue) {
        try {
            PreparedStatement ps = conn().prepareStatement(
                "INSERT INTO plays (track_id, title, artist, album, duration, reason, segue) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?)");
            ps.setLong(1, trackId);
            ps.setString(2, title);
            ps.setString(3, artist);
            ps.setString(4, album);
            ps.setLong(5, duration);
            ps.setString(6, reason);
            ps.setString(7, segue);
            ps.executeUpdate();
        } catch (SQLException e) {
            LOG.log(Level.WARNING, "logPlay failed", e);
        }
    }

    /** Get recently played tracks to avoid repeats */
    public List<Long> recentlyPlayedIds(int limit) {
        List<Long> ids = new ArrayList<>();
        try {
            PreparedStatement ps = conn().prepareStatement(
                "SELECT DISTINCT track_id FROM plays ORDER BY id DESC LIMIT ?");
            ps.setInt(1, limit);
            ResultSet rs = ps.executeQuery();
            while (rs.next()) ids.add(rs.getLong("track_id"));
        } catch (SQLException e) {
            LOG.log(Level.WARNING, "recentlyPlayedIds failed", e);
        }
        return ids;
    }

    /** Total tracks played */
    public long totalPlays() {
        try {
            ResultSet rs = conn().createStatement().executeQuery("SELECT COUNT(*) FROM plays");
            if (rs.next()) return rs.getLong(1);
        } catch (SQLException e) {
            LOG.log(Level.WARNING, "totalPlays failed", e);
        }
        return 0;
    }

    // ── plan segments ──

    public void replaceSegments(String date, List<Segment> segments) {
        try {
            Connection c = conn();
            c.setAutoCommit(false);
            try {
                // Delete old segments for this date
                PreparedStatement del = c.prepareStatement("DELETE FROM plan_segments WHERE date=?");
                del.setString(1, date);
                del.executeUpdate();

                // Insert new ones
                PreparedStatement ins = c.prepareStatement(
                    "INSERT INTO plan_segments (date, time, label, mood, description, genre, duration_minutes) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?)");
                for (Segment seg : segments) {
                    ins.setString(1, date);
                    ins.setString(2, seg.time);
                    ins.setString(3, seg.label);
                    ins.setString(4, seg.mood);
                    ins.setString(5, seg.description);
                    ins.setString(6, seg.genre != null ? seg.genre : "");
                    ins.setInt(7, seg.durationMinutes > 0 ? seg.durationMinutes : 30);
                    ins.addBatch();
                }
                ins.executeBatch();
                c.commit();
            } catch (SQLException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        } catch (SQLException e) {
            LOG.log(Level.WARNING, "replaceSegments failed", e);
        }
    }

    public DailyPlan getDailyPlan(String date) {
        DailyPlan plan = new DailyPlan();
        plan.date = date;
        plan.segments = new ArrayList<>();
        try {
            PreparedStatement ps = conn().prepareStatement(
                "SELECT * FROM plan_segments WHERE date=? ORDER BY time");
            ps.setString(1, date);
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Segment seg = new Segment();
                seg.id = rs.getLong("id");
                seg.date = rs.getString("date");
                seg.time = rs.getString("time");
                seg.label = rs.getString("label");
                seg.mood = rs.getString("mood");
                seg.description = rs.getString("description");
                seg.genre = rs.getString("genre");
                seg.durationMinutes = rs.getInt("duration_minutes");
                seg.completed = rs.getInt("completed") != 0;
                seg.createdAt = rs.getLong("created_at");
                seg.completedAt = rs.getLong("completed_at");
                plan.segments.add(seg);
            }
        } catch (SQLException e) {
            LOG.log(Level.WARNING, "getDailyPlan failed", e);
        }
        return plan;
    }

    public void markSegmentCompleted(long segmentId) {
        try {
            PreparedStatement ps = conn().prepareStatement(
                "UPDATE plan_segments SET completed=1, completed_at=? WHERE id=?");
            ps.setLong(1, System.currentTimeMillis());
            ps.setLong(2, segmentId);
            ps.executeUpdate();
        } catch (SQLException e) {
            LOG.log(Level.WARNING, "markSegmentCompleted failed", e);
        }
    }

    // ── preferences ──

    public Preferences getPreferences() {
        try {
            ResultSet rs = conn().createStatement().executeQuery("SELECT json FROM prefs WHERE id=1");
            if (rs.next()) {
                return Preferences.fromJson(rs.getString("json"));
            }
        } catch (SQLException e) {
            LOG.log(Level.WARNING, "getPreferences failed", e);
        }
        return new Preferences();
    }

    public void savePreferences(Preferences prefs) {
        try {
            PreparedStatement ps = conn().prepareStatement(
                "UPDATE prefs SET json=? WHERE id=1");
            ps.setString(1, prefs.toJson());
            ps.executeUpdate();
        } catch (SQLException e) {
            LOG.log(Level.WARNING, "savePreferences failed", e);
        }
    }

    /** Get today's date string */
    public static String today() {
        return LocalDate.now().format(DATE_FMT);
    }
}
