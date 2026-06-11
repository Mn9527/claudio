package claudio.model;

/**
 * A music track as returned by NeteaseCloudMusicApi.
 */
public class Track {

    public long id;
    public String title;
    public String artist;
    public String album;
    public long duration;        // milliseconds
    public String coverUrl;      // album art URL
    public String mp3Url;        // streamable audio URL
    public long playCount;
    public boolean favorite;
    public long addedAt;         // epoch millis when added to library
    public long lastPlayedAt;    // epoch millis
    public String[] tags;        // user-defined tags

    public Track() {}

    public Track(long id, String title, String artist, String album, long duration) {
        this.id = id;
        this.title = title;
        this.artist = artist;
        this.album = album;
        this.duration = duration;
    }

    /** Format duration as mm:ss */
    public String durationFormatted() {
        long totalSec = duration / 1000;
        long min = totalSec / 60;
        long sec = totalSec % 60;
        return String.format("%d:%02d", min, sec);
    }

    @Override
    public String toString() {
        return title + " - " + artist + " [" + durationFormatted() + "]";
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Track)) return false;
        Track t = (Track) o;
        return id == t.id;
    }

    @Override
    public int hashCode() {
        return Long.hashCode(id);
    }
}
