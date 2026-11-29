package io.github.douyinhomehider.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.douyinhomehider.core.logic.TimeFormatter
import io.github.douyinhomehider.core.model.BlockReason
import io.github.douyinhomehider.core.model.GateDecision
import io.github.douyinhomehider.core.model.ModuleConfig
import io.github.douyinhomehider.core.model.UsageSummary
import io.github.douyinhomehider.ui.components.AppIcons

@Composable
fun HomeTab(
    config: ModuleConfig,
    summary: UsageSummary,
    gateDecision: GateDecision,
    installedDouyinVersion: String?,
    nowWallMs: Long,
    onToggleMaster: (Boolean) -> Unit,
    onEndBrowseEarly: () -> Unit,
    onOpenDouyin: () -> Unit,
    onGoRules: () -> Unit,
    modifier: Modifier = Modifier
) {
    val active = summary.heartbeat.isActiveRecently(nowWallMs)

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. 模块激活与宿主注入状态条
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (active) {
                        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    }
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (active) Icons.Rounded.CheckCircle else Icons.Rounded.Info,
                        contentDescription = null,
                        tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        val hostVer = summary.heartbeat.hostVersionName.ifEmpty { installedDouyinVersion ?: "未检测到" }
                        Text(
                            text = if (active) "模块已激活并注入抖音 $hostVer" else "等待抖音注入心跳",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = if (active) {
                                "配置修改自动热同步生效，纯本地 UI 遮挡与静音"
                            } else {
                                "请在 LSPosed 勾选抖音（${installedDouyinVersion ?: "com.ss.android.ugc.aweme"}）并打开一次"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // 2. Hero 总开关卡片
        item {
            Card(
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (config.masterEnabled) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    }
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = if (config.masterEnabled) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHighest
                            }
                        ) {
                            Icon(
                                imageVector = AppIcons.Shield,
                                contentDescription = null,
                                tint = if (config.masterEnabled) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier
                                    .padding(12.dp)
                                    .size(24.dp)
                            )
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "首页信息流屏蔽",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = if (config.masterEnabled) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                            Text(
                                text = if (config.masterEnabled) "已开启保护，保留搜索与私信" else "当前已暂停，抖音恢复原生首页",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (config.masterEnabled) {
                                    MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                        Switch(
                            checked = config.masterEnabled,
                            onCheckedChange = onToggleMaster
                        )
                    }

                    Spacer(Modifier.height(16.dp))

                    // 当前自律运行态胶囊
                    val stateBadge = when {
                        !config.masterEnabled -> "当前状态：已暂停"
                        gateDecision is GateDecision.Allow && gateDecision.isFromTimer ->
                            "正在放风：剩余 ${TimeFormatter.formatCountdown(gateDecision.browseRemainingMs)}"
                        gateDecision is GateDecision.Block && gateDecision.reason == BlockReason.COOLDOWN ->
                            "冷静期锁定中：剩余 ${TimeFormatter.formatCountdown(gateDecision.cooldownRemainingMs)}"
                        gateDecision is GateDecision.Block && gateDecision.reason == BlockReason.CURFEW ->
                            "夜间/专注宵禁中（${gateDecision.curfewWindowText ?: ""}）"
                        gateDecision is GateDecision.Block &&
                            (gateDecision.reason == BlockReason.DAILY_MINUTES_EXCEEDED || gateDecision.reason == BlockReason.DAILY_SESSIONS_EXCEEDED) ->
                            "今日放风配额已用完"
                        !config.timerEnabled -> "硬核全天黑屏模式（已关闭放风入口）"
                        else -> "默认放风 ${config.defaultSessionMinutes} 分钟，结束后黑屏 ${TimeFormatter.formatDurationZh(config.cooldownMinutes)}"
                    }

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (config.masterEnabled) {
                            MaterialTheme.colorScheme.surface.copy(alpha = 0.55f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        }
                    ) {
                        val isBrowsingNow = config.masterEnabled && gateDecision is GateDecision.Allow && gateDecision.isFromTimer
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = if (isBrowsingNow) 4.dp else 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = AppIcons.Timer,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stateBadge,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            if (isBrowsingNow) {
                                TextButton(
                                    onClick = onEndBrowseEarly,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = "提前结束",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. 今日自律数据概览卡片
        item {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "今日自律概览",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (summary.streakDays > 0) {
                            AssistChip(
                                onClick = {},
                                label = { Text("连续 ${summary.streakDays} 天") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = AppIcons.StreakFlame,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        MetricTile(
                            label = "拦截首页",
                            value = "${summary.today.interceptedCount}",
                            unit = "次",
                            modifier = Modifier.weight(1f)
                        )
                        MetricTile(
                            label = "放风次数",
                            value = "${summary.today.sessionsCount}",
                            unit = if (config.dailyLimitEnabled) "/ ${config.dailyMaxSessions} 次" else "次",
                            modifier = Modifier.weight(1f)
                        )
                        MetricTile(
                            label = "已刷时长",
                            value = "${summary.today.browsedMinutes}",
                            unit = if (config.dailyLimitEnabled) "/ ${config.dailyMaxMinutes} 分" else "分钟",
                            modifier = Modifier.weight(1f)
                        )
                    }

                    if (config.dailyLimitEnabled) {
                        Spacer(Modifier.height(14.dp))
                        val progress = (summary.today.browsedMinutes.toFloat() / config.dailyMaxMinutes.coerceAtLeast(1)).coerceIn(0f, 1f)
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp))
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "每日限额已开启：每天最多 ${config.dailyMaxMinutes} 分钟或 ${config.dailyMaxSessions} 次（凌晨 ${TimeFormatter.formatClockMinute(config.dayResetHour * 60)} 重置）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // 4. 快捷动作按钮行
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                FilledTonalButton(
                    onClick = onOpenDouyin,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(16.dp),
                    contentPadding = PaddingValues(vertical = 14.dp)
                ) {
                    Icon(AppIcons.OpenExternal, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("打开抖音")
                }
                OutlinedButton(
                    onClick = onGoRules,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(16.dp),
                    contentPadding = PaddingValues(vertical = 14.dp)
                ) {
                    Icon(AppIcons.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("调整自律规则")
                }
            }
        }
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    unit: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.width(3.dp))
                Text(
                    text = unit,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 3.dp)
                )
            }
        }
    }
}
