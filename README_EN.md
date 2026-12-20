# DouyinFocus

[简体中文](README.md) | **English**

An LSPosed / Xposed self-discipline module for Douyin. Blocks passive recommendation feeds to stop endless scrolling, while keeping active search, DMs, and profiles unaffected.

<p align="center">
  <img src="docs/screenshots/blackout.png" width="240" alt="Minimal AMOLED blackout shield" />
  &nbsp;&nbsp;
  <img src="docs/screenshots/cooldown.png" width="240" alt="2-hour cooldown lock" />
</p>

## Features

- **Pure-Black Shield & Zero-Leak Mute**: Locally blacks out passive home feeds with an optional hot-toggleable Following allowlist (off by default). Tri-layer muting (`TTPlayer` JNI + `TTVideoEngine` + `AudioTrack`) stops cold-start leaks and resumes paused playback automatically on break.
- **Timed Breaks / Permanent Block**: Default 15 min break (30 min default custom cap) followed by 2h mandatory cooldown with one-tap early lock, or turn on Permanent Block Mode to lock immediately and remove break access.
- **Optional Limits & Bottom-Bar Cleanup**: Daily quota cap, scheduled curfew, and independent toggles to hide Friends / Mall / `+` / Messages tabs (all off by default; Home and Me are always kept, and hiding the active tab switches back to Home).
- **Native Experience & Configurable Logging**: Material 3 UI, EN/ZH switching, zero-autostart live config sync via LSPosed `XSharedPreferences`, and configurable logging policy (Off / Errors only / Verbose with entry cap).

## Usage

1. Download and install the APK from [Releases](../../releases).
2. Enable the module in LSPosed and select **Douyin** only.
3. Force-stop and relaunch Douyin.

## Build

Requires JDK 17+ and Android SDK (API 35):

```bash
./gradlew testDebugUnitTest assembleDebug
```

## Notes & License

- Supports Android 8.1 to 17 and LSPosed v1.9 to v2.x; verified on Douyin `41.3.0`.
- Unofficial third-party project unaffiliated with ByteDance or Douyin. Zero network access or telemetry; for personal digital wellbeing only.
- Licensed under [GPL-3.0](LICENSE).
