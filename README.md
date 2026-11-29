# 抖音信息流屏蔽（DouyinHomeHider）

**简体中文** | [English](README_EN.md)

一个 LSPosed / Xposed 自律模块：将抖音（`com.ss.android.ugc.aweme`）首页推荐、关注、朋友、同城、直播、商城、热点等信息流切换为**极简 AMOLED 纯黑并彻底静音**，仅保留搜索、私信与个人主页；搜索结果、私信分享、视频详情和主页作品照常播放。

<p align="center">
  <img src="docs/screenshots/blackout.png" width="240" alt="首页极简纯黑遮罩" />
  &nbsp;&nbsp;
  <img src="docs/screenshots/cooldown.png" width="240" alt="2 小时冷静期锁定" />
</p>

## 功能

- **极简纯黑 + 三层静音**：屏蔽首页全部信息流并静音（含直播），纯本地 UI 遮挡，不碰网络、登录与签名。
- **限时放风与冷静期**：支持 `5 / 10 / 15 分钟` 或自定义放风（默认 15 分钟），结束后强制黑屏 2 小时，墙钟与单调时钟双校验防改时间。
- **0 遮挡微胶囊 + 提前结束**：悬浮倒计时默认仅最后 1 分钟显示，并支持在应用主页一键提前结束并热同步锁屏。
- **可选进阶规则**：每日总配额上限、夜间 / 专注宵禁（默认关闭，按需开启）。
- **Material 3 与双语**：配置免重启热同步，内置中英文切换，支持从 LSPosed 管理器直接打开设置页，纯本地 7 天统计。

## 使用

1. 前往 [Releases](../../releases) 下载安装 APK。
2. 在 LSPosed 启用模块，作用域仅勾选 **抖音（`com.ss.android.ugc.aweme`）**。
3. 彻底退出并重启抖音即可生效。

## 编译

需要 JDK 17+ 与 Android SDK（API 35）：

```bash
./gradlew testDebugUnitTest assembleDebug
```

## 兼容性与声明

- 支持 Android 8.1 至 17、LSPosed v1.9 至 v2.x，已在抖音 `41.3.0` 实测通过。
- 本项目为第三方个人开源工具，与字节跳动 / 抖音官方无任何关联，仅用于个人数字健康与自律；零联网、零数据收集，请自行评估使用风险。

## 协议

[GPL-3.0](LICENSE)
