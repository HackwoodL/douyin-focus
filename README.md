# 抖音信息流屏蔽（DouyinHomeHider）

**简体中文** | [English](README_EN.md)

一个 LSPosed / Xposed 自律模块：屏蔽抖音首页的被动推送信息流，避免无止境刷手机；主动搜索、私信聊天与个人主页均不受影响。

<p align="center">
  <img src="docs/screenshots/blackout.png" width="240" alt="首页极简纯黑遮罩" />
  &nbsp;&nbsp;
  <img src="docs/screenshots/cooldown.png" width="240" alt="2 小时冷静期锁定" />
</p>

## 功能

- **纯黑静音**：屏蔽首页推送流并彻底静音，纯本地遮挡。
- **限时放风**：默认单次 15 分钟，结束后强制黑屏 2 小时，支持提前结束。
- **可选约束**：支持每日配额上限与时段宵禁（默认关闭）。
- **原生体验**：Material 3 界面、中英切换，配置免重启生效。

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
