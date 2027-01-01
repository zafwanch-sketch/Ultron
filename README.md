# OpenUltron for Android (source, not yet compiled)

## Get the APK
- Android Studio: open this folder, let it sync, then Build > Build APK(s).
- Or GitHub: push these files (including `.github`) to a repository, open Actions > Build APK, and download the artifact.

Then add an API key in Settings (free key: build.nvidia.com). OpenRouter works too: https://openrouter.ai/api/v1

## Migrated
AI chat, voice in/out, Ultron persona, history, simple memory ("remember ..."), open apps, YouTube ("play ..."), web search ("search ..."), reminders, weather ("weather in ..."), time, volume.

## Not migrated in this version
- Offline wake word and always-on listening: Android restricts background microphone use. Use the mic button or continuous mode (app open).
- Local Whisper and Ollama: replaced by Android speech recognition and a cloud API.
- Floating orb, screen reading, desktop UI automation, lock/shutdown: need special Android permissions or services.
- Gmail, Google Calendar, Telegram and other channels, agents, skills, MCP, file tools, Python/Rust backend: not ported yet. Several are possible, with extra OAuth or server work.

Reminders are approximate and are lost if the phone restarts.
