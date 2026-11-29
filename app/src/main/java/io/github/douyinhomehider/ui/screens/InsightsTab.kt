package io.github.douyinhomehider.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.douyinhomehider.BuildConfig
import io.github.douyinhomehider.core.model.DailyUsageRecord
import io.github.douyinhomehider.core.model.ModuleConfig
import io.github.douyinhomehider.core.model.UsageSummary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun InsightsTab(
    config: ModuleConfig,
    summary: UsageSummary,
    installedDouyinVersion: String?,
    launcherIconHidden: Boolean,
    onToggleLauncherIconHidden: (Boolean) -> Unit,
    onToggleDiagnostic: (Boolean) -> Unit,
    onClearStats: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showClearConfirm by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. 近 7 天自律柱状图
        run {
            val totalWeekMin = summary.last7Days.sumOf { it.browsedMinutes }
            val totalWeekIntercepts = summary.last7Days.sumOf { it.interceptedCount }
            SectionCard(
                title = "近 7 天放风时长趋势",
                subtitle = "本周累计拦截 $totalWeekIntercepts 次，共放风 $totalWeekMin 分钟（纯本地数据）"
            ) {
                SevenDayBarChart(
                    records = summary.last7Days,
                    dailyLimitMinutes = if (config.dailyLimitEnabled) config.dailyMaxMinutes else null
                )
            }
        }

        // 2. 最近放风记录
        run {
            SectionCard(
                title = "最近放风记录",
                subtitle = "提前结束放风会高亮标记，记录每一次克制"
            ) {
                if (summary.recentSessions.isEmpty()) {
                    Text(
                        text = "暂无放风记录，保持专注中。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                } else {
                    val fmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
                    summary.recentSessions.take(8).forEachIndexed { idx, entry ->
                        if (idx > 0) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = fmt.format(Date(entry.startedAtMs)),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "计划 ${entry.plannedMinutes} 分钟，实际 ${entry.actualMinutes} 分钟",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (entry.endedEarly) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer
                                ) {
                                    Text(
                                        text = "提前结束",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. 系统、入口与诊断
        run {
            SectionCard(
                title = "应用入口与诊断",
                subtitle = "支持从 LSPosed 管理器内直接打开本 Material 3 设置页"
            ) {
                SwitchRow(
                    title = "隐藏桌面应用图标",
                    subtitle = "开启后仅从 LSPosed 管理器进入设置页，桌面更清爽",
                    checked = launcherIconHidden,
                    onCheckedChange = onToggleLauncherIconHidden
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                SwitchRow(
                    title = "诊断日志模式",
                    subtitle = "仅适配新版抖音时开启，输出 Fragment 与静音日志到 logcat",
                    checked = config.diagnosticEnabled,
                    onCheckedChange = onToggleDiagnostic
                )

                if (config.diagnosticEnabled) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Text(
                            text = "排障命令：adb logcat -s DouyinHomeHider",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                InfoRow("模块版本", "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                InfoRow("配置热同步版本", "v${config.configVersion}")
                InfoRow("本机抖音版本", installedDouyinVersion ?: "未检测到")

                Spacer(Modifier.height(4.dp))
                OutlinedButton(
                    onClick = { showClearConfirm = true },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("清空本地统计记录")
                }
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("清空本地统计？") },
            text = { Text("仅清空历史拦截与放风时长图表数据，不影响你的配置开关和正在进行的冷静期。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearConfirm = false
                        onClearStats()
                    }
                ) {
                    Text("确认清空")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("取消")
                }
            }
        )
    }
}

@Composable
private fun SevenDayBarChart(
    records: List<DailyUsageRecord>,
    dailyLimitMinutes: Int?
) {
    val primary = MaterialTheme.colorScheme.primary
    val primaryMuted = MaterialTheme.colorScheme.primary.copy(alpha = 0.42f)
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val limitLineColor = MaterialTheme.colorScheme.error.copy(alpha = 0.7f)
    val maxVal = maxOf(
        records.maxOfOrNull { it.browsedMinutes } ?: 0,
        dailyLimitMinutes ?: 0,
        30
    ).toFloat()

    Column(modifier = Modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(132.dp)
        ) {
            val count = records.size.coerceAtLeast(1)
            val slotW = size.width / count
            val barW = (slotW * 0.48f).coerceAtMost(28.dp.toPx())
            val chartH = size.height - 8.dp.toPx()

            // 背景轨道 + 柱体
            records.forEachIndexed { idx, rec ->
                val cx = slotW * idx + slotW / 2f
                val left = cx - barW / 2f
                drawRoundRect(
                    color = track,
                    topLeft = Offset(left, 4.dp.toPx()),
                    size = Size(barW, chartH),
                    cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                )
                if (rec.browsedMinutes > 0) {
                    val h = (rec.browsedMinutes / maxVal * chartH).coerceAtLeast(6.dp.toPx())
                    val isToday = idx == records.lastIndex
                    drawRoundRect(
                        color = if (isToday) primary else primaryMuted,
                        topLeft = Offset(left, 4.dp.toPx() + chartH - h),
                        size = Size(barW, h),
                        cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                    )
                }
            }

            // 每日限额参考虚线
            if (dailyLimitMinutes != null && dailyLimitMinutes > 0) {
                val y = 4.dp.toPx() + chartH * (1f - (dailyLimitMinutes / maxVal).coerceIn(0f, 1f))
                drawLine(
                    color = limitLineColor,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        Row(modifier = Modifier.fillMaxWidth()) {
            records.forEachIndexed { idx, rec ->
                val shortDay = if (idx == records.lastIndex) "今天" else rec.dayKey.takeLast(5)
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "${rec.browsedMinutes}m",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = shortDay,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
