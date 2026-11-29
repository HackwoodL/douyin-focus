# Douyin Feed Blocker (DouyinHomeHider)

[简体中文](README.md) | **English**

An LSPosed / Xposed self-discipline module for Douyin. Blocks passive recommendation feeds to stop endless scrolling, while keeping active search, DMs, and profiles unaffected.

<p align="center">
  <img src="docs/screenshots/blackout.png" width="240" alt="Minimal AMOLED blackout shield" />
  &nbsp;&nbsp;
  <img src="docs/screenshots/cooldown.png" width="240" alt="2-hour cooldown lock" />
</p>

## Features

- **Pure-Black Mute**: Locally blacks out and mutes home feeds.
- **Timed Breaks**: Default 15 min break followed by 2h cooldown, with one-tap early lock.
- **Optional Limits**: Daily quota cap and scheduled curfew (off by default).
- **Native Experience**: Material 3 UI, EN/ZH switching, and live hot-sync.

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
