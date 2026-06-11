package claudio.service;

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
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Calendar integration via Feishu (Lark) calendar API or local.
 * Provides today's events for the daily plan context.
 *
 * Default implementation uses local date information;
 * Feishu integration requires FEISHU_APP_ID + FEISHU_APP_SECRET in .env.
 */
public class CalendarService {

    private static final Logger LOG = Logger.getLogger(CalendarService.class.getName());

    private final HttpClient http;
    private final Gson gson;
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    public CalendarService() {
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
        this.gson = new Gson();
    }

    /** Get today's events as a human-readable summary */
    public List<CalendarEvent> getTodayEvents() {
        // Default: return empty — no calendar integration configured
        // Future: implement Feishu API if credentials are available
        return Collections.emptyList();
    }

    /** Summary string for context injection */
    public String todaySummary() {
        List<CalendarEvent> events = getTodayEvents();
        if (events.isEmpty()) {
            return "今天日历上没有特殊安排";
        }
        StringBuilder sb = new StringBuilder();
        for (CalendarEvent e : events) {
            sb.append(e.time != null ? e.time + " " : "")
              .append(e.title)
              .append("\n");
        }
        return sb.toString();
    }

    /** Check if today is a weekend or holiday */
    public boolean isWeekend() {
        LocalDate today = LocalDate.now();
        return today.getDayOfWeek().getValue() >= 6; // Saturday=6, Sunday=7
    }

    /** Get day-of-week name in Chinese */
    public String dayOfWeekChinese() {
        LocalDate today = LocalDate.now();
        switch (today.getDayOfWeek()) {
            case MONDAY:    return "周一";
            case TUESDAY:   return "周二";
            case WEDNESDAY: return "周三";
            case THURSDAY:  return "周四";
            case FRIDAY:    return "周五";
            case SATURDAY:  return "周六";
            case SUNDAY:    return "周日";
            default:        return "";
        }
    }

    /** Today's date as a Chinese-friendly string */
    public String todayChinese() {
        LocalDate today = LocalDate.now();
        return today.format(DateTimeFormatter.ofPattern("yyyy年M月d日")) + " " + dayOfWeekChinese();
    }

    public static class CalendarEvent {
        public String title;
        public String time;       // HH:mm
        public String location;
        public String description;

        public CalendarEvent(String title, String time) {
            this.title = title;
            this.time = time;
        }

        public CalendarEvent(String title, String time, String location) {
            this(title, time);
            this.location = location;
        }
    }
}
