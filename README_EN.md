# Douyin Feed Blocker (DouyinHomeHider)

<p align="left">
  <a href="README.md">简体中文</a> | <strong>English</strong>
</p>

A digital-wellbeing **LSPosed / Xposed** module for **Douyin** (`com.ss.android.ugc.aweme`). It replaces Douyin's endless home feeds (For You, Following, Friends, Nearby, Live, Mall, Groupon, Hot, Picks, Guides, etc.) with a **minimal AMOLED pure-black shield and tri-layer audio mute**, while keeping Search, Direct Messages, and Profiles completely usable.

Search results, video details, videos shared in DMs, and creator profiles **play normally with sound**. 100% local, zero network access, zero data collection.

---

## Screenshots

### Minimal AMOLED Blackout & Cooldown in Douyin

<p align="center">
  <img src="docs/screenshots/blackout.png" width="260" alt="Minimal AMOLED pure-black home feed shield" />
  &nbsp;&nbsp;
  <img src="docs/screenshots/cooldown.png" width="260" alt="2-hour mandatory blackout cooldown lock" />
</p>

### Material 3 / Material You Control App

<p align="center">
  <img src="docs/screenshots/home_en.png" width="230" alt="Material 3 English Focus dashboard with one-tap End Now" />
  &nbsp;&nbsp;
  <img src="docs/screenshots/rules.png" width="230" alt="Self-discipline rules and 3-mode floating countdown pill" />
  &nbsp;&nbsp;
  <img src="docs/screenshots/insights.png" width="230" alt="Local-only 7-day trend chart, language switcher, and diagnostics" />
</p>

---

## Features

- **Minimal AMOLED Pure-Black Shield**: Covers home recommendation feeds and absorbs scroll, like, and double-tap gestures. Reminder prompts and footer text are off by default for zero visual clutter (can be enabled with a custom focus prompt).
- **Tri-Layer Audio Mute**: Hooks `TTVideoEngine` and `AudioTrack` with window-focus gating so background and livestream audio never leaks while search results, DMs, and video detail screens stay unaffected.
- **Timed Breaks & Mandatory Cooldown**:
  - Quick duration picker on the blackout screen offers **5 / 10 / 15 min or Custom** (default **15 min**).
  - Automatically restores the blackout shield and starts a **2-hour mandatory cooldown** when time expires (fully configurable).
  - Dual wall-clock and monotonic-clock (`elapsedRealtime`) verification resists app restarts and system clock tampering.
- **Unobstructed Browsing & One-Tap Early Lock**:
  - The floating countdown pill defaults to **Last 1 min** mode, keeping video playback 100% unobstructed until the final 60 seconds (also configurable to **Always** or **Hidden**).
  - Tap **End now** on the app's Focus dashboard during an active break to immediately lock Douyin via Binder IPC hot-sync.
- **Optional Guardrails (Off by Default)**:
  - **Daily Quota Cap**: Limit total daily browse minutes and break count with a configurable reset hour (default `04:00`).
  - **Night / Focus Curfew**: Supports overnight ranges (e.g. `23:00 - 07:00`) or daytime focus blocks.
- **Material 3 / Material You & Bilingual Support**:
  - Built with Jetpack Compose, Android 12+ Dynamic Color, dark/light themes, and Android 13+ monochrome themed adaptive icon.
  - **Built-in English / Chinese switching** (System / 简体中文 / English) plus a quick top-bar toggle that live-syncs to both the settings app and Douyin's blackout overlay.
  - Live hot-sync via `ContentProvider` Binder IPC without restarting Douyin.
  - Opens directly from **LSPosed Manager**, with an optional toggle to hide the launcher icon.
  - Purely local 7-day insights chart and break history, clearable anytime.

---

## Architecture

```text
app/src/main/java/io/github/douyinhomehider/
├── HookEntry.kt                  # Classic Xposed API 82 entry (process-level idempotent guard)
├── SettingsActivity.kt           # Material 3 Compose app (LSPosed entry & launcher icon toggle)
├── core/
│   ├── i18n/AppStrings.kt        # Zero-dependency EN/ZH strings shared by app and host overlay
│   ├── model/ModuleConfig.kt     # Immutable config, snapshots, and safe bounds
│   └── logic/
│       ├── DisciplineEngine.kt   # Pure Kotlin state machine (break/cooldown/quota/curfew)
│       ├── FeedMatcher.kt        # Douyin feed fragment classifier and safe-screen allowlist
│       └── TimeFormatter.kt      # Countdown and duration formatting helpers
├── ipc/
│   ├── BridgeContract.kt         # Cross-process config, heartbeat, and stats protocol
│   ├── BridgeProvider.kt         # Binder IPC ContentProvider bridge
│   └── LocalStore.kt             # Private local-only persistence
├── hook/
│   ├── AudioSilencer.kt          # TTVideoEngine + AudioTrack focus-gated silencer
│   ├── FeedGuard.kt              # Host fragment lifecycle, hot-sync, and early-lock handler
│   └── OverlayRenderer.kt        # Dependency-free native AMOLED overlay, picker, and pill
└── ui/
    ├── theme/Theme.kt            # Material 3 + Android 12+ Dynamic Color theme
    ├── MainScreen.kt             # 3-tab navigation (Focus / Rules / Insights) + language toggle
    ├── screens/                  # HomeTab / RulesTab / InsightsTab
    ├── components/               # Vector icons and live overlay mock card
    └── previews/ScreenPreviews.kt # Compose Preview gallery (ZH & EN)
```

---

## Installation & Usage

1. Download and install the APK from [Releases](../../releases) (or build from source).
2. Enable **Douyin Feed Blocker** in **LSPosed Manager** and select **Douyin (`com.ss.android.ugc.aweme`)** as the only scope.
3. Force-stop and relaunch Douyin. Home feeds immediately open into the minimal pure-black shield.
4. Open the app from your launcher or LSPosed Manager to customize rules or switch language; changes hot-sync automatically.

---

## Building & Testing

Requires **JDK 17+** (JDK 21 recommended) and **Android SDK (API 35)**.

```bash
# Run pure Kotlin unit tests (state machine, matcher, i18n)
./gradlew testDebugUnitTest

# Build Debug APK
./gradlew assembleDebug
# Output: app/build/outputs/apk/debug/app-debug.apk

# Build Release APK (signed automatically if local keystore.properties exists)
./gradlew assembleRelease
```

---

## Compatibility

- **Android & Framework**: Android 8.1 to Android 17 (`minSdk 26`), compatible with LSPosed v1.9 through v2.x (Classic Xposed API 82).
- **Target App**: Verified end-to-end on Douyin `41.3.0`. If future Douyin updates change home fragment names, enable **Diagnostic logging** in Insights to inspect matched views in `logcat`.

---

## Safety & Disclaimer

- **Local UI Shield & Audio Mute Only**: Does not modify, crack, or repackage Douyin, and never touches networking, authentication, request signing, or payments.
- **Zero Permissions & Zero Telemetry**: All preferences and 7-day charts stay strictly in private local storage.
- This is an independent third-party open-source project unaffiliated with ByteDance or Douyin.
- Intended solely for personal digital wellbeing and self-discipline. Use at your own discretion and comply with applicable terms of service and local laws.

---

## License

Licensed under [GPL-3.0](LICENSE).
