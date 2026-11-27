# FreeLLMAPI Mobile Version 📱🚀

**FreeLLMAPI Mobile Version** is a standalone Android app that brings [FreeLLMAPI](https://github.com/tashfeenahmed/freellmapi) directly to your Android device with a built-in Node.js runtime and WebView dashboard.

Turn your Android phone into a high-performance local AI router that unifies 300+ free LLM models into a standard OpenAI-compatible API endpoint (`http://127.0.0.1:3001/v1/chat/completions`) — with **zero configuration or external PC required**!

---

## 🌟 Key Features

- **Standalone Android APK**: Runs entirely on your phone. No root, Termux, or PC needed.
- **Embedded Node.js Engine**: Packaged with a native ARM64 Node.js runtime and SQLite database.
- **300+ Free AI Models**: Aggregates models from Puter, Google AI Studio (Gemini), Groq, Cerebras, HuggingFace, Cloudflare Workers AI, Kilo, and 60+ other providers.
- **Unified OpenAI-Compatible Endpoint**: Drop-in replacement for OpenAI API. Connect any Android AI app, terminal script, or local client to `http://localhost:3001/v1`.
- **Built-in Web Dashboard**: Manage API keys, monitor health checks, test models, and view real-time request logs directly in the app.
- **Background Service**: Runs as an Android foreground service with a persistent notification and wake-lock to prevent OS task killing.
- **Smart Fallback & Routing**: Automatically falls back across providers if one goes down or hits rate limits.

---

## 📥 Download & Install

Download the latest signed release APK:

👉 **[Download FreeLLMAPI Mobile Version APK](https://github.com/flyupdown677-a11y/freellmapi-mobile-version/releases/latest)**

1. Download `freellmapi-mobile-version.apk` on your Android device.
2. Open the file and allow **"Install unknown apps"** when prompted.
3. Tap **Install** and launch **FreeLLMAPI Mobile Version**.
4. On first launch, the app will unpack its internal Node.js server bundle (~5–10 seconds) and automatically load the dashboard.

---

## 🔑 Adding API Keys (e.g. Google AI Studio)

While FreeLLMAPI provides many keyless free models out of the box, you can add your own free keys for maximum rate limits and quality:

1. In the app dashboard, tap **Keys** from the navigation bar.
2. Tap **Add API Key**.
3. Choose your provider (e.g., **Google AI Studio**, **Groq**, **Cerebras**, etc.).
4. Enter your key (e.g. for Google AI Studio, get yours from [Google AI Studio](https://aistudio.google.com/apikey)).
5. Tap **Save** — FreeLLMAPI immediately validates your key and registers all associated models (like `gemini-2.5-flash`, `gemini-2.5-pro`, `gemini-3.x`).

---

## 🔌 Using with Other Apps on Your Phone

Any app or script on your phone that supports custom OpenAI-compatible API endpoints can connect to FreeLLMAPI:

- **API Base URL**: `http://127.0.0.1:3001/v1`
- **API Key**: `freellmapi-e09ec35fc3f33d46c5656131af1c5f02acb73cc456ce4606` *(or find your key in the dashboard under Settings)*
- **Model**: `auto` or any specific model (e.g. `google/gemini-2.5-flash`, `groq/llama-3.3-70b-versatile`, `puter/qwen-max`)

### Example curl Request (via Termux or ADB)

```bash
curl http://127.0.0.1:3001/v1/chat/completions \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer freellmapi-e09ec35fc3f33d46c5656131af1c5f02acb73cc456ce4606" \
  -d '{
    "model": "auto",
    "messages": [{"role": "user", "content": "Hello from my Android phone!"}]
  }'
```

---

## 🛠️ Building from Source

To build this Android APK yourself on an Android device running Termux:

### 1. Requirements
Install Termux packages:
```bash
pkg install aapt openjdk-17 dx ecj apksigner patchelf nodejs
```

### 2. Build the Server Bundle
```bash
cd freellmapi
npm install
npm run build -w server
npm run build -w client
```

### 3. Build & Sign the APK
```bash
cd freellmapi-android
bash build-apk.sh
```
The output APK will be placed at `build/freellmapi-release.apk`.

---

## 📄 License & Credits

- Upstream project: [FreeLLMAPI](https://github.com/tashfeenahmed/freellmapi) by Tashfeen Ahmed.
- Android adaptation, native bundling, and mobile packaging by Antigravity AI & the community.
- Licensed under the Apache-2.0 License.
