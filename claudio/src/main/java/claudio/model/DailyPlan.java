package claudio.model;

import java.util.List;

/**
 * A full day's radio programming plan.
 * Generated each morning by Claude based on user routines, weather, calendar, and taste.
 */
public class DailyPlan {

    public String date;                    // YYYY-MM-DD
    public String greeting;                // opening words for the day
    public String weatherSummary;          // weather-based mood intro
    public String calendarSummary;         // what's on today
    public List<Segment> segments;         // the show blocks
    public String overarchingMood;         // the day's emotional through-line
    public String generatedAt;             // ISO timestamp
    public String generatedBy;             // e.g. "claude-sonnet-4-6"

    public DailyPlan() {}

    public DailyPlan(String date, List<Segment> segments) {
        this.date = date;
        this.segments = segments;
    }

    /** Find the currently active segment based on current time */
    public Segment currentSegment(String timeNow) {
        if (segments == null || segments.isEmpty()) return null;
        for (Segment seg : segments) {
            if (seg.time.compareTo(timeNow) <= 0 && !seg.completed) {
                return seg;
            }
        }
        // fallback: return the first incomplete segment
        for (Segment seg : segments) {
            if (!seg.completed) return seg;
        }
        return segments.get(segments.size() - 1);
    }

    @Override
    public String toString() {
        return "DailyPlan{" + date + ", segments=" + (segments != null ? segments.size() : 0) + "}";
    }
}
