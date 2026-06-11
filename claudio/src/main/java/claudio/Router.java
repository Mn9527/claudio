package claudio;

import java.util.logging.Logger;
import java.util.regex.Pattern;

/**
 * ROUTER — Intent classification via regex matching.
 * Routes user messages to one of: MUSIC, WEATHER, PLAN, CHAT (→Claude).
 */
public class Router {

    private static final Logger LOG = Logger.getLogger(Router.class.getName());

    public enum Intent {
        /** Music-related: search, play, recommend, skip, like */
        MUSIC,

        /** Weather inquiry */
        WEATHER,

        /** Plan/schedule inquiry or generation */
        PLAN,

        /** Preference/settings change */
        PREF,

        /** Greeting or DJ personality interaction */
        CHAT,

        /** Catch-all → Claude */
        CLAUDE
    }

    // ── regex patterns ──
    private static final Pattern MUSIC_PATTERN = Pattern.compile(
        "(播放|来首|放首|换首|下一首|切歌|跳过|skip|next|play|搜.*歌|找.*歌|推荐.*歌|" +
        "来点|放点|播点|什么歌|听什么|来一首|random|随机|点歌|想听|来支|放支|" +
        "这什么歌|什么曲|再来一首|重播|repeat|喜欢|like|收藏|favorite|歌单|playlist)",
        Pattern.CASE_INSENSITIVE);

    private static final Pattern WEATHER_PATTERN = Pattern.compile(
        "(天气|下雨|下雪|刮风|温度|气温|热|冷|凉|外面|出门|带伞|sunny|rain|weather|temp)",
        Pattern.CASE_INSENSITIVE);

    private static final Pattern PLAN_PATTERN = Pattern.compile(
        "(计划|plan|节目|节目单|今天.*安排|日程|schedule|segment|环节|接下来|下一个|" +
        "生成.*计划|generate.*plan|今日|今天.*播|今天.*放|全天)",
        Pattern.CASE_INSENSITIVE);

    private static final Pattern PREF_PATTERN = Pattern.compile(
        "(设置|偏好|pref|音量|volume|声音|语速|语言|language|名字|叫我|改名|" +
        "开启|关闭|打开|auto.*play|自动播放|通知|notif)",
        Pattern.CASE_INSENSITIVE);

    private static final Pattern GREETING_PATTERN = Pattern.compile(
        "^(hi|hey|hello|嗨|你好|哈喽|早上好|下午好|晚上好|晚安|早|早啊|在吗|在不在|" +
        "claudio|DJ|dj).*",
        Pattern.CASE_INSENSITIVE);

    // ── routing ──

    public Intent route(String message) {
        if (message == null || message.isBlank()) {
            return Intent.CHAT;
        }

        String msg = message.trim();

        // Order matters: more specific patterns first
        if (MUSIC_PATTERN.matcher(msg).find()) {
            return Intent.MUSIC;
        }
        if (WEATHER_PATTERN.matcher(msg).find()) {
            return Intent.WEATHER;
        }
        if (PLAN_PATTERN.matcher(msg).find()) {
            return Intent.PLAN;
        }
        if (PREF_PATTERN.matcher(msg).find()) {
            return Intent.PREF;
        }
        if (GREETING_PATTERN.matcher(msg).find()) {
            return Intent.CHAT;
        }

        // Default: send to Claude for free-form DJ response
        return Intent.CLAUDE;
    }

    /** Whether this intent should be handled locally without calling Claude */
    public boolean isLocal(Intent intent) {
        return intent == Intent.WEATHER; // weather is simple API call
    }

    /** Whether this intent needs music search */
    public boolean needsMusic(Intent intent) {
        return intent == Intent.MUSIC;
    }
}
