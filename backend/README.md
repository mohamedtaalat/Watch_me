# WatchMe AI & Movie Backend Proxy

This lightweight Node.js server (zero npm dependencies, requires Node.js 18+) keeps your private LLM API keys (`GEMINI_API_KEY` or `OPENAI_API_KEY`) and optional `TMDB_API_KEY` off the Android device and out of source code.

## Setup

1. Copy `.env.example` to `.env`:
   ```bash
   cp .env.example .env
   ```
2. Set `GEMINI_API_KEY` (and `TMDB_API_KEY` if you want the server to proxy TMDB requests too) in `backend/.env`.
3. Start the server:
   ```bash
   node backend/server.js
   ```
4. Verify health:
   ```bash
   curl http://localhost:3000/health
   ```
5. In the WatchMe Android project, configure `AI_PROXY_URL=http://10.0.2.2:3000` in `local.properties` (for Android Emulator) or set your deployed HTTPS proxy URL in the app's **AI Movie Assistant -> Settings**.
