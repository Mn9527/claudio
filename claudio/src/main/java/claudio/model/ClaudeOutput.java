package claudio.model;

import java.util.List;

/**
 * Parsed output from Claude Code subprocess.
 * Represents the DJ's response: what to say, what to play, why, and how to segue.
 */
public class ClaudeOutput {

    /** The DJ's spoken words (may include SSML markup for TTS) */
    public String say;

    /** Tracks to play, in order */
    public List<Play> play;

    /** Human-readable reasoning for the DJ's choices — for UI display */
    public String reason;

    /** Transition hint: how the next track should flow from the previous */
    public String segue;

    /** Whether this response should auto-play */
    public boolean autoPlay;

    /** Optional base64-encoded audio data (pre-generated TTS) */
    public String audio;

    public static class Play {
        /** Track ID in Netease */
        public long id;

        /** Track title */
        public String title;

        /** Artist name */
        public String artist;

        /** Album name */
        public String album;

        /** Duration in milliseconds */
        public long duration;

        /** Why the DJ picked this track */
        public String why;

        @Override
        public String toString() {
            return title + " - " + artist;
        }
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        sb.append("say: ").append(say != null ? say.substring(0, Math.min(say.length(), 60)) + "..." : "null").append("\n");
        sb.append("play: ").append(play != null ? play.size() + " tracks" : "null").append("\n");
        sb.append("reason: ").append(reason).append("\n");
        sb.append("segue: ").append(segue);
        return sb.toString();
    }
}
