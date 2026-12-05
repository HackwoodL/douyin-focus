package io.github.hackwoodl.douyinfocus.core.logic

import io.github.hackwoodl.douyinfocus.core.model.BlockReason
import io.github.hackwoodl.douyinfocus.core.model.DailyUsageRecord
import io.github.hackwoodl.douyinfocus.core.model.GateDecision
import io.github.hackwoodl.douyinfocus.core.model.ModuleConfig
import io.github.hackwoodl.douyinfocus.core.model.TimerSnapshot
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

object DisciplineEngine {

    /**
     * 按自定义日切点（如凌晨 4:00）生成逻辑日期键 YYYY-MM-DD。
     * 例如凌晨 01:30 仍算作前一天的自律统计，避免熬夜跨午夜立刻清零配额。
     */
    fun computeDayKey(
        nowWallMs: Long,
        dayResetHour: Int,
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val shifted = nowWallMs - dayResetHour.coerceIn(0, 23) * 3_600_000L
        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = shifted }
        return String.format(
            Locale.US,
            "%04d-%02d-%02d",
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH)
        )
    }

    fun currentMinuteOfDay(
        nowWallMs: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Int {
        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = nowWallMs }
        return cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
    }

    /**
     * 判断当前分钟是否在宵禁区间内，支持跨午夜区间（如 23:00 - 07:00）和同日区间（如 09:00 - 18:00）。
     */
    fun isInCurfew(minuteOfDay: Int, startMinute: Int, endMinute: Int): Boolean {
        if (startMinute == endMinute) return false
        return if (startMinute < endMinute) {
            minuteOfDay in startMinute until endMinute
        } else {
            minuteOfDay >= startMinute || minuteOfDay < endMinute
        }
    }

    /**
     * 同一次开机内优先结合单调时钟，既抗 force-stop 重启又防把系统时间往回调。
     */
    fun browseRemainingMs(
        snapshot: TimerSnapshot,
        nowWallMs: Long,
        nowElapsedMs: Long
    ): Long {
        if (snapshot.browseUntilWallMs <= 0L) return 0L
        val wallLeft = (snapshot.browseUntilWallMs - nowWallMs).coerceAtLeast(0L)
        val sameBoot = snapshot.sessionStartedElapsedMs > 0L &&
            nowElapsedMs >= snapshot.sessionStartedElapsedMs &&
            snapshot.browseUntilElapsedMs > 0L
        return if (sameBoot) {
            val monoLeft = (snapshot.browseUntilElapsedMs - nowElapsedMs).coerceAtLeast(0L)
            minOf(wallLeft, monoLeft)
        } else {
            wallLeft
        }
    }

    fun cooldownRemainingMs(
        snapshot: TimerSnapshot,
        nowWallMs: Long,
        nowElapsedMs: Long
    ): Long {
        if (snapshot.cooldownUntilWallMs <= 0L) return 0L
        val wallLeft = (snapshot.cooldownUntilWallMs - nowWallMs).coerceAtLeast(0L)
        val sameBoot = snapshot.sessionStartedElapsedMs > 0L &&
            nowElapsedMs >= snapshot.sessionStartedElapsedMs &&
            snapshot.cooldownUntilElapsedMs > 0L
        return if (sameBoot) {
            val monoLeft = (snapshot.cooldownUntilElapsedMs - nowElapsedMs).coerceAtLeast(0L)
            maxOf(wallLeft, monoLeft)
        } else {
            wallLeft
        }
    }

    fun evaluateGate(
        rawConfig: ModuleConfig,
        snapshot: TimerSnapshot,
        todayUsage: DailyUsageRecord,
        nowWallMs: Long,
        nowElapsedMs: Long,
        minuteOfDay: Int
    ): GateDecision {
        val config = rawConfig.sanitized()
        if (!config.masterEnabled) {
            return GateDecision.Allow(browseRemainingMs = 0L, isFromTimer = false)
        }

        val dailyMaxMin = if (config.dailyLimitEnabled) config.dailyMaxMinutes else 0
        val dailyMaxSessions = if (config.dailyLimitEnabled) config.dailyMaxSessions else 0

        // 永久屏蔽模式优先级最高：开启后立即覆写正在进行的放风并移除「刷一会儿」入口
        if (config.permanentBlockMode) {
            return GateDecision.Block(
                reason = BlockReason.TIMER_DISABLED,
                dailyUsedMinutes = todayUsage.browsedMinutes,
                dailyMaxMinutes = dailyMaxMin,
                dailySessionsUsed = todayUsage.sessionsCount,
                dailyMaxSessions = dailyMaxSessions,
                interceptedToday = todayUsage.interceptedCount
            )
        }

        val browseLeft = browseRemainingMs(snapshot, nowWallMs, nowElapsedMs)
        if (browseLeft > 0L) {
            return GateDecision.Allow(browseRemainingMs = browseLeft, isFromTimer = true)
        }

        val cdLeft = cooldownRemainingMs(snapshot, nowWallMs, nowElapsedMs)
        val curfewWindow = "${TimeFormatter.formatClockMinute(config.curfewStartMinute)} - ${TimeFormatter.formatClockMinute(config.curfewEndMinute)}"

        if (config.curfewEnabled && isInCurfew(minuteOfDay, config.curfewStartMinute, config.curfewEndMinute)) {
            return GateDecision.Block(
                reason = BlockReason.CURFEW,
                curfewWindowText = curfewWindow,
                dailyUsedMinutes = todayUsage.browsedMinutes,
                dailyMaxMinutes = dailyMaxMin,
                dailySessionsUsed = todayUsage.sessionsCount,
                dailyMaxSessions = dailyMaxSessions,
                interceptedToday = todayUsage.interceptedCount
            )
        }

        if (config.dailyLimitEnabled) {
            if (todayUsage.sessionsCount >= config.dailyMaxSessions) {
                return GateDecision.Block(
                    reason = BlockReason.DAILY_SESSIONS_EXCEEDED,
                    dailyUsedMinutes = todayUsage.browsedMinutes,
                    dailyMaxMinutes = dailyMaxMin,
                    dailySessionsUsed = todayUsage.sessionsCount,
                    dailyMaxSessions = dailyMaxSessions,
                    interceptedToday = todayUsage.interceptedCount
                )
            }
            if (todayUsage.browsedMinutes >= config.dailyMaxMinutes) {
                return GateDecision.Block(
                    reason = BlockReason.DAILY_MINUTES_EXCEEDED,
                    dailyUsedMinutes = todayUsage.browsedMinutes,
                    dailyMaxMinutes = dailyMaxMin,
                    dailySessionsUsed = todayUsage.sessionsCount,
                    dailyMaxSessions = dailyMaxSessions,
                    interceptedToday = todayUsage.interceptedCount
                )
            }
        }

        if (cdLeft > 0L) {
            return GateDecision.Block(
                reason = BlockReason.COOLDOWN,
                cooldownRemainingMs = cdLeft,
                dailyUsedMinutes = todayUsage.browsedMinutes,
                dailyMaxMinutes = dailyMaxMin,
                dailySessionsUsed = todayUsage.sessionsCount,
                dailyMaxSessions = dailyMaxSessions,
                interceptedToday = todayUsage.interceptedCount
            )
        }

        val allowedMax = if (config.dailyLimitEnabled) {
            minOf(config.maxSessionMinutes, (config.dailyMaxMinutes - todayUsage.browsedMinutes).coerceAtLeast(1))
        } else {
            config.maxSessionMinutes
        }

        return GateDecision.Block(
            reason = BlockReason.READY_TO_BROWSE,
            allowedMaxMinutes = allowedMax,
            dailyUsedMinutes = todayUsage.browsedMinutes,
            dailyMaxMinutes = dailyMaxMin,
            dailySessionsUsed = todayUsage.sessionsCount,
            dailyMaxSessions = dailyMaxSessions,
            interceptedToday = todayUsage.interceptedCount
        )
    }

    fun startSession(
        rawConfig: ModuleConfig,
        requestedMinutes: Int,
        todayUsage: DailyUsageRecord,
        nowWallMs: Long,
        nowElapsedMs: Long
    ): Pair<TimerSnapshot, Int> {
        val config = rawConfig.sanitized()
        val maxAllowed = if (config.dailyLimitEnabled) {
            minOf(config.maxSessionMinutes, (config.dailyMaxMinutes - todayUsage.browsedMinutes).coerceAtLeast(1))
        } else {
            config.maxSessionMinutes
        }
        val grantedMinutes = requestedMinutes.coerceIn(1, maxAllowed)
        val browseDurMs = grantedMinutes * 60_000L
        val cooldownDurMs = config.cooldownMinutes * 60_000L
        val browseUntilWall = nowWallMs + browseDurMs
        val browseUntilElapsed = nowElapsedMs + browseDurMs
        val snapshot = TimerSnapshot(
            sessionStartedWallMs = nowWallMs,
            sessionStartedElapsedMs = nowElapsedMs,
            browseUntilWallMs = browseUntilWall,
            browseUntilElapsedMs = browseUntilElapsed,
            cooldownUntilWallMs = browseUntilWall + cooldownDurMs,
            cooldownUntilElapsedMs = browseUntilElapsed + cooldownDurMs,
            plannedMinutes = grantedMinutes,
            settled = false
        )
        return snapshot to grantedMinutes
    }

    data class SessionSettlement(
        val updatedSnapshot: TimerSnapshot,
        val actualMinutes: Int,
        val endedEarly: Boolean
    )

    /**
     * 结算放风会话：支持「提前结束」（立即进入冷静期）和「到点自然结束」。
     */
    fun settleSession(
        rawConfig: ModuleConfig,
        snapshot: TimerSnapshot,
        nowWallMs: Long,
        nowElapsedMs: Long,
        endedEarly: Boolean
    ): SessionSettlement {
        val config = rawConfig.sanitized()
        val actualElapsedMs = if (endedEarly) {
            val monoDiff = if (snapshot.sessionStartedElapsedMs > 0L && nowElapsedMs >= snapshot.sessionStartedElapsedMs) {
                nowElapsedMs - snapshot.sessionStartedElapsedMs
            } else {
                (nowWallMs - snapshot.sessionStartedWallMs).coerceAtLeast(0L)
            }
            monoDiff.coerceAtMost(snapshot.plannedMinutes * 60_000L)
        } else {
            snapshot.plannedMinutes * 60_000L
        }

        val actualMinutes = if (endedEarly) {
            if (actualElapsedMs < 15_000L) 0
            else ((actualElapsedMs + 30_000L) / 60_000L).toInt().coerceIn(1, snapshot.plannedMinutes.coerceAtLeast(1))
        } else {
            snapshot.plannedMinutes.coerceAtLeast(1)
        }

        val cooldownDurMs = config.cooldownMinutes * 60_000L
        val updated = if (endedEarly) {
            snapshot.copy(
                browseUntilWallMs = nowWallMs,
                browseUntilElapsedMs = nowElapsedMs,
                cooldownUntilWallMs = nowWallMs + cooldownDurMs,
                cooldownUntilElapsedMs = nowElapsedMs + cooldownDurMs,
                settled = true
            )
        } else {
            snapshot.copy(settled = true)
        }

        return SessionSettlement(
            updatedSnapshot = updated,
            actualMinutes = actualMinutes,
            endedEarly = endedEarly
        )
    }

    /**
     * 计算连续自律达标天数：
     * - 若开启每日限额：当天已刷分钟 <= dailyMaxMinutes 视为达标；
     * - 若关闭每日限额：当天有拦截记录或放风不超过 30 分钟视为达标。
     */
    fun computeStreakDays(recordsNewestFirst: List<DailyUsageRecord>, config: ModuleConfig): Int {
        val threshold = if (config.dailyLimitEnabled) config.dailyMaxMinutes else 30
        var streak = 0
        for (rec in recordsNewestFirst) {
            val hasActivity = rec.interceptedCount > 0 || rec.sessionsCount > 0
            if (!hasActivity) {
                if (streak == 0) continue else break
            }
            if (rec.browsedMinutes <= threshold) {
                streak++
            } else {
                break
            }
        }
        return streak
    }
}

object TimeFormatter {

    /**
     * 格式化剩余时间：>= 1 小时显示 H:MM:SS（如 1:59:42），< 1 小时显示 MM:SS（如 14:35）。
     */
    fun formatCountdown(remainingMs: Long): String {
        val totalSec = ((remainingMs.coerceAtLeast(0L) + 999L) / 1000L).toInt()
        val hours = totalSec / 3600
        val minutes = (totalSec % 3600) / 60
        val seconds = totalSec % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatDurationZh(minutes: Int): String = when {
        minutes <= 0 -> "无冷静期"
        minutes % 60 == 0 -> "${minutes / 60} 小时"
        minutes > 60 -> "${minutes / 60} 小时 ${minutes % 60} 分钟"
        else -> "$minutes 分钟"
    }

    fun formatClockMinute(minuteOfDay: Int): String {
        val safe = ((minuteOfDay % 1440) + 1440) % 1440
        return String.format(Locale.US, "%02d:%02d", safe / 60, safe % 60)
    }
}
