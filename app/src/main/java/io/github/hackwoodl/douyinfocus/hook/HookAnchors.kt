package io.github.hackwoodl.douyinfocus.hook

/**
 * 抖音宿主版本相关锚点集中区（基于抖音 41.3.0 实机 APK DEX 核验）。
 * 若抖音跨大版本升级导致局部失效，优先检查并更新本文件、FeedMatcher 与 DouyinBottomBarMatcher。
 */
object HookAnchors {
    val FRAGMENT_BASE_CLASSES = listOf("androidx.fragment.app.Fragment")
    val FRAGMENT_LIFECYCLE_METHODS = listOf("onResume", "onViewCreated")
    const val FEED_FRAGMENT_BASE_CLASS = "com.ss.android.ugc.aweme.feed.ui.FeedFragment"

    // 字节系播放器三层静音锚点（Native JNI TTPlayer + Java TTVideoEngine + AudioTrack）
    const val TT_PLAYER_CLASS = "com.ss.ttm.player.TTPlayer"
    const val TT_PLAYER_OPTION_IS_MUTE = 12
    const val TT_VIDEO_ENGINE_CLASS = "com.ss.ttvideoengine.TTVideoEngine"

    val PLAYER_ENGINE_CLASSES = listOf(TT_VIDEO_ENGINE_CLASS)
    val PLAYER_CAPTURE_METHODS = listOf(
        "play", "start", "resume", "prepare", "prepareAsync", "setSurface", "setDataSource"
    )
    val PLAYER_PLAYBACK_START_METHODS = setOf("play", "start", "resume")
    val PLAYER_MUTE_METHODS = listOf("setIsMute", "setMute", "setMuted")
    val PLAYER_STOP_METHODS = listOf("stop")
    val PLAYER_RELEASE_METHODS = listOf("release", "releaseAsync")

    // 抖音 41.3.0 底部导航栏真实类锚点
    const val BOTTOM_TAB_VIEW_CLASS = "com.ss.android.ugc.aweme.homepage.tab.ui.bottom.BottomTab"
    const val BOTTOM_TAB_CONTAINER_CLASS = "com.ss.android.ugc.aweme.homepage.tab.bottom.ui.tabbar.container.MainBottomTabContainer"
    const val FRAGMENT_TAB_HOST_CLASS = "com.bytedance.ies.uikit.tabhost.FragmentTabHost"

    // 高位安全的 View.setTag key（(key ushr 24) >= 2）
    const val KEY_OVERLAY_REF = 0x0D000001
    const val KEY_KEEPER = 0x0D000002
    const val KEY_DUMPED = 0x0D000003
    const val KEY_FEED_KEY = 0x0D000004
    const val KEY_OVERLAY_VERSION = 0x0D000005
    const val KEY_TAB_ID = 0x0D000006
    const val KEY_TAB_KIND = 0x0D000007
    const val KEY_HIDDEN_BY_MODULE = 0x0D000008
    const val KEY_BOTTOM_BAR_GUARDED = 0x0D000009

    const val OVERLAY_TAG = "douyin_focus_overlay"
    const val MAX_TREE_DEPTH = 60

    // 抖音进程侧私有 prefs（保存放风计时状态，抗 force-stop 重启）
    const val TIMER_SP_NAME = "dhh_timer"
    const val TIMER_KEY_STARTED_WALL = "session_started_wall"
    const val TIMER_KEY_STARTED_MONO = "session_started_mono"
    const val TIMER_KEY_BROWSE_WALL = "browse_until"
    const val TIMER_KEY_BROWSE_MONO = "browse_until_mono"
    const val TIMER_KEY_COOLDOWN_WALL = "cooldown_until"
    const val TIMER_KEY_COOLDOWN_MONO = "cooldown_until_mono"
    const val TIMER_KEY_PLANNED_MIN = "planned_minutes"
    const val TIMER_KEY_SETTLED = "settled"
}
