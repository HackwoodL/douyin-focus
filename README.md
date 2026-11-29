# 抖音信息流屏蔽（DouyinHomeHider）

<p align="left">
  <strong>简体中文</strong> | <a href="README_EN.md">English</a>
</p>

一个专注数字健康的 **LSPosed / Xposed** 自律模块：将抖音（`com.ss.android.ugc.aweme`）首页的推荐、关注、朋友、同城、直播、商城、团购、热点、精选、经验等各类信息流整屏切换为**极简 AMOLED 纯黑遮罩并彻底静音**，只保留顶部搜索、私信聊天与个人主页，把刷不完的算法瀑布流克制回「**搜索 + 私信工具**」。

搜索结果、视频详情、私信分享视频与个人主页作品**照常播放与出声**。全程纯本地运行，零联网、零数据上传。

---

## 界面预览

### 抖音内极简纯黑遮罩与冷静期

<p align="center">
  <img src="docs/screenshots/blackout.png" width="260" alt="抖音首页极简纯黑遮罩" />
  &nbsp;&nbsp;
  <img src="docs/screenshots/cooldown.png" width="260" alt="2 小时强制冷静期黑屏锁定" />
</p>

### Material 3 / Material You 自律控制面板

<p align="center">
  <img src="docs/screenshots/home.png" width="230" alt="Material You 专注主页与放风提前结束" />
  &nbsp;&nbsp;
  <img src="docs/screenshots/rules.png" width="230" alt="自律规则与三档悬浮微胶囊设置" />
  &nbsp;&nbsp;
  <img src="docs/screenshots/insights.png" width="230" alt="近 7 天本地自律趋势与诊断页" />
</p>

---

## 核心特性

- **极简 AMOLED 纯黑遮罩**：屏蔽推荐、关注、朋友、同城、直播、商城、团购、热点、精选、经验等信息流，吞掉滑动、点赞与双击手势；黑屏提示语默认关闭（可在规则页按需开启并自定义自律语录）。
- **三层彻底静音**：结合 `TTVideoEngine` 播放器拦截与 `AudioTrack` 静音兜底，并带窗口焦点门控，避免后台或浮窗漏音，同时不影响搜索结果、私信和视频详情页播放。
- **「刷一会儿」限时放风与强制冷静期**：
  - 点击黑屏按钮可快捷选择 **5 / 10 / 15 分钟或自定义时长**（默认 **15 分钟**）。
  - 放风结束后自动恢复黑屏并进入 **2 小时强制冷静期**（可在规则页自由调节）。
  - 墙钟与系统单调时钟双校验，防重启、防修改系统时间绕过。
- **0 遮挡放风微胶囊与「提前结束」**：
  - 悬浮倒计时微胶囊默认采用**「仅最后 1 分钟」**模式，平时画面 100% 无遮挡，仅最后 60 秒浮现极小倒计时（可切换「全程显示」或「不显示」）。
  - 放风期间支持在应用「专注」主页一键点击**「提前结束」**，切回抖音即刻热同步恢复黑屏并进入冷静期。
- **可选进阶约束（默认关闭，按需开启）**：
  - **每日总配额上限**：限制每日累计放风分钟数与次数，支持自定义日切点（默认凌晨 04:00）。
  - **夜间 / 专注宵禁**：支持跨午夜时段（如 `23:00 - 07:00`）全时段硬锁黑屏。
- **Material 3 / Material You 原生体验**：
  - 全 Jetpack Compose 构建，Android 12+ 自动跟随壁纸动态取色，完美适配深浅双色模式与 Android 13+ 莫奈单色主题图标。
  - **完整中英文双语切换**：内置「跟随系统 / 简体中文 / English」语言选择与顶栏快捷切换，同时热同步至抖音内纯黑遮罩与弹窗。
  - 配置通过 Binder IPC (`ContentProvider`) **免重启热同步**至抖音。
  - 支持从 **LSPosed 管理器模块列表直接进入设置页**，也可按需一键隐藏桌面应用图标。
  - 纯本地近 7 天拦截次数、放风时长趋势图与单次放风记录，随时可一键清空。

---

## 架构概览

```text
app/src/main/java/io/github/douyinhomehider/
├── HookEntry.kt                  # Xposed API 82 入口（进程级幂等防重复注入）
├── SettingsActivity.kt           # Material 3 Compose 主设置页（支持 LSPosed 直达与桌面入口切换）
├── core/
│   ├── i18n/AppStrings.kt        # 零依赖中英文双语文案层（设置页与宿主遮罩共享）
│   ├── model/ModuleConfig.kt     # 不可变配置、状态快照与安全边界定义
│   └── logic/
│       ├── DisciplineEngine.kt   # 纯 Kotlin 自律状态机（放风/冷静期/配额/宵禁/防改时间）
│       ├── FeedMatcher.kt        # 抖音信息流 Fragment 识别与白名单规则
│       └── TimeFormatter.kt      # 倒计时与时长格式化工具
├── ipc/
│   ├── BridgeContract.kt         # 跨进程配置、心跳与统计协议
│   ├── BridgeProvider.kt         # Binder IPC ContentProvider 桥
│   └── LocalStore.kt             # 纯本地私有持久化存储
├── hook/
│   ├── AudioSilencer.kt          # TTVideoEngine + AudioTrack 焦点门控静音器
│   ├── FeedGuard.kt              # 宿主生命周期管理、热同步与强锁响应
│   └── OverlayRenderer.kt        # 零依赖原生 AMOLED 纯黑遮罩、快捷选时长弹窗与微胶囊
└── ui/
    ├── theme/Theme.kt            # Material 3 + Android 12+ Dynamic Color 主题
    ├── MainScreen.kt             # 三栏导航框架（专注 / 规则 / 统计）
    ├── screens/                  # HomeTab / RulesTab / InsightsTab
    ├── components/               # 矢量图标与黑屏状态预览组件
    └── previews/ScreenPreviews.kt # Compose Preview 多态预览集
```

---

## 安装与使用

1. 下载并安装 APK（或自行编译）。
2. 在 **LSPosed 管理器** 中启用「抖音信息流屏蔽」，作用域仅勾选 **抖音（`com.ss.android.ugc.aweme`）**。
3. 彻底关闭抖音后重新启动，打开首页即自动进入极简纯黑专注模式。
4. 在应用抽屉或 LSPosed 管理器中打开设置页，调整任意开关或规则后切回抖音即自动热同步生效。

---

## 编译与测试

需要 **JDK 17+**（推荐 JDK 21）与 **Android SDK（API 35）**。

```bash
# 运行纯 Kotlin 核心状态机与匹配规则单元测试
./gradlew testDebugUnitTest

# 构建 Debug APK
./gradlew assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk

# 构建 Release APK（未签名）
./gradlew assembleRelease
```

---

## 兼容性

- **系统与框架**：Android 8.1 至 Android 17（`minSdk 26`），兼容 LSPosed v1.9 至 v2.x（经典 Xposed API 82）。
- **宿主版本**：已在抖音 `41.3.0` 真机完整实测通过；若未来抖音大幅重构首页 Fragment 结构，可在设置页「统计 -> 诊断日志模式」中开启日志以便快速适配。

---

## 安全与免责声明

- **纯本地 UI 遮挡与播放静音**：不修改、不破解、不重打包抖音客户端，不触碰网络请求、账号登录、接口签名或支付逻辑。
- **零权限、零联网、零上传**：所有配置与 7 天统计仅保存在本机应用私有目录。
- 本项目为第三方个人开源作品，与字节跳动 / 抖音官方无任何关联，「抖音」为其各自权利人的商标。
- 仅供个人数字健康与自律使用，请自行评估使用风险并遵守相关服务条款与当地法律法规。

---

## 开源协议

本项目基于 [GPL-3.0](LICENSE) 协议开源。
