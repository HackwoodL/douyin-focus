package io.github.hackwoodl.douyinfocus.core.logic

import io.github.hackwoodl.douyinfocus.core.model.ModuleConfig
import java.util.WeakHashMap

/**
 * 纯 Kotlin 的焦点静音、关注页放行与播放器续播追踪策略，方便 JVM 单元测试全覆盖。
 */
object DouyinFocusPolicy {

    /**
     * 判断指定 feedKey 在当前配置下是否需要被屏蔽。
     * 开启「放行关注页」后，feed_following 自动免遮挡与静音；其余信息流照常受自律状态机管控。
     */
    fun shouldShieldFeed(feedKey: String?, config: ModuleConfig): Boolean {
        if (!config.masterEnabled) return false
        if (feedKey == FeedMatcher.FEED_FOLLOWING_KEY && config.allowFollowTab) {
            return false
        }
        return true
    }

    /**
     * 基于 WeakHashMap 跟踪被静音器暂停的 TTVideoEngine 实例。
     * 区分「真正请求过播放并被我们暂停」与「仅后台预加载 / 被宿主主动暂停」的引擎，
     * 确保放风解除静音或开启关注放行时只恢复当前视频，不误触预加载视频，且避免周期性重复调用 pause()。
     */
    class PausedEngineTracker {
        private val wantedPlayOrder = WeakHashMap<Any, Long>()
        private val pausedBySilencerOrder = WeakHashMap<Any, Long>()
        private var seq = 0L

        fun onPlaybackRequested(engine: Any) {
            val next = ++seq
            wantedPlayOrder[engine] = next
            pausedBySilencerOrder.remove(engine)
        }

        fun onSilencerPaused(engine: Any): Boolean {
            val order = wantedPlayOrder[engine] ?: return false
            pausedBySilencerOrder[engine] = order
            return true
        }

        fun isAlreadyPausedBySilencer(engine: Any): Boolean =
            pausedBySilencerOrder.containsKey(engine)

        fun shouldSilencerPause(engine: Any): Boolean =
            wantedPlayOrder.containsKey(engine) && !pausedBySilencerOrder.containsKey(engine)

        fun onHostPausedOrStopped(engine: Any) {
            wantedPlayOrder.remove(engine)
            pausedBySilencerOrder.remove(engine)
        }

        fun onReleased(engine: Any) {
            wantedPlayOrder.remove(engine)
            pausedBySilencerOrder.remove(engine)
        }

        fun drainEnginesToResume(): List<Any> {
            if (pausedBySilencerOrder.isEmpty()) return emptyList()
            val ordered = pausedBySilencerOrder.entries
                .sortedByDescending { it.value }
                .map { it.key }
            pausedBySilencerOrder.clear()
            return ordered
        }

        fun pausedCount(): Int = pausedBySilencerOrder.size
    }
}
