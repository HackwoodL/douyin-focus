package io.github.douyinhomehider.ui.components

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
import io.github.douyinhomehider.core.logic.TimeFormatter
import io.github.douyinhomehider.core.model.BlockReason
import io.github.douyinhomehider.core.model.GateDecision
import io.github.douyinhomehider.core.model.ModuleConfig

/**
 * 与宿主内 OverlayRenderer 1:1 对应的 Compose 实时视觉预览组件：
 * - 嵌入在「规则 -> 外观」中供用户即时查看遮罩效果；
 * - 供 Android Compose Preview 侧栏直接渲染验收。
 */
@Composable
fun OverlayMockCard(
    config: ModuleConfig,
    decision: GateDecision.Block,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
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
            Text("热点  直播  关注  推荐", color = Color(0x99FFFFFF), fontSize = 11.sp)
            Text("搜索", color = Color(0xCCFFFFFF), fontSize = 11.sp, fontWeight = FontWeight.Medium)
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
                    BlockReason.READY_TO_BROWSE -> Quad("专注模式", Color(0xFF1D2E30), Color(0xFF80CBC4), Color(0x3380CBC4))
                    BlockReason.TIMER_DISABLED -> Quad("硬核锁定", Color(0xFF1D2228), Color(0xFFB0BEC5), Color(0x2AFFFFFF))
                    BlockReason.COOLDOWN -> Quad("冷静期锁定", Color(0xFF2E2314), Color(0xFFFFCC80), Color(0x44FFCC80))
                    BlockReason.CURFEW -> Quad("宵禁时段", Color(0xFF281D30), Color(0xFFCE93D8), Color(0x44CE93D8))
                    BlockReason.DAILY_MINUTES_EXCEEDED, BlockReason.DAILY_SESSIONS_EXCEEDED ->
                        Quad("今日配额已满", Color(0xFF2F1B1D), Color(0xFFEF9A9A), Color(0x44EF9A9A))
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
                    text = "首页信息流已屏蔽",
                    color = Color(0xFFF1F4F8),
                    fontSize = if (compact) 17.sp else 20.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center
                )

                if (config.showHint) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = config.customQuote,
                        color = Color(0xFF9AA3B0),
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center
                    )
                }

                if (config.showQuotaOnOverlay) {
                    val caption = buildList {
                        if (decision.interceptedToday > 0) add("今日已拦截 ${decision.interceptedToday} 次")
                        if (config.dailyLimitEnabled) {
                            add("今日已刷 ${decision.dailyUsedMinutes} / ${decision.dailyMaxMinutes} 分钟")
                        } else if (decision.dailyUsedMinutes > 0) {
                            add("今日已刷 ${decision.dailyUsedMinutes} 分钟")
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
                            val cd = TimeFormatter.formatDurationZh(config.cooldownMinutes)
                            val cap = if (config.cooldownMinutes > 0) {
                                "默认 ${config.defaultSessionMinutes} 分钟，结束后黑屏 $cd"
                            } else {
                                "默认 ${config.defaultSessionMinutes} 分钟，到点自动恢复黑屏"
                            }
                            Penta("刷一会儿", Color(0xFF80CBC4), Color(0xFF003735), Color.Transparent, cap)
                        }
                        BlockReason.COOLDOWN -> Penta(
                            "冷静期 ${TimeFormatter.formatCountdown(decision.cooldownRemainingMs)}",
                            Color(0xFF191D24), Color(0xFFC2C9D2), Color(0x30FFFFFF),
                            "冷静期结束后可再次申请放风"
                        )
                        BlockReason.CURFEW -> Penta(
                            "宵禁中（${decision.curfewWindowText ?: ""}）",
                            Color(0xFF1D1924), Color(0xFFC5B4CC), Color(0x30CE93D8),
                            "当前处于夜间/专注宵禁时段"
                        )
                        BlockReason.DAILY_MINUTES_EXCEEDED -> Penta(
                            "今日时长配额已用完",
                            Color(0xFF24191B), Color(0xFFD9B0B2), Color(0x30EF9A9A),
                            "次日 ${TimeFormatter.formatClockMinute(config.dayResetHour * 60)} 自动重置"
                        )
                        BlockReason.DAILY_SESSIONS_EXCEEDED -> Penta(
                            "今日放风次数已达上限",
                            Color(0xFF24191B), Color(0xFFD9B0B2), Color(0x30EF9A9A),
                            "今日已放风 ${decision.dailySessionsUsed} / ${decision.dailyMaxSessions} 次"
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
                        text = "顶部搜索、私信与个人主页照常可用",
                        color = Color(0xFF545D6A),
                        fontSize = 11.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        // 模拟抖音底部导航栏（保留消息与我）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF0A0A0A))
                .padding(horizontal = 22.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("首页", color = Color(0xFFFFFFFF), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            Text("朋友", color = Color(0x88FFFFFF), fontSize = 11.sp)
            Text("+", color = Color(0xCCFFFFFF), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text("消息", color = Color(0xCCFFFFFF), fontSize = 11.sp)
            Text("我", color = Color(0xCCFFFFFF), fontSize = 11.sp)
        }
    }
}

private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
private data class Penta<A, B, C, D, E>(val a: A, val b: B, val c: C, val d: D, val e: E)
