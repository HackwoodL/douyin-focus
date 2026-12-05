package io.github.hackwoodl.douyinfocus.core.logic

import io.github.hackwoodl.douyinfocus.core.model.ModuleConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DouyinFocusPolicyTest {

    @Test
    fun followAllowlistOnlyBypassesFollowingFeed() {
        val defaultCfg = ModuleConfig()
        assertTrue(DouyinFocusPolicy.shouldShieldFeed("feed_recommend", defaultCfg))
        assertTrue(DouyinFocusPolicy.shouldShieldFeed(FeedMatcher.FEED_FOLLOWING_KEY, defaultCfg))

        val allowFollowCfg = ModuleConfig(allowFollowTab = true)
        assertTrue(DouyinFocusPolicy.shouldShieldFeed("feed_recommend", allowFollowCfg))
        assertTrue(DouyinFocusPolicy.shouldShieldFeed("feed_live", allowFollowCfg))
        assertFalse(DouyinFocusPolicy.shouldShieldFeed(FeedMatcher.FEED_FOLLOWING_KEY, allowFollowCfg))

        val disabledCfg = ModuleConfig(masterEnabled = false, allowFollowTab = false)
        assertFalse(DouyinFocusPolicy.shouldShieldFeed("feed_recommend", disabledCfg))
    }

    @Test
    fun mainHostActivityFilterMatchesOnlyMainHost() {
        assertTrue(FeedMatcher.isMainHostActivityName("com.ss.android.ugc.aweme.main.MainActivity"))
        assertTrue(FeedMatcher.isMainHostActivityName("com.ss.android.ugc.aweme.splash.SplashActivity"))
        assertFalse(FeedMatcher.isMainHostActivityName("com.ss.android.ugc.aweme.im.business.menusettingpage.IMChatMenuMainActivity"))
        assertFalse(FeedMatcher.isMainHostActivityName("com.ss.android.ugc.aweme.search.activity.SearchResultActivity"))
    }

    @Test
    fun pausedEngineTrackerResumesMostRecentSilencerPausedEngineOnly() {
        val tracker = DouyinFocusPolicy.PausedEngineTracker()
        val preloaded = Any()
        val oldActive = Any()
        val latestActive = Any()
        val hostPaused = Any()

        // Preloaded engine never requested playback -> should not be paused/resumed
        assertFalse(tracker.shouldSilencerPause(preloaded))
        assertFalse(tracker.onSilencerPaused(preloaded))

        tracker.onPlaybackRequested(oldActive)
        assertTrue(tracker.shouldSilencerPause(oldActive))
        assertTrue(tracker.onSilencerPaused(oldActive))
        assertFalse(tracker.shouldSilencerPause(oldActive))

        tracker.onPlaybackRequested(hostPaused)
        tracker.onHostPausedOrStopped(hostPaused)
        assertFalse(tracker.shouldSilencerPause(hostPaused))

        tracker.onPlaybackRequested(latestActive)
        assertTrue(tracker.onSilencerPaused(latestActive))

        // Drain returns newest-first and clears tracker
        val toResume = tracker.drainEnginesToResume()
        assertEquals(listOf(latestActive, oldActive), toResume)
        assertEquals(0, tracker.pausedCount())
    }
}
