package io.github.hackwoodl.douyinfocus.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.hackwoodl.douyinfocus.core.i18n.AppStrings
import io.github.hackwoodl.douyinfocus.core.logic.TimeFormatter
import io.github.hackwoodl.douyinfocus.core.model.BlockReason
import io.github.hackwoodl.douyinfocus.core.model.GateDecision
import io.github.hackwoodl.douyinfocus.core.model.ModuleConfig

/**
 * 与宿主内 OverlayRenderer 1:1 对应的 Compose 实时视觉预览组件：
 * - 嵌入在规则页中供用户即时查看遮罩效果；
 * - 供 Android Compose Preview 侧栏直接渲染验收。
 */
@Composable
fun OverlayMockCard(
    config: ModuleConfig,
    decision: GateDecision.Block,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val s = AppStrings.of(config.language)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Color(0xFF000000))
            .border(1.dp, Color(0x1FFFFFFF), RoundedCornerShape(24.dp))
    ) {
        // 模拟抖音顶部导航栏（保留搜索）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(s.mockTopTabs, color = Color(0x99FFFFFF), fontSize = 11.sp)
            Text(s.mockSearch, color = Color(0xCCFFFFFF), fontSize = 11.sp, fontWeight = FontWeight.Medium)
        }

        // 中央遮罩主体
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (compact) 16.dp else 22.dp, vertical = if (compact) 18.dp else 30.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                val (badgeText, badgeBg, badgeFg, badgeStroke) = when (decision.reason) {
                    BlockReason.READY_TO_BROWSE -> Quad(s.badgeFocus, Color(0xFF1D2E30), Color(0xFF80CBC4), Color(0x3380CBC4))
                    BlockReason.TIMER_DISABLED -> Quad(s.badgeHardcore, Color(0xFF1D2228), Color(0xFFB0BEC5), Color(0x2AFFFFFF))
                    BlockReason.COOLDOWN -> Quad(s.badgeCooldown, Color(0xFF2E2314), Color(0xFFFFCC80), Color(0x44FFCC80))
                    BlockReason.CURFEW -> Quad(s.badgeCurfew, Color(0xFF281D30), Color(0xFFCE93D8), Color(0x44CE93D8))
                    BlockReason.DAILY_MINUTES_EXCEEDED, BlockReason.DAILY_SESSIONS_EXCEEDED ->
                        Quad(s.badgeQuotaFull, Color(0xFF2F1B1D), Color(0xFFEF9A9A), Color(0x44EF9A9A))
                }

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = badgeBg,
                    border = BorderStroke(1.dp, badgeStroke)
                ) {
                    Text(
                        text = badgeText,
                        color = badgeFg,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                }

                Spacer(Modifier.height(14.dp))

                Text(
                    text = s.overlayTitle,
                    color = Color(0xFFF1F4F8),
                    fontSize = if (compact) 17.sp else 20.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center
                )

                if (config.showHint) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = s.resolveQuote(config.customQuote),
                        color = Color(0xFF9AA3B0),
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center
                    )
                }

                if (config.showQuotaOnOverlay) {
                    val caption = buildList {
                        if (decision.interceptedToday > 0) add(s.overlayStatIntercepted(decision.interceptedToday))
                        if (config.dailyLimitEnabled) {
                            add(s.overlayStatBrowsedOf(decision.dailyUsedMinutes, decision.dailyMaxMinutes))
                        } else if (decision.dailyUsedMinutes > 0) {
                            add(s.overlayStatBrowsed(decision.dailyUsedMinutes))
                        }
                    }.joinToString("  |  ")
                    if (caption.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0x14FFFFFF)
                        ) {
                            Text(
                                text = caption,
                                color = Color(0xFF8B95A3),
                                fontSize = 11.sp,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                if (config.timerEnabled) {
                    Spacer(Modifier.height(18.dp))
                    val (pillText, pillBg, pillFg, pillStroke, subText) = when (decision.reason) {
                        BlockReason.READY_TO_BROWSE -> {
                            val cd = s.formatDuration(config.cooldownMinutes)
                            val cap = if (config.cooldownMinutes > 0) {
                                s.overlayBrowseCaptionWithCooldown(config.defaultSessionMinutes, cd)
                            } else {
                                s.overlayBrowseCaptionNoCooldown(config.defaultSessionMinutes)
                            }
                            Penta(s.overlayBrowseButton, Color(0xFF80CBC4), Color(0xFF003735), Color.Transparent, cap)
                        }
                        BlockReason.COOLDOWN -> Penta(
                            s.overlayCooldownButton(TimeFormatter.formatCountdown(decision.cooldownRemainingMs)),
                            Color(0xFF191D24), Color(0xFFC2C9D2), Color(0x30FFFFFF),
                            s.overlayCooldownCaption
                        )
                        BlockReason.CURFEW -> Penta(
                            s.overlayCurfewButton(decision.curfewWindowText ?: ""),
                            Color(0xFF1D1924), Color(0xFFC5B4CC), Color(0x30CE93D8),
                            s.overlayCurfewCaption
                        )
                        BlockReason.DAILY_MINUTES_EXCEEDED -> Penta(
                            s.overlayDailyMinButton,
                            Color(0xFF24191B), Color(0xFFD9B0B2), Color(0x30EF9A9A),
                            s.overlayDailyMinCaption(TimeFormatter.formatClockMinute(config.dayResetHour * 60))
                        )
                        BlockReason.DAILY_SESSIONS_EXCEEDED -> Penta(
                            s.overlayDailySessButton,
                            Color(0xFF24191B), Color(0xFFD9B0B2), Color(0x30EF9A9A),
                            s.overlayDailySessCaption(decision.dailySessionsUsed, decision.dailyMaxSessions)
                        )
                        BlockReason.TIMER_DISABLED -> Penta("", Color.Transparent, Color.Transparent, Color.Transparent, "")
                    }
                    if (pillText.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(28.dp),
                            color = pillBg,
                            border = if (pillStroke != Color.Transparent) BorderStroke(1.dp, pillStroke) else null,
                            modifier = Modifier.widthIn(min = 168.dp)
                        ) {
                            Text(
                                text = pillText,
                                color = pillFg,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 24.dp, vertical = 11.dp)
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = subText,
                            color = Color(0xFF6D7785),
                            fontSize = 11.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                if (config.showHint) {
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = s.overlayFooterHint,
                        color = Color(0xFF545D6A),
                        fontSize = 11.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        // 模拟抖音底部导航栏（实时预览底栏精简，永远保留首页与我）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF0A0A0A))
                .padding(horizontal = 22.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            Text(s.mockNavHome, color = Color(0xFFFFFFFF), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            if (!config.hideFriendsTab) {
                Text(s.mockNavFriends, color = Color(0x88FFFFFF), fontSize = 11.sp)
            }
            if (!config.hidePublishButton) {
                Text("+", color = Color(0xCCFFFFFF), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            if (!config.hideMessagesTab) {
                Text(s.mockNavInbox, color = Color(0xCCFFFFFF), fontSize = 11.sp)
            }
            Text(s.mockNavMe, color = Color(0xCCFFFFFF), fontSize = 11.sp)
        }
    }
}

private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
private data class Penta<A, B, C, D, E>(val a: A, val b: B, val c: C, val d: D, val e: E)
