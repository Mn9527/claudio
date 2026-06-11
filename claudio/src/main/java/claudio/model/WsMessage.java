package claudio.model;

/**
 * SSE event message sent to the PWA frontend.
 * Type determines how the frontend renders the payload.
 */
public class WsMessage {

    public String type;
    public Object data;
    public long timestamp;

    public WsMessage() {
        this.timestamp = System.currentTimeMillis();
    }

    public WsMessage(String type, Object data) {
        this.type = type;
        this.data = data;
        this.timestamp = System.currentTimeMillis();
    }

    /** Convenience factory for now-playing events */
    public static WsMessage nowPlaying(Track track, String segue) {
        WsMessage msg = new WsMessage("now-playing", track);
        if (segue != null) {
            msg.data = new NowPlayingData(track, segue);
        }
        return msg;
    }

    /** DJ is about to speak */
    public static WsMessage djSpeaking(String text) {
        return new WsMessage("dj-speaking", text);
    }

    /** A new segment has started */
    public static WsMessage segmentStart(Segment seg) {
        return new WsMessage("segment-start", seg);
    }

    /** Daily plan was generated */
    public static WsMessage planGenerated(DailyPlan plan) {
        return new WsMessage("plan-generated", plan);
    }

    /** Generic status heartbeat */
    public static WsMessage heartbeat(String status) {
        return new WsMessage("heartbeat", status);
    }

    /** Error event */
    public static WsMessage error(String message) {
        return new WsMessage("error", message);
    }

    /** Inner data class for now-playing with segue */
    public static class NowPlayingData {
        public Track track;
        public String segue;

        public NowPlayingData(Track track, String segue) {
            this.track = track;
            this.segue = segue;
        }
    }

    public String toSse() {
        String json = new com.google.gson.Gson().toJson(this);
        return "data: " + json + "\n\n";
    }
}
