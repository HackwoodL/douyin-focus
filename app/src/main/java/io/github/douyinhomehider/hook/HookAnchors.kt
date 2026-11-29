package io.github.douyinhomehider.hook

/**
 * 抖音宿主版本相关锚点集中区。
 * 若抖音跨大版本升级导致局部失效，优先检查并更新本文件与 FeedMatcher。
 */
object HookAnchors {
    val FRAGMENT_BASE_CLASSES = listOf("androidx.fragment.app.Fragment")
    val FRAGMENT_LIFECYCLE_METHODS = listOf("onResume", "onViewCreated")

    val PLAYER_ENGINE_CLASSES = listOf("com.ss.ttvideoengine.TTVideoEngine")
    val PLAYER_CAPTURE_METHODS = listOf(
        "play", "start", "resume", "prepare", "prepareAsync", "setSurface", "setDataSource"
    )
    val PLAYER_MUTE_METHODS = listOf("setIsMute", "setMute", "setMuted")
    val PLAYER_PAUSE_METHODS = listOf("pause", "stop")

    // 高位安全的 View.setTag key（(key ushr 24) >= 2）
    const val KEY_OVERLAY_REF = 0x0D000001
    const val KEY_KEEPER = 0x0D000002
    const val KEY_DUMPED = 0x0D000003
    const val KEY_FEED_KEY = 0x0D000004
    const val KEY_OVERLAY_VERSION = 0x0D000005

    const val OVERLAY_TAG = "douyin_home_hider_overlay_v2"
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
