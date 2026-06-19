# 🛵 RideBot — Android Studio Project

Complete, buildable Android Studio project wrapping the RideBot React app
(Auto Ride Acceptor for Ola & Rapido) into a native Android APK.

---

## 📁 Project structure

```
ridebot-web/
├── src/
│   ├── App.jsx                    ← Full RideBot React app (1240+ lines)
│   └── main.jsx                   ← React entry point
├── index.html                     ← HTML shell
├── package.json                   ← npm dependencies
├── vite.config.js                 ← Build config
├── capacitor.config.ts            ← Capacitor bridge config
│
├── android/                       ← Native Android Studio project
│   ├── app/
│   │   ├── build.gradle           ← App-level Gradle config
│   │   ├── proguard-rules.pro
│   │   └── src/main/
│   │       ├── AndroidManifest.xml
│   │       ├── java/com/ridebot/app/
│   │       │   ├── MainActivity.java                ← WebView host + accessibility bridge
│   │       │   ├── RideBotForegroundService.java     ← Keeps app alive in background
│   │       │   ├── RideBotAccessibilityService.java  ← Optional: real Accept-button tapping (hardened)
│   │       │   ├── RideBotAccessibilityPlugin.java   ← Capacitor plugin: status + settings launcher
│   │       │   └── BootReceiver.java                 ← Auto-restart on reboot
│   │       └── res/
│   │           ├── values/ (strings, styles, colors)
│   │           ├── xml/ (network security, file paths, accessibility config)
│   │           ├── drawable/ (splash, adaptive icon layers)
│   │           └── mipmap-*/ (launcher icons, all densities)
│   ├── build.gradle                ← Project-level Gradle config
│   ├── settings.gradle
│   ├── gradle.properties
│   ├── gradlew / gradlew.bat       ← Gradle wrapper (no local Gradle install needed)
│   └── gradle/wrapper/
│       └── gradle-wrapper.properties
│
├── build-apk.sh                   ← One-command build (Mac/Linux)
├── build-apk.bat                  ← One-command build (Windows)
└── .gitignore
```

---

## ✅ What's already configured

- **App ID:** `com.ridebot.app`
- **App name:** RideBot
- **Min SDK:** 22 (Android 5.1+) · **Target SDK:** 34 (Android 14)
- **Dark theme** matching the app's UI (`#060d1a` background, `#00C853` accent)
- **Adaptive launcher icon** + PNG fallbacks for all 5 densities (mdpi → xxxhdpi)
- **Background-safe execution**: Foreground Service + WakeLock so the JS Web Worker keeps ticking at 1–10ms even when the screen is off
- **Boot receiver**: restarts the service after phone reboot
- **Notification permissions** pre-declared for Android 13+
- **Network security config**: HTTPS-only, no cleartext traffic
- **ProGuard rules** for release builds

---

## Prerequisites (install once)

| Tool | Why | Link |
|---|---|---|
| Node.js 18+ | Builds the React app | nodejs.org |
| JDK 17 | Compiles Android code | adoptium.net |
| Android Studio | Provides Android SDK + emulator | developer.android.com/studio |

After installing Android Studio, open **SDK Manager** and install **Android SDK 34**.

### Set ANDROID_HOME

**Mac/Linux** — add to `~/.zshrc` or `~/.bashrc`:
```bash
export ANDROID_HOME=$HOME/Library/Android/sdk   # Mac
export ANDROID_HOME=$HOME/Android/Sdk           # Linux
export PATH=$PATH:$ANDROID_HOME/platform-tools
```

**Windows** — System Properties → Environment Variables:
```
ANDROID_HOME = C:\Users\YourName\AppData\Local\Android\Sdk
```

---

## 🚀 Build the APK

### Option A — One command (recommended)

**Mac/Linux:**
```bash
cd ridebot-web
chmod +x build-apk.sh
./build-apk.sh
```

**Windows:**
```
Double-click build-apk.bat
```

This will: install npm packages → build the React app → sync Capacitor → generate `local.properties` → run Gradle → produce the APK.

### Option B — Open in Android Studio (GUI)

```bash
cd ridebot-web
npm install
npm run build
npx cap sync android
npx cap open android
```
Android Studio opens the `android/` folder directly. Click **Run ▶** or **Build → Build Bundle(s) / APK(s) → Build APK(s)**.

### Option C — Manual command line

```bash
cd ridebot-web
npm install
npm run build
npx cap sync android
cd android
echo "sdk.dir=$ANDROID_HOME" > local.properties
chmod +x gradlew
./gradlew assembleDebug
```

---

## 📦 Output APK location

```
android/app/build/outputs/apk/debug/app-debug.apk
```

---

## 📲 Install on your phone

**USB (fastest):**
```bash
# Enable: Settings → Developer Options → USB Debugging
adb install android/app/build/outputs/apk/debug/app-debug.apk
```

**File transfer:**
1. Copy `app-debug.apk` to your phone
2. Settings → Install unknown apps → allow your file manager
3. Tap the APK → Install

---

## 🌙 How background mode works

| Layer | Role |
|---|---|
| **Web Worker (MessageChannel)** | JS loop runs in its own thread at 1–10ms, not throttled by the browser |
| **Foreground Service** | Native Android service keeps the process alive with a low-priority persistent notification |
| **WakeLock (PARTIAL_WAKE_LOCK)** | Prevents the CPU from sleeping so the tick rate holds steady |
| **BootReceiver** | Restarts everything automatically after the phone reboots |

Result: rides keep getting accepted even with the screen off, app backgrounded, or phone locked.

---

## 🔧 Troubleshooting

| Problem | Fix |
|---|---|
| `ANDROID_HOME not set` | Set the env var as shown above, restart your terminal |
| `gradlew: Permission denied` | `chmod +x android/gradlew` |
| `SDK location not found` | Create `android/local.properties` with `sdk.dir=/your/sdk/path` |
| Java version error | Run `java -version` — must show 17 |
| App installs but crashes | `adb logcat | grep -i ridebot` |
| Gradle sync fails in Android Studio | File → Sync Project with Gradle Files |
| `gradle-wrapper.jar` missing | This binary isn't included in the source ZIP. `build-apk.sh`/`.bat` auto-generates it if you have Gradle installed (`gradle wrapper --gradle-version 8.4` from `android/`). **Easiest fix:** open `android/` once in Android Studio — it downloads the wrapper jar automatically on first sync. |

---

## 🔐 Building a signed release APK

```bash
# 1. Generate a keystore (once — keep this file safe!)
keytool -genkey -v -keystore ridebot.keystore \
  -alias ridebot -keyalg RSA -keysize 2048 -validity 10000

# 2. In android/app/build.gradle, add inside android { }:
signingConfigs {
    release {
        storeFile file('../../ridebot.keystore')
        storePassword 'YOUR_PASSWORD'
        keyAlias 'ridebot'
        keyPassword 'YOUR_PASSWORD'
    }
}
buildTypes {
    release {
        signingConfig signingConfigs.release
        // ...existing minifyEnabled / proguardFiles lines
    }
}

# 3. Build
cd android && ./gradlew assembleRelease
```
Output: `android/app/build/outputs/apk/release/app-release.apk`

---

## ♿ Accessibility Service (optional, stability-hardened)

RideBot includes an **optional** Android Accessibility Service that can tap
the real "Accept" button inside the Ola/Rapido driver apps, layered on top
of the simulated ride engine. It is off by default — the user enables it
once in **Settings → Accessibility** from inside the app (one tap, deep-links
straight there).

**Why it's safe to ship at max stability:**

| Safeguard | What it does |
|---|---|
| **Try/catch on every method** | An accessibility service that throws an uncaught exception gets silently disabled by Android with no crash dialog — every method here catches `Throwable` so that can never happen |
| **Circuit breaker** | If 6+ failures occur within 30s (e.g. a malformed OEM UI), the service self-pauses for 60s, then resumes automatically — never burns battery in a crash loop |
| **Bounded tree walk** | Node-tree search is capped at depth 40 / 800 nodes visited, so a pathological view hierarchy can never cause an ANR |
| **Node recycling** | Every `AccessibilityNodeInfo` is recycled in a `finally` block — prevents the #1 cause of long-running accessibility service memory leaks |
| **Re-entrancy guard** | An `AtomicBoolean` plus 120ms debounce prevents overlapping passes from double-tapping a button |
| **Package allow-list** | Only watches `com.olacabs.*` and `com.rapido.*` — inert everywhere else on the phone |
| **Fail-safe defaults** | If preferences can't be read, the service defaults to **not acting** rather than guessing |

**How it connects to the app:** the service sends a `LocalBroadcastManager`
event (in-process only, not interceptable by other apps) when it taps a
real Accept button. `MainActivity` forwards that into the WebView as a
`ridebot-accessibility-accept` JS event, which the React dashboard listens
for and reflects in the UI (live tap counter, toast notification).

**JS API exposed to the React app:**
```js
const { RideBotAccessibility } = window.Capacitor.Plugins;
const { enabled } = await RideBotAccessibility.isEnabled();
await RideBotAccessibility.openSettings(); // deep-links to system Accessibility settings
```

---



- Auto-accept rides from **Ola** and **Rapido** (toggle each independently)
- **Batch fare logic**: accumulates ride fares until reaching a minimum threshold (e.g. ₹100+₹100, ₹120+₹80, or a single ₹200+ ride), capped at a configurable max fare
- **Daily earnings target** — stops automatically once reached
- **Preferred pickup / drop location filters** with autocomplete and live match testing
- **1–10ms acceptance speed** via Web Worker + MessageChannel loop
- **Background & foreground operation** with native Android keep-alive
- Live dashboard, settings, location filters, and ride history tabs
