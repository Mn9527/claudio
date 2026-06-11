
# 🎵 Claudio — Personal AI Radio DJ

**Claudio** is a self-hosted, AI-powered radio DJ that lives on your computer. It understands your music taste, adapts to your daily rhythms, checks the weather, and talks to you like a real radio host — all through a beautiful PWA interface.

> "早上好，现在是七点半，外面 18°C 飘着小雨。来首 Chet Baker 配你的咖啡吧 ☕"
<img width="1431" height="957" alt="屏幕截图 2026-06-11 172034" src="https://github.com/user-attachments/assets/682b610c-297d-47c3-a488-5de5fd092387" />
<img width="866" height="976" alt="屏幕截图 2026-06-11 172046" src="https://github.com/user-attachments/assets/af8ab39d-11c2-4e36-9069-fafde34f1bdb" />

---

## ✨ Features

- 🤖 **AI DJ Persona** — Powered by DeepSeek, Claudio chats naturally and recommends music with personality
- 🎙️ **Neural TTS** — Fish Audio generates lifelike Chinese speech (high-quality neural voices)
- 🌤️ **Weather-Aware** — Integrates with OpenWeather to set the mood (rainy day → jazz, sunny → pop)
- 🕐 **Circadian Scheduler** — Automatically generates a daily radio program based on your routines
- 🎧 **Music Streaming** — Searches and plays tracks from Netease Cloud Music
- 📱 **PWA** — Install as a standalone app on desktop or mobile
- 💾 **Local-First** — All data stays in SQLite on your machine
- 🔌 **SSE Real-time** — Live events pushed to the frontend via Server-Sent Events
- 🎨 **Zero-Framework Frontend** — Vanilla JS, CSS custom properties, no dependencies

---

## 🏗️ Architecture

```
┌──────────────────────────────────────────────────────────┐
│                    Browser (PWA)                         │
│  ┌─────────────┐  ┌──────────┐  ┌────────────────────┐  │
│  │  Player UI   │  │  Chat     │  │  SSE Event Stream │  │
│  └──────┬───────┘  └────┬─────┘  └─────────┬──────────┘  │
└─────────┼────────────────┼──────────────────┼─────────────┘
          │                │                  │
     REST /api/*       REST /api/chat     GET /stream
          │                │                  │
┌─────────┼────────────────┼──────────────────┼─────────────┐
│         ▼                ▼                  ▼              │
│  ┌──────────────────────────────────────────────────┐     │
│  │              HttpServer (port 31337)              │     │
│  ├──────────┬──────────┬──────────┬─────────────────┤     │
│  │ ApiHandler│ SseHandler│ Scheduler│ StaticFiles    │     │
│  └────┬─────┴────┬─────┴────┬─────┴────────┬────────┘     │
│       │          │          │               │               │
│  ┌────┴──────────┴──────────┴───────────────┴─────┐       │
│  │                  Services                       │       │
│  │  Clause    TtsService   WeatherService          │       │
│  │  (LLM)     (Fish Audio) (OpenWeather)           │       │
│  │  MusicService  CalendarService                  │       │
│  │  (NCM API)     (Local)                          │       │
│  └────────────────────┬────────────────────────────┘       │
│                       │                                     │
│                  ┌────┴────┐                               │
│                  │  SQLite  │                               │
│                  └─────────┘                               │
│                                                             │
│              Claudio Backend (Java 11)                      │
└─────────────────────────────────────────────────────────────┘
```

---

## 🚀 Quick Start

### Prerequisites

- **Java 11+** — `java -version`
- **Maven** — `mvn --version`
- API keys for:
  - [DeepSeek](https://platform.deepseek.com) (AI DJ brain)
  - [Fish Audio](https://fish.audio) (TTS voice)
  - [OpenWeather](https://openweathermap.org) (weather)

### 1. Clone & Configure

```bash
git clone https://github.com/your-username/claudio.git
cd claudio
cp .env.example .env
```

Edit `.env` and fill in your API keys:

```env
DEEPSEEK_API_KEY=sk-your-key-here
FISH_API_KEY=your-fish-audio-key
WEATHER_API_KEY=your-openweather-key

# Optional: customize location
LAT=31.2304
LON=121.4737
CITY=Shanghai
```

### 2. Build & Run

```bash
mvn package -DskipTests
java -jar target/claudio-1.0.0-shaded.jar
```

### 3. Open

```
http://localhost:31337
```

Type a message like "来首歌" or "今天天气怎么样" — Claudio will respond with voice and music.

---

## 📁 Project Structure

```
claudio/
├── prompts/
│   └── dj-persona.md          # AI DJ personality & behavior rules
├── user/                       # Your personal data (edit these!)
│   ├── taste.md                # Music preferences & favorite artists
│   ├── routines.md             # Daily schedule & routines
│   ├── mood-rules.md           # Mood → music mapping rules
│   └── playlists.json          # Custom playlists
├── public/                     # Frontend (PWA)
│   ├── index.html              # Main HTML shell
│   ├── js/app.js               # Vanilla JS application
│   ├── css/style.css           # Styles (custom properties)
│   ├── manifest.json           # PWA manifest
│   └── sw.js                   # Service worker (offline cache)
├── src/main/java/claudio/
│   ├── Main.java               # Entry point
│   ├── Config.java             # .env config loader
│   ├── Clause.java             # LLM adapter (DeepSeek via HTTP)
│   ├── ContextBuilder.java     # System prompt assembler
│   ├── TtsService.java         # Fish Audio TTS with local cache
│   ├── Scheduler.java          # Circadian rhythm scheduler
│   ├── Db.java                 # SQLite database layer
│   ├── Router.java             # Intent routing (chat vs. command)
│   ├── HttpServerBootstrap.java# HTTP server setup
│   ├── handler/
│   │   ├── ApiHandler.java     # REST API endpoints
│   │   └── SseHandler.java     # SSE event stream
│   ├── model/
│   │   ├── ClaudeOutput.java   # LLM response model
│   │   ├── DailyPlan.java      # Daily radio program
│   │   ├── Segment.java        # Time segment
│   │   ├── Track.java          # Music track
│   │   ├── Preferences.java    # User preferences
│   │   └── WsMessage.java      # SSE message model
│   └── service/
│       ├── WeatherService.java # OpenWeather API client
│       ├── CalendarService.java# Local calendar
│       └── MusicService.java   # Netease Cloud Music client
├── .env.example                # Config template
├── pom.xml                     # Maven build config
└── README.md
```

---

## 🎛️ Configuration

| Variable | Description | Default |
|----------|-------------|---------|
| `PORT` | HTTP server port | `31337` |
| `DEEPSEEK_API_KEY` | DeepSeek API key | *required* |
| `DEEPSEEK_MODEL` | Model name | `deepseek-chat` |
| `DEEPSEEK_BASE_URL` | API base URL | `https://api.deepseek.com/v1` |
| `FISH_API_KEY` | Fish Audio API key | *required for TTS* |
| `FISH_VOICE_ID` | Fish Audio voice ID | `7f92f8af...` |
| `WEATHER_API_KEY` | OpenWeather API key | *optional* |
| `NCM_API_BASE` | Netease Cloud Music API | `https://www.qqmp3.vip` |
| `LAT` / `LON` / `CITY` | Location for weather | Shanghai |
| `LOG_LEVEL` | Java logging level | `INFO` |

---

## 🎤 How It Works

### The DJ Loop

1. **Scheduler** wakes up at 07:00 and generates a daily radio program via DeepSeek
2. Every 30 minutes, it checks if a new segment should start
3. When a segment begins, Claudio generates an intro, synthesizes speech via Fish Audio, and pushes it via SSE
4. The frontend plays the spoken intro, then **auto-plays music 3 seconds later** (DJ voice continues as background)

### Chat Flow

```
User message
  → REST POST /api/chat
  → Router classifies intent (MUSIC / WEATHER / CHAT / ...)
  → ContextBuilder assembles system prompt (persona + taste + weather + state)
  → Clause calls DeepSeek API
  → Response parsed into ClaudeOutput {say, play[], reason, segue}
  → TtsService synthesizes "say" via Fish Audio → caches as MP3
  → Audio (base64) + text + playlist returned to frontend
  → Frontend plays Fish Audio MP3, shows DJ text, renders playlist
  → 3 seconds later: auto-plays first track
```

### SSE Events

| Event | When | Frontend Action |
|-------|------|----------------|
| `heartbeat` | Every 30s | Update connection status |
| `now-playing` | Track changes | Update cover art + title |
| `dj-speaking` | DJ talks | Show text + play voice |
| `segment-start` | New time segment | Update timeline |
| `plan-generated` | Daily plan ready | Render segment chips |
| `error` | Something broke | Show toast |

---

## 🎨 Customization

### Change the DJ's Personality

Edit `prompts/dj-persona.md` — speech style, music knowledge, segment guidelines, everything.

### Set Your Music Taste

Edit `user/taste.md` with your favorite genres, artists, and dislikes. Claudio reads this every time it generates recommendations.

### Configure Your Daily Routine

Edit `user/routines.md` with your actual schedule. Each time block maps to a music style.

### Add Mood Rules

Edit `user/mood-rules.md` to define how emotions map to music choices.

All user files support **hot reload** — restart the server after editing.

---

## 🔧 Tech Stack

| Layer | Technology |
|-------|-----------|
| Backend | Java 11, `com.sun.net.httpserver` (zero framework) |
| Database | SQLite via `sqlite-jdbc` |
| JSON | Gson |
| AI Brain | DeepSeek (OpenAI-compatible API) |
| Voice | Fish Audio HTTP API |
| Weather | OpenWeather One Call API |
| Music | Netease Cloud Music (via qqmp3 proxy) |
| Frontend | Vanilla JS, CSS Custom Properties, PWA |
| Build | Maven with shade plugin (fat JAR) |

---

## 📦 Deployment

### Single JAR (Recommended)

```bash
mvn package -DskipTests
java -jar target/claudio-1.0.0-shaded.jar
```

The shaded JAR includes all dependencies. Just need Java 11+ and a `.env` file.

### Docker

```dockerfile
FROM openjdk:11-jre-slim
WORKDIR /app
COPY target/claudio-1.0.0-shaded.jar app.jar
COPY .env .env
COPY prompts/ prompts/
COPY user/ user/
COPY public/ public/
EXPOSE 31337
CMD ["java", "-jar", "app.jar"]
```

### Public Deployment

For public internet access:
- Put it behind **nginx** or **Caddy** as a reverse proxy
- Add HTTPS via Let's Encrypt
- Set `PORT` to match your proxy config

---

## 🙏 Acknowledgments

- [DeepSeek](https://deepseek.com) — Affordable, high-quality LLM API
- [Fish Audio](https://fish.audio) — Excellent Chinese neural TTS
- [OpenWeather](https://openweathermap.org) — Free weather API
- [Netease Cloud Music API](https://github.com/Binaryify/NeteaseCloudMusicApi) — Music search & streaming

---

## 📄 License

MIT — do whatever you want with it. Your music data stays yours.

---

**Made with 🎵 and ☕ by a developer who wanted their own radio station.**
