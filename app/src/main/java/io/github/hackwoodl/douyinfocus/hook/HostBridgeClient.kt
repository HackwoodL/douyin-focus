package io.github.hackwoodl.douyinfocus.hook

import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import io.github.hackwoodl.douyinfocus.XLog
import io.github.hackwoodl.douyinfocus.core.logic.DisciplineEngine
import io.github.hackwoodl.douyinfocus.core.model.DailyUsageRecord
import io.github.hackwoodl.douyinfocus.core.model.ModuleConfig
import io.github.hackwoodl.douyinfocus.core.model.TimerSnapshot
import io.github.hackwoodl.douyinfocus.ipc.BridgeContract
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 抖音宿主进程侧的 IPC 与本地持久化客户端：
 * 1. 基于 configVersion 节流热同步配置（无需强杀抖音即可生效）；
 * 2. 在抖音进程私有 prefs 保存 TimerSnapshot（墙钟 + 单调时钟双锚点，抗重启与改时间）；
 * 3. 上报激活心跳与轻量本地自律统计事件给模块 BridgeProvider。
 */
object HostBridgeClient {

    @Volatile var appContext: Context? = null
    @Volatile var config: ModuleConfig = ModuleConfig()
        private set
    @Volatile var todayUsage: DailyUsageRecord = DailyUsageRecord("")
        private set
    @Volatile var timerSnapshot: TimerSnapshot = TimerSnapshot()
        private set

    @Volatile private var configLoaded = false
    @Volatile private var timerLoaded = false
    @Volatile private var lastVersionCheckMono = 0L
    @Volatile private var lastInterceptReportMono = 0L
    private val heartbeatSent = AtomicBoolean(false)

    private const val VERSION_CHECK_INTERVAL_MS = 1_500L
    private const val INTERCEPT_COOLDOWN_MS = 15_000L

    fun attachContext(ctx: Context?) {
        if (ctx == null) return
        if (appContext == null) {
            try {
                appContext = ctx.applicationContext ?: ctx
            } catch (_: Throwable) {}
        }
        ensureTimerLoaded()
        reportHeartbeatOnce()
    }

    /**
     * 检查并按需热更新配置。
     * @return true 表示配置发生了更新（或首次加载成功），调用方应刷新遮罩样式/状态。
     */
    fun refreshConfigIfNeeded(force: Boolean = false): Boolean {
        val ctx = appContext ?: return false
        val nowMono = SystemClock.elapsedRealtime()
        if (!force && configLoaded && (nowMono - lastVersionCheckMono) < VERSION_CHECK_INTERVAL_MS) {
            return false
        }
        lastVersionCheckMono = nowMono

        return synchronized(this) {
            try {
                val cr = ctx.contentResolver
                if (configLoaded && !force) {
                    val vb = cr.call(BridgeContract.AUTHORITY_URI, BridgeContract.METHOD_GET_VERSION, null, null)
                    val remoteVer = vb?.getLong(BridgeContract.KEY_CONFIG_VERSION, -1L) ?: -1L
                    if (remoteVer > 0L && remoteVer == config.configVersion) {
                        return@synchronized false
                    }
                }

                val cb = cr.call(BridgeContract.AUTHORITY_URI, BridgeContract.METHOD_GET_CONFIG, null, null)
                var changed = false
                if (cb != null) {
                    val newCfg = BridgeContract.bundleToConfig(cb)
                    changed = !configLoaded || newCfg != config
                    config = newCfg
                    configLoaded = true
                    if (changed) {
                        XLog.i(
                            "配置同步完成 ver=${newCfg.configVersion} master=${newCfg.masterEnabled} " +
                                "perm=${newCfg.permanentBlockMode} follow=${newCfg.allowFollowTab} " +
                                "cooldown=${newCfg.cooldownMinutes}m"
                        )
                    }
                }
                refreshTodayUsageLocked(ctx)
                changed
            } catch (t: Throwable) {
                if (!configLoaded) XLog.e("首次读取 BridgeProvider 失败，暂用默认配置", t)
                false
            }
        }
    }

    private fun refreshTodayUsageLocked(ctx: Context) {
        val fallbackDay = DisciplineEngine.computeDayKey(System.currentTimeMillis(), config.dayResetHour)
        try {
            val ub = ctx.contentResolver.call(BridgeContract.AUTHORITY_URI, BridgeContract.METHOD_GET_TODAY_USAGE, null, null)
            if (ub != null) {
                todayUsage = BridgeContract.bundleToUsage(ub, fallbackDay)
            } else if (todayUsage.dayKey != fallbackDay) {
                todayUsage = DailyUsageRecord(fallbackDay)
            }
        } catch (_: Throwable) {
            if (todayUsage.dayKey != fallbackDay) {
                todayUsage = DailyUsageRecord(fallbackDay)
            }
        }
    }

    fun reportHeartbeatOnce() {
        val ctx = appContext ?: return
        if (!heartbeatSent.compareAndSet(false, true)) return
        try {
            val pm = ctx.packageManager
            val pi = pm.getPackageInfo(ctx.packageName, 0)
            val verName = pi.versionName ?: ""
            val verCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pi.longVersionCode else {
                @Suppress("DEPRECATION")
                pi.versionCode.toLong()
            }
            val extras = Bundle().apply {
                putString(BridgeContract.KEY_HOST_VERSION_NAME, verName)
                putLong(BridgeContract.KEY_HOST_VERSION_CODE, verCode)
                putInt(BridgeContract.KEY_HOST_PID, Process.myPid())
                putLong(BridgeContract.KEY_TIMESTAMP_MS, System.currentTimeMillis())
            }
            ctx.contentResolver.call(BridgeContract.AUTHORITY_URI, BridgeContract.METHOD_REPORT_HEARTBEAT, null, extras)
        } catch (_: Throwable) {}
    }

    fun reportInterceptIfDue() {
        val ctx = appContext ?: return
        val nowMono = SystemClock.elapsedRealtime()
        if (nowMono - lastInterceptReportMono < INTERCEPT_COOLDOWN_MS) return
        lastInterceptReportMono = nowMono
        try {
            val ub = ctx.contentResolver.call(BridgeContract.AUTHORITY_URI, BridgeContract.METHOD_REPORT_INTERCEPT, null, null)
            if (ub != null) {
                val fallbackDay = DisciplineEngine.computeDayKey(System.currentTimeMillis(), config.dayResetHour)
                todayUsage = BridgeContract.bundleToUsage(ub, fallbackDay)
            }
        } catch (_: Throwable) {}
    }

    fun ensureTimerLoaded() {
        if (timerLoaded) return
        val ctx = appContext ?: return
        synchronized(this) {
            if (timerLoaded) return
            try {
                val sp = ctx.getSharedPreferences(HookAnchors.TIMER_SP_NAME, Context.MODE_PRIVATE)
                timerSnapshot = TimerSnapshot(
                    sessionStartedWallMs = sp.getLong(HookAnchors.TIMER_KEY_STARTED_WALL, 0L),
                    sessionStartedElapsedMs = sp.getLong(HookAnchors.TIMER_KEY_STARTED_MONO, 0L),
                    browseUntilWallMs = sp.getLong(HookAnchors.TIMER_KEY_BROWSE_WALL, 0L),
                    browseUntilElapsedMs = sp.getLong(HookAnchors.TIMER_KEY_BROWSE_MONO, 0L),
                    cooldownUntilWallMs = sp.getLong(HookAnchors.TIMER_KEY_COOLDOWN_WALL, 0L),
                    cooldownUntilElapsedMs = sp.getLong(HookAnchors.TIMER_KEY_COOLDOWN_MONO, 0L),
                    plannedMinutes = sp.getInt(HookAnchors.TIMER_KEY_PLANNED_MIN, 0),
                    settled = sp.getBoolean(HookAnchors.TIMER_KEY_SETTLED, true)
                )
                timerLoaded = true
            } catch (_: Throwable) {}
        }
    }

    fun saveTimerOnSessionStart(snapshot: TimerSnapshot) {
        persistTimerLocally(snapshot)
        val ctx = appContext ?: return
        try {
            val extras = BridgeContract.timerToBundle(snapshot)
            val ub = ctx.contentResolver.call(BridgeContract.AUTHORITY_URI, BridgeContract.METHOD_REPORT_SESSION_START, null, extras)
            if (ub != null) {
                val fallbackDay = DisciplineEngine.computeDayKey(System.currentTimeMillis(), config.dayResetHour)
                todayUsage = BridgeContract.bundleToUsage(ub, fallbackDay)
            }
        } catch (_: Throwable) {}
    }

    fun saveTimerOnSessionSettle(
        snapshot: TimerSnapshot,
        startedAtMs: Long,
        plannedMinutes: Int,
        actualMinutes: Int,
        endedEarly: Boolean
    ) {
        persistTimerLocally(snapshot)
        val ctx = appContext ?: return
        try {
            val extras = BridgeContract.timerToBundle(snapshot).apply {
                putLong(BridgeContract.KEY_STARTED_WALL_MS, startedAtMs)
                putInt(BridgeContract.KEY_PLANNED_MIN, plannedMinutes)
                putInt(BridgeContract.KEY_ACTUAL_MIN, actualMinutes)
                putBoolean(BridgeContract.KEY_ENDED_EARLY, endedEarly)
            }
            val ub = ctx.contentResolver.call(BridgeContract.AUTHORITY_URI, BridgeContract.METHOD_REPORT_SESSION_SETTLE, null, extras)
            if (ub != null) {
                val fallbackDay = DisciplineEngine.computeDayKey(System.currentTimeMillis(), config.dayResetHour)
                todayUsage = BridgeContract.bundleToUsage(ub, fallbackDay)
            }
        } catch (_: Throwable) {}
    }

    private fun persistTimerLocally(snapshot: TimerSnapshot) {
        timerSnapshot = snapshot
        timerLoaded = true
        val ctx = appContext ?: return
        try {
            ctx.getSharedPreferences(HookAnchors.TIMER_SP_NAME, Context.MODE_PRIVATE)
                .edit()
                .putLong(HookAnchors.TIMER_KEY_STARTED_WALL, snapshot.sessionStartedWallMs)
                .putLong(HookAnchors.TIMER_KEY_STARTED_MONO, snapshot.sessionStartedElapsedMs)
                .putLong(HookAnchors.TIMER_KEY_BROWSE_WALL, snapshot.browseUntilWallMs)
                .putLong(HookAnchors.TIMER_KEY_BROWSE_MONO, snapshot.browseUntilElapsedMs)
                .putLong(HookAnchors.TIMER_KEY_COOLDOWN_WALL, snapshot.cooldownUntilWallMs)
                .putLong(HookAnchors.TIMER_KEY_COOLDOWN_MONO, snapshot.cooldownUntilElapsedMs)
                .putInt(HookAnchors.TIMER_KEY_PLANNED_MIN, snapshot.plannedMinutes)
                .putBoolean(HookAnchors.TIMER_KEY_SETTLED, snapshot.settled)
                .apply()
        } catch (_: Throwable) {}
    }
}
