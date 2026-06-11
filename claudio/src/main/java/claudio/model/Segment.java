package claudio.model;

/**
 * A planned segment in the daily show schedule.
 * Think of it as one "block" of radio programming: a morning energizer,
 * a lunch chill-out, an afternoon focus session, etc.
 */
public class Segment {

    public long id;
    public String date;          // YYYY-MM-DD
    public String time;          // HH:mm (scheduled start)
    public String label;         // e.g. "Morning Commute", "Late Night"
    public String mood;          // e.g. "energetic", "chill", "focus"
    public String description;   // DJ's narrative for this segment
    public String genre;         // musical genre direction
    public int durationMinutes;  // planned duration
    public boolean completed;
    public long createdAt;
    public long completedAt;

    public Segment() {}

    public Segment(String date, String time, String label, String mood, String description) {
        this.date = date;
        this.time = time;
        this.label = label;
        this.mood = mood;
        this.description = description;
    }

    @Override
    public String toString() {
        return "[" + time + "] " + label + " (" + mood + ") — " + description;
    }
}
