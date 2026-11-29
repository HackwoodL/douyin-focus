# Douyin Feed Blocker (DouyinHomeHider)

[简体中文](README.md) | **English**

An LSPosed / Xposed self-discipline module for **Douyin** (`com.ss.android.ugc.aweme`). Replaces home recommendation feeds (For You, Following, Friends, Nearby, Live, Mall, Hot, etc.) with a **minimal AMOLED pure-black shield and audio mute**, while keeping Search, DMs, Profiles, and video detail pages working normally.

<p align="center">
  <img src="docs/screenshots/blackout.png" width="240" alt="Minimal AMOLED blackout shield" />
  &nbsp;&nbsp;
  <img src="docs/screenshots/cooldown.png" width="240" alt="2-hour cooldown lock" />
</p>

## Features

- **Pure-Black Shield & Tri-Layer Mute**: Blocks home feeds and mutes playback (including livestreams) locally without touching networking, login, or signing.
- **Timed Breaks & Cooldown**: Quick picker (`5 / 10 / 15 min` or custom, default 15 min) followed by a 2-hour mandatory blackout, backed by dual wall + monotonic clocks.
- **Unobstructed Pill & Early Lock**: Floating countdown defaults to the final 60 seconds only, plus one-tap **End now** live-synced from the app.
- **Optional Guardrails**: Daily quota cap and scheduled curfew (off by default).
- **Material 3 & Bilingual**: Live hot-sync without restarting Douyin, built-in EN/ZH switching, direct entry from LSPosed Manager, and local-only 7-day stats.

## Usage

1. Download and install the APK from [Releases](../../releases).
2. Enable the module in LSPosed and select **Douyin (`com.ss.android.ugc.aweme`)** only.
3. Force-stop and relaunch Douyin.

## Build

Requires JDK 17+ and Android SDK (API 35):

```bash
./gradlew testDebugUnitTest assembleDebug
```

## Compatibility & Disclaimer

- Android 8.1 to 17, LSPosed v1.9 to v2.x; verified on Douyin `41.3.0`.
- Unofficial third-party open-source project unaffiliated with ByteDance or Douyin. Zero network access or telemetry; intended solely for personal digital wellbeing.

## License

[GPL-3.0](LICENSE)
