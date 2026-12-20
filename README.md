# 抖音自律（DouyinFocus）

**简体中文** | [English](README_EN.md)

一个 LSPosed / Xposed 自律模块：屏蔽抖音首页的被动推送信息流，避免无止境刷手机；主动搜索、私信聊天与个人主页均不受影响。

<p align="center">
  <img src="docs/screenshots/blackout.png" width="240" alt="首页极简纯黑遮罩" />
  &nbsp;&nbsp;
  <img src="docs/screenshots/cooldown.png" width="240" alt="2 小时冷静期锁定" />
</p>

## 功能

- **纯黑遮罩与零漏音**：AMOLED 纯黑本地遮挡首页推荐、直播、热点、商城等被动推送流，提供「放行关注页」热切换开关（默认关闭）；`TTPlayer` JNI + `TTVideoEngine` + `AudioTrack` 三层静音杜绝冷启动漏音，放风开始自动续播。
- **限时放风 / 永久屏蔽**：默认单次 15 分钟（自定义默认上限 30 分钟），结束后强制黑屏 2 小时，支持提前结束；亦可开启独立「永久屏蔽模式」立即锁定并移除放风入口。
- **可选约束与底栏精简**：支持每日配额、时段宵禁，以及独立隐藏底部「朋友 / 商城 / `+` / 消息」标签（均默认关闭，永远保留首页与我，隐藏当前所在标签自动切回首页）。
- **原生体验与轻量日志**：Material 3 界面、中英双语切换，基于 LSPosed `XSharedPreferences` 免重启直读同步（无需自启动权限），内置可配置日志策略（关闭 / 仅错误 / 完整诊断及条数上限）。

## 使用

1. 前往 [Releases](../../releases) 下载安装 APK。
2. 在 LSPosed 启用模块，作用域仅勾选 **抖音**。
3. 彻底退出并重启抖音即可生效。

## 编译

需要 JDK 17+ 与 Android SDK（API 35）：

```bash
./gradlew testDebugUnitTest assembleDebug
```

## 说明与协议

- 支持 Android 8.1 至 17、LSPosed v1.9 至 v2.x，已在抖音 `41.3.0` 实测通过。
- 第三方个人开源工具，与字节跳动 / 抖音官方无任何关联；零联网、零数据收集，仅供个人数字健康使用。
- 开源协议：[GPL-3.0](LICENSE)
