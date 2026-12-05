package io.github.hackwoodl.douyinfocus.core.logic

import io.github.hackwoodl.douyinfocus.core.i18n.AppStrings
import io.github.hackwoodl.douyinfocus.core.model.AppLanguage
import io.github.hackwoodl.douyinfocus.core.model.BlockReason
import io.github.hackwoodl.douyinfocus.core.model.DailyUsageRecord
import io.github.hackwoodl.douyinfocus.core.model.FloatingPillMode
import io.github.hackwoodl.douyinfocus.core.model.GateDecision
import io.github.hackwoodl.douyinfocus.core.model.ModuleConfig
import io.github.hackwoodl.douyinfocus.core.model.TimerSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class DisciplineEngineTest {

    private val defaultConfig = ModuleConfig()

    @Test
    fun defaultsMatchUserDecisions() {
        assertEquals(15, defaultConfig.defaultSessionMinutes)
        assertEquals(30, defaultConfig.maxSessionMinutes)
        assertEquals(120, defaultConfig.cooldownMinutes)
        assertFalse(defaultConfig.showHint)
        assertEquals(FloatingPillMode.LAST_MINUTE, defaultConfig.floatingPillMode)
        assertFalse(defaultConfig.dailyLimitEnabled)
        assertFalse(defaultConfig.curfewEnabled)
        assertFalse(defaultConfig.permanentBlockMode)
        assertFalse(defaultConfig.allowFollowTab)
        assertFalse(defaultConfig.hideFriendsTab)
        assertFalse(defaultConfig.hideMallTab)
        assertFalse(defaultConfig.hidePublishButton)
        assertFalse(defaultConfig.hideMessagesTab)
        assertEquals(listOf(5, 10, 15), ModuleConfig.QUICK_DURATIONS_MIN)
    }

    @Test
    fun permanentBlockModeImmediatelyOverridesActiveBreak() {
        val nowWall = 1_700_000_000_000L
        val nowMono = 200_000L
        val today = DailyUsageRecord("2026-12-05")
        val (snap, _) = DisciplineEngine.startSession(defaultConfig, 15, today, nowWall, nowMono)

        // Turning on Permanent Block Mode (timerEnabled = false) while browsing must lock immediately
        val permCfg = defaultConfig.copy(timerEnabled = false)
        assertTrue(permCfg.permanentBlockMode)
        val decision = DisciplineEngine.evaluateGate(
            permCfg, snap, today,
            nowWallMs = nowWall + 3 * 60_000L,
            nowElapsedMs = nowMono + 3 * 60_000L,
            minuteOfDay = 12 * 60
        )
        assertTrue(decision is GateDecision.Block)
        val block = decision as GateDecision.Block
        assertEquals(BlockReason.TIMER_DISABLED, block.reason)
        assertFalse(block.canStartBrowse)
    }

    @Test
    fun startSessionGrants15MinAnd2HourCooldownByDefault() {
        val nowWall = 1_700_000_000_000L
        val nowMono = 500_000L
        val today = DailyUsageRecord("2026-11-29")

        val (snap, granted) = DisciplineEngine.startSession(defaultConfig, 15, today, nowWall, nowMono)
        assertEquals(15, granted)
        assertEquals(nowWall + 15 * 60_000L, snap.browseUntilWallMs)
        assertEquals(nowWall + 135 * 60_000L, snap.cooldownUntilWallMs)

        // 放风第 5 分钟应放行
        val during = DisciplineEngine.evaluateGate(
            defaultConfig, snap, today,
            nowWallMs = nowWall + 5 * 60_000L,
            nowElapsedMs = nowMono + 5 * 60_000L,
            minuteOfDay = 12 * 60
        )
        assertTrue(during is GateDecision.Allow)
        assertEquals(10 * 60_000L, (during as GateDecision.Allow).browseRemainingMs)

        // 放风刚满 15 分钟应进入 2 小时冷静期
        val inCooldown = DisciplineEngine.evaluateGate(
            defaultConfig, snap, today,
            nowWallMs = nowWall + 15 * 60_000L + 1000L,
            nowElapsedMs = nowMono + 15 * 60_000L + 1000L,
            minuteOfDay = 12 * 60 + 15
        )
        assertTrue(inCooldown is GateDecision.Block)
        val block = inCooldown as GateDecision.Block
        assertEquals(BlockReason.COOLDOWN, block.reason)
        assertEquals(120 * 60_000L - 1000L, block.cooldownRemainingMs)
        assertFalse(block.canStartBrowse)

        // 2 小时冷静期结束后恢复可放风
        val afterCooldown = DisciplineEngine.evaluateGate(
            defaultConfig, snap, today,
            nowWallMs = nowWall + 135 * 60_000L + 1000L,
            nowElapsedMs = nowMono + 135 * 60_000L + 1000L,
            minuteOfDay = 14 * 60 + 15
        )
        assertTrue(afterCooldown is GateDecision.Block)
        assertEquals(BlockReason.READY_TO_BROWSE, (afterCooldown as GateDecision.Block).reason)
        assertTrue(afterCooldown.canStartBrowse)
    }

    @Test
    fun earlyEndLocksImmediatelyAndStartsFullCooldown() {
        val nowWall = 1_700_000_000_000L
        val nowMono = 100_000L
        val today = DailyUsageRecord("2026-11-29")

        val (snap, _) = DisciplineEngine.startSession(defaultConfig, 15, today, nowWall, nowMono)
        val stopWall = nowWall + 4 * 60_000L
        val stopMono = nowMono + 4 * 60_000L

        val settlement = DisciplineEngine.settleSession(defaultConfig, snap, stopWall, stopMono, endedEarly = true)
        assertTrue(settlement.endedEarly)
        assertEquals(4, settlement.actualMinutes)
        assertEquals(stopWall + 120 * 60_000L, settlement.updatedSnapshot.cooldownUntilWallMs)

        val decision = DisciplineEngine.evaluateGate(
            defaultConfig, settlement.updatedSnapshot, today,
            nowWallMs = stopWall + 1000L,
            nowElapsedMs = stopMono + 1000L,
            minuteOfDay = 12 * 60
        )
        assertTrue(decision is GateDecision.Block)
        assertEquals(BlockReason.COOLDOWN, (decision as GateDecision.Block).reason)
    }

    @Test
    fun overnightCurfewBlocksOnlyWhenEnabled() {
        val cfg = defaultConfig.copy(curfewEnabled = true, curfewStartMinute = 23 * 60, curfewEndMinute = 7 * 60)
        assertTrue(DisciplineEngine.isInCurfew(23 * 60 + 30, 23 * 60, 7 * 60))
        assertTrue(DisciplineEngine.isInCurfew(2 * 60, 23 * 60, 7 * 60))
        assertFalse(DisciplineEngine.isInCurfew(7 * 60, 23 * 60, 7 * 60))
        assertFalse(DisciplineEngine.isInCurfew(22 * 60 + 59, 23 * 60, 7 * 60))

        val decision = DisciplineEngine.evaluateGate(
            cfg, TimerSnapshot(), DailyUsageRecord("2026-11-29"),
            nowWallMs = 1_700_000_000_000L, nowElapsedMs = 1000L, minuteOfDay = 1 * 60
        )
        assertEquals(BlockReason.CURFEW, (decision as GateDecision.Block).reason)
    }

    @Test
    fun dailyLimitCapsSessionAndBlocksWhenExhausted() {
        val cfg = defaultConfig.copy(dailyLimitEnabled = true, dailyMaxMinutes = 25, dailyMaxSessions = 2)
        val usage1 = DailyUsageRecord("2026-11-29", sessionsCount = 1, browsedMinutes = 15)

        val d1 = DisciplineEngine.evaluateGate(cfg, TimerSnapshot(), usage1, 1000L, 1000L, 12 * 60) as GateDecision.Block
        assertEquals(BlockReason.READY_TO_BROWSE, d1.reason)
        assertEquals(10, d1.allowedMaxMinutes)

        val usageFull = DailyUsageRecord("2026-11-29", sessionsCount = 2, browsedMinutes = 20)
        val d2 = DisciplineEngine.evaluateGate(cfg, TimerSnapshot(), usageFull, 1000L, 1000L, 12 * 60) as GateDecision.Block
        assertEquals(BlockReason.DAILY_SESSIONS_EXCEEDED, d2.reason)
    }

    @Test
    fun dayResetHourKeepsLateNightOnPreviousDay() {
        val tz = TimeZone.getTimeZone("Asia/Shanghai")
        // 2026-11-29 02:30:00 +08:00 -> dayResetHour=4 => still 2026-11-28
        val cal = java.util.Calendar.getInstance(tz).apply {
            set(2026, java.util.Calendar.NOVEMBER, 29, 2, 30, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        assertEquals("2026-11-28", DisciplineEngine.computeDayKey(cal.timeInMillis, 4, tz))
        cal.set(java.util.Calendar.HOUR_OF_DAY, 4)
        assertEquals("2026-11-29", DisciplineEngine.computeDayKey(cal.timeInMillis, 4, tz))
    }

    @Test
    fun timeFormatterFormatsHoursAndMinutesCleanly() {
        assertEquals("1:59:42", TimeFormatter.formatCountdown((1 * 3600 + 59 * 60 + 42) * 1000L))
        assertEquals("14:05", TimeFormatter.formatCountdown((14 * 60 + 5) * 1000L))
        assertEquals("2 小时", TimeFormatter.formatDurationZh(120))
        assertEquals("1 小时 30 分钟", TimeFormatter.formatDurationZh(90))
        assertEquals("15 分钟", TimeFormatter.formatDurationZh(15))
        assertEquals("23:00", TimeFormatter.formatClockMinute(23 * 60))
    }

    @Test
    fun streakOnlyCountsActiveDays() {
        val onlyToday = listOf(
            DailyUsageRecord("2026-11-29", interceptedCount = 3, sessionsCount = 0, browsedMinutes = 0),
            DailyUsageRecord("2026-11-28"),
            DailyUsageRecord("2026-11-27")
        )
        assertEquals(1, DisciplineEngine.computeStreakDays(onlyToday, defaultConfig))
    }

    @Test
    fun feedMatcherRecognizesDouyin41FeedsAndExcludesSafeScreens() {
        val rec = FeedMatcher.classify("com.ss.android.ugc.aweme.feed.ui.FeedRecommendFragment", true)
        assertEquals(FeedMatcher.MatchResult.Feed("feed_recommend", "推荐"), rec)

        val friends = FeedMatcher.classify("com.ss.android.ugc.aweme.feed.ui.FeedFamiliarFragment", true)
        assertEquals(FeedMatcher.MatchResult.Feed("feed_friends", "朋友"), friends)

        val superMall = FeedMatcher.classify("com.ss.android.ugc.aweme.commerce.sdk.mall.SuperMallFragment", true)
        assertEquals(FeedMatcher.MatchResult.Feed("feed_mall", "商城"), superMall)

        val feedSubclassFallback = FeedMatcher.classify(
            "com.ss.android.ugc.aweme.feed.ui.TimelineCustomChannelFragment",
            isUnderHomeContainer = true,
            isFeedSubclass = true
        )
        assertEquals(FeedMatcher.MatchResult.Feed(FeedMatcher.CATCHALL_KEY, "信息流"), feedSubclassFallback)

        val detailFeedSub = FeedMatcher.classify(
            "com.ss.android.ugc.aweme.pinch.independency.ui.PinchDetailFeedFragment",
            isUnderHomeContainer = false,
            isFeedSubclass = true
        )
        assertEquals(FeedMatcher.MatchResult.Excluded, detailFeedSub)

        val imChat = FeedMatcher.classify("com.ss.android.ugc.aweme.im.sdk.chat.ChatRoomFragment", false)
        assertEquals(FeedMatcher.MatchResult.Excluded, imChat)

        val photosHome = FeedMatcher.classify("com.bytedance.ies.ugc.aweme.photos.detail.flow.page.PhotosPageFragment", true)
        assertEquals(FeedMatcher.MatchResult.Feed(FeedMatcher.CATCHALL_KEY, "精选图文"), photosHome)

        val photosDetail = FeedMatcher.classify("com.bytedance.ies.ugc.aweme.photos.detail.flow.page.PhotosPageFragment", false)
        assertEquals(FeedMatcher.MatchResult.Excluded, photosDetail)

        val search = FeedMatcher.classify("com.ss.android.ugc.aweme.discover.ui.SearchResultFragment", false)
        assertEquals(FeedMatcher.MatchResult.Excluded, search)

        val mainContainer = FeedMatcher.classify("com.ss.android.ugc.aweme.main.MainFragment", false, hasVideoMarker = true)
        assertEquals(FeedMatcher.MatchResult.NonFeed, mainContainer)
    }

    @Test
    fun languageResolutionAndBilingualFormattingWork() {
        assertEquals(AppLanguage.SYSTEM, defaultConfig.language)
        assertFalse(AppLanguage.SYSTEM.resolveIsEnglish(java.util.Locale.SIMPLIFIED_CHINESE))
        assertTrue(AppLanguage.SYSTEM.resolveIsEnglish(java.util.Locale.US))
        assertFalse(AppLanguage.ZH.resolveIsEnglish(java.util.Locale.US))
        assertTrue(AppLanguage.EN.resolveIsEnglish(java.util.Locale.SIMPLIFIED_CHINESE))

        val en = AppStrings.of(AppLanguage.EN)
        val zh = AppStrings.of(AppLanguage.ZH)
        assertEquals("2h", en.formatDuration(120))
        assertEquals("1h 30m", en.formatDuration(90))
        assertEquals("2 小时", zh.formatDuration(120))
        assertEquals("What did you open Douyin to search for?", en.resolveQuote(ModuleConfig.DEFAULT_QUOTE))
        assertEquals("Stay sharp", en.resolveQuote("Stay sharp"))
    }
}
