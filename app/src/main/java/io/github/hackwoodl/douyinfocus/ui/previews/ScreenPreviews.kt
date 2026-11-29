package io.github.hackwoodl.douyinfocus.ui.previews

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.hackwoodl.douyinfocus.core.model.AppLanguage
import io.github.hackwoodl.douyinfocus.core.model.BlockReason
import io.github.hackwoodl.douyinfocus.core.model.DailyUsageRecord
import io.github.hackwoodl.douyinfocus.core.model.GateDecision
import io.github.hackwoodl.douyinfocus.core.model.HeartbeatInfo
import io.github.hackwoodl.douyinfocus.core.model.ModuleConfig
import io.github.hackwoodl.douyinfocus.core.model.SessionLogEntry
import io.github.hackwoodl.douyinfocus.core.model.UsageSummary
import io.github.hackwoodl.douyinfocus.ui.MainScreen
import io.github.hackwoodl.douyinfocus.ui.components.OverlayMockCard
import io.github.hackwoodl.douyinfocus.ui.theme.DouyinFocusTheme

private const val SAMPLE_NOW = 1_795_970_000_000L

private fun sampleSummary(): UsageSummary {
    val days = listOf(
        DailyUsageRecord("2026-11-23", interceptedCount = 8, sessionsCount = 1, browsedMinutes = 15),
        DailyUsageRecord("2026-11-24", interceptedCount = 12, sessionsCount = 0, browsedMinutes = 0),
        DailyUsageRecord("2026-11-25", interceptedCount = 6, sessionsCount = 2, browsedMinutes = 25),
        DailyUsageRecord("2026-11-26", interceptedCount = 9, sessionsCount = 1, browsedMinutes = 10, earlyEndedCount = 1),
        DailyUsageRecord("2026-11-27", interceptedCount = 5, sessionsCount = 0, browsedMinutes = 0),
        DailyUsageRecord("2026-11-28", interceptedCount = 11, sessionsCount = 1, browsedMinutes = 15),
        DailyUsageRecord("2026-11-29", interceptedCount = 7, sessionsCount = 1, browsedMinutes = 12, earlyEndedCount = 1)
    )
    return UsageSummary(
        today = days.last(),
        last7Days = days,
        recentSessions = listOf(
            SessionLogEntry(SAMPLE_NOW - 3_600_000L, plannedMinutes = 15, actualMinutes = 12, endedEarly = true),
            SessionLogEntry(SAMPLE_NOW - 86_400_000L, plannedMinutes = 15, actualMinutes = 15, endedEarly = false),
            SessionLogEntry(SAMPLE_NOW - 2 * 86_400_000L, plannedMinutes = 10, actualMinutes = 6, endedEarly = true)
        ),
        heartbeat = HeartbeatInfo("41.3.0", 410301L, SAMPLE_NOW - 60_000L, 12345),
        streakDays = 7
    )
}

@Preview(name = "Home Dark (ZH Browsing)", widthDp = 390, heightDp = 820, uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
fun HomeDarkPreview() {
    DouyinFocusTheme(darkTheme = true, dynamicColor = false) {
        MainScreen(
            config = ModuleConfig(language = AppLanguage.ZH),
            summary = sampleSummary(),
            gateDecision = GateDecision.Allow(
                browseRemainingMs = (12 * 60 + 34) * 1000L,
                isFromTimer = true
            ),
            installedDouyinVersion = "41.3.0",
            launcherIconHidden = false,
            nowWallMs = SAMPLE_NOW,
            onUpdateConfig = {},
            onEndBrowseEarly = {},
            onToggleLauncherIconHidden = {},
            onClearStats = {},
            onOpenDouyin = {},
            initialTab = 0
        )
    }
}

@Preview(name = "Home Light (English)", widthDp = 390, heightDp = 820, uiMode = Configuration.UI_MODE_NIGHT_NO, showBackground = true)
@Composable
fun HomeLightPreview() {
    DouyinFocusTheme(darkTheme = false, dynamicColor = false) {
        MainScreen(
            config = ModuleConfig(language = AppLanguage.EN),
            summary = sampleSummary(),
            gateDecision = GateDecision.Allow(
                browseRemainingMs = (12 * 60 + 34) * 1000L,
                isFromTimer = true
            ),
            installedDouyinVersion = "41.3.0",
            launcherIconHidden = false,
            nowWallMs = SAMPLE_NOW,
            onUpdateConfig = {},
            onEndBrowseEarly = {},
            onToggleLauncherIconHidden = {},
            onClearStats = {},
            onOpenDouyin = {},
            initialTab = 0
        )
    }
}

@Preview(name = "Rules Dark (ZH)", widthDp = 390, heightDp = 980, uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
fun RulesDarkPreview() {
    DouyinFocusTheme(darkTheme = true, dynamicColor = false) {
        MainScreen(
            config = ModuleConfig(language = AppLanguage.ZH),
            summary = sampleSummary(),
            gateDecision = GateDecision.Block(reason = BlockReason.READY_TO_BROWSE, allowedMaxMinutes = 30),
            installedDouyinVersion = "41.3.0",
            launcherIconHidden = false,
            nowWallMs = SAMPLE_NOW,
            onUpdateConfig = {},
            onEndBrowseEarly = {},
            onToggleLauncherIconHidden = {},
            onClearStats = {},
            onOpenDouyin = {},
            initialTab = 1
        )
    }
}

@Preview(name = "Insights Dark (ZH + Language)", widthDp = 390, heightDp = 1120, uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
fun InsightsDarkPreview() {
    DouyinFocusTheme(darkTheme = true, dynamicColor = false) {
        MainScreen(
            config = ModuleConfig(language = AppLanguage.ZH),
            summary = sampleSummary(),
            gateDecision = GateDecision.Block(reason = BlockReason.READY_TO_BROWSE, allowedMaxMinutes = 30),
            installedDouyinVersion = "41.3.0",
            launcherIconHidden = false,
            nowWallMs = SAMPLE_NOW,
            onUpdateConfig = {},
            onEndBrowseEarly = {},
            onToggleLauncherIconHidden = {},
            onClearStats = {},
            onOpenDouyin = {},
            initialTab = 2
        )
    }
}

@Preview(name = "Overlay States (ZH & EN)", widthDp = 390, heightDp = 980, uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
fun OverlayStatesPreview() {
    DouyinFocusTheme(darkTheme = true, dynamicColor = false) {
        Surface(color = Color(0xFF0A0C10)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF0A0C10))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text("简体中文极简纯黑（提示语默认关闭）", color = Color(0xFF9AA4B2), style = MaterialTheme.typography.labelMedium)
                OverlayMockCard(
                    config = ModuleConfig(showHint = false, language = AppLanguage.ZH),
                    decision = GateDecision.Block(
                        reason = BlockReason.READY_TO_BROWSE,
                        allowedMaxMinutes = 30,
                        interceptedToday = 5,
                        dailyUsedMinutes = 15
                    ),
                    compact = true
                )

                Text("English Minimal AMOLED Black (Cooldown)", color = Color(0xFF9AA4B2), style = MaterialTheme.typography.labelMedium)
                OverlayMockCard(
                    config = ModuleConfig(showHint = false, language = AppLanguage.EN),
                    decision = GateDecision.Block(
                        reason = BlockReason.COOLDOWN,
                        cooldownRemainingMs = (1 * 3600 + 54 * 60 + 18) * 1000L,
                        interceptedToday = 8,
                        dailyUsedMinutes = 15
                    ),
                    compact = true
                )
            }
        }
    }
}
