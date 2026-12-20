package io.github.hackwoodl.douyinfocus.hook

import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import de.robv.android.xposed.XSharedPreferences
import io.github.hackwoodl.douyinfocus.BuildConfig
import io.github.hackwoodl.douyinfocus.XLog
import io.github.hackwoodl.douyinfocus.core.logic.DisciplineEngine
import io.github.hackwoodl.douyinfocus.core.model.DailyUsageRecord
import io.github.hackwoodl.douyinfocus.core.model.ModuleConfig
import io.github.hackwoodl.douyinfocus.core.model.TimerSnapshot
import io.github.hackwoodl.douyinfocus.ipc.BridgeContract
import java.util.concurrent.atomic.AtomicBoolean

internal enum class BridgeFailureLogAction {
    LOG_XSP_SOFT,
    LOG_BACKGROUND_SOFT,
    LOG_CONFIG_ERROR,
    SUPPRESS
}

/**
 * 纯 Kotlin 的 Tier 1 (XSharedPreferences) / Tier 2 (BridgeProvider) 容错与退避状态机，
 * 线程安全且不依赖 Android/Xposed 运行时，便于完整 JVM 单元测试。
 */
internal class BridgeFallbackState(
    private val backoffScheduleMs: LongArray = longArrayOf(60_000L, 300_000L, 900_000L)
) {
    @Volatile var xspWorking: Boolean = false
        private set
    private var lastFailureMono: Long = -1L
    private var failureCount: Int = 0
    private var configErrorLogged: Boolean = false
    private var softErrorLogged: Boolean = false

    /**
     * 更新 Tier 1 XSharedPreferences 读取结果。
     * @return true 表示 Tier 1 刚从可用跌落为不可用，调用方应立即尝试一次 Tier 2 降级而不受先前后台上报退避阻塞。
     */
    @Synchronized
    fun onXspReadResult(succeeded: Boolean): Boolean {
        val justFailed = xspWorking && !succeeded
        xspWorking = succeeded
        if (justFailed) {
            lastFailureMono = -1L
            failureCount = 0
            softErrorLogged = false
        }
        return justFailed
    }

    @Synchronized
    fun isInBackoff(nowMono: Long): Boolean {
        if (lastFailureMono < 0L || failureCount <= 0) return false
        val idx = (failureCount - 1).coerceIn(0, backoffScheduleMs.lastIndex)
        return (nowMono - lastFailureMono) < backoffScheduleMs[idx]
    }

    @Synchronized
    fun recordBridgeFailure(nowMono: Long, isConfigFallback: Boolean): BridgeFailureLogAction {
        lastFailureMono = nowMono
        failureCount = (failureCount + 1).coerceAtMost(backoffScheduleMs.size)
        if (xspWorking) {
            return if (!softErrorLogged) {
                softErrorLogged = true
                BridgeFailureLogAction.LOG_XSP_SOFT
            } else {
                BridgeFailureLogAction.SUPPRESS
            }
        }
        if (!isConfigFallback) {
            return if (!softErrorLogged) {
                softErrorLogged = true
                BridgeFailureLogAction.LOG_BACKGROUND_SOFT
            } else {
                BridgeFailureLogAction.SUPPRESS
            }
        }
        return if (!configErrorLogged) {
            configErrorLogged = true
            BridgeFailureLogAction.LOG_CONFIG_ERROR
        } else {
            BridgeFailureLogAction.SUPPRESS
        }
    }

    @Synchronized
    fun clearBridgeFailure() {
        lastFailureMono = -1L
        failureCount = 0
        configErrorLogged = false
        softErrorLogged = false
    }

    @Synchronized
    fun resetBackoffOnly() {
        lastFailureMono = -1L
        failureCount = 0
    }
}

/**
 * 抖音宿主进程侧的配置同步与本地持久化客户端（三层容错架构）：
 * 1. Tier 1: LSPosed XSharedPreferences 直读（零 IPC、零自启动权限、强杀模块进程后依然实时热同步）；
 * 2. Tier 2: BridgeProvider Binder IPC 兜底（仅当 XSharedPreferences 不可读时降级，带失败退避与单次错误日志防刷屏）；
 * 3. Tier 3: 抖音进程私有配置镜像缓存（前两层均不可用时恢复上次有效配置，绝不回退默认）；
 * 4. 在抖音进程私有 prefs 同步保存 TimerSnapshot 与今日用量镜像，确保无自启动权限时冷静期与每日配额照常生效。
 */
object HostBridgeClient {

    @Volatile var appContext: Context? = null
        private set
    @Volatile var config: ModuleConfig = ModuleConfig()
        private set
    @Volatile var todayUsage: DailyUsageRecord = DailyUsageRecord("")
        private set
    @Volatile var timerSnapshot: TimerSnapshot = TimerSnapshot()
        private set

    @Volatile private var configLoaded = false
    @Volatile private var configLoadedFromLive = false
    @Volatile private var timerLoaded = false
    @Volatile private var usageLoaded = false
    @Volatile private var usageSyncedFromBridge = false
    @Volatile private var lastConfigCheckMono = 0L
    @Volatile private var lastHeartbeatAttemptMono = 0L
    @Volatile private var lastInterceptReportMono = 0L
    @Volatile private var xSharedPrefs: XSharedPreferences? = null

    private val heartbeatSucceeded = AtomicBoolean(false)
    private val fallbackState = BridgeFallbackState()

    private const val VERSION_CHECK_INTERVAL_MS = 1_500L
    private const val HEARTBEAT_RETRY_INTERVAL_MS = 30_000L
    private const val INTERCEPT_COOLDOWN_MS = 15_000L

    private const val HOST_CONFIG_CACHE_SP = "dhh_config_cache"
    private const val HOST_USAGE_CACHE_SP = "dhh_usage_cache"
    private const val KEY_USAGE_DAY = "day"
    private const val KEY_USAGE_INTERCEPT = "intercept"
    private const val KEY_USAGE_SESSIONS = "sessions"
    private const val KEY_USAGE_MINUTES = "minutes"
    private const val KEY_USAGE_EARLY = "early"

    /**
     * 在 handleLoadPackage 最早阶段调用（无需宿主 Context）：
     * 通过 LSPosed XSharedPreferences 预加载配置并立即初始化 XLog 策略，彻底避免注入期日志刷屏。
     */
    fun preloadConfig() {
        synchronized(this) {
            val xspCfg = readFromXSharedPreferencesLocked()
            fallbackState.onXspReadResult(xspCfg != null)
            if (xspCfg != null) {
                applyLoadedConfigLocked(
                    newCfg = xspCfg,
                    source = "XSharedPreferences",
                    isLiveSource = true,
                    persistToHostCache = false
                )
            } else {
                XLog.configure(config.logMode, config.logMaxEntries)
            }
        }
    }

    fun attachContext(ctx: Context?) {
        if (ctx == null) return
        val firstAttach: Boolean
        synchronized(this) {
            firstAttach = appContext == null
            if (firstAttach) {
                try {
                    appContext = ctx.applicationContext ?: ctx
                } catch (_: Throwable) {}
            }
            val app = appContext ?: return
            if (firstAttach) {
                if (configLoadedFromLive) {
                    persistConfigToHostCache(app, config)
                } else if (!configLoaded) {
                    loadConfigFromHostCache(app)?.let { cached ->
                        applyLoadedConfigLocked(
                            newCfg = cached,
                            source = "HostCache",
                            isLiveSource = false,
                            persistToHostCache = false
                        )
                    }
                }
            }
        }
        ensureTimerLoaded()
        ensureUsageLoaded()
        if (firstAttach) {
            // 必须先完成配置加载（含 Tier 2 降级）再上报心跳，避免心跳失败提前触发退避吞掉配置读取与错误日志
            refreshConfigIfNeeded(force = true)
            reportHeartbeatIfNeeded()
        }
    }

    /**
     * 检查并按需热更新配置。
     * @param force 忽略节流与退避强制刷新。
     * @param bypassThrottle 忽略 1.5s 轮询节流（如 Activity#onResume 切回前台时立即同步）。
     * @return true 表示配置发生了更新（或首次加载成功），调用方应刷新遮罩样式/状态。
     */
    fun refreshConfigIfNeeded(force: Boolean = false, bypassThrottle: Boolean = false): Boolean {
        val nowMono = SystemClock.elapsedRealtime()
        if (!force && !bypassThrottle && (nowMono - lastConfigCheckMono) < VERSION_CHECK_INTERVAL_MS) {
            return false
        }
        lastConfigCheckMono = nowMono

        return synchronized(this) {
            val ctx = appContext

            // Tier 1: LSPosed XSharedPreferences 直读（无需唤醒模块进程）
            val xspCfg = readFromXSharedPreferencesLocked()
            val xspJustFailed = fallbackState.onXspReadResult(xspCfg != null)
            if (xspCfg != null) {
                val prevLiveVersion = if (configLoadedFromLive) config.configVersion else -1L
                val changed = applyLoadedConfigLocked(
                    newCfg = xspCfg,
                    source = "XSharedPreferences",
                    isLiveSource = true,
                    persistToHostCache = true
                )
                if (prevLiveVersion > 0L && xspCfg.configVersion != prevLiveVersion) {
                    // 检测到配置版本变化说明用户刚打开过模块设置页，解除退避以便立即同步心跳与统计
                    resetBridgeBackoffForLiveChange()
                }
                if (ctx != null && !isBridgeInBackoff(nowMono) && (changed || !usageSyncedFromBridge)) {
                    refreshTodayUsageLocked(ctx, nowMono)
                }
                return@synchronized changed
            }

            // Tier 2: BridgeProvider Binder IPC 降级（仅当 XSharedPreferences 不可用时调用，带退避）
            if (ctx != null && (force || xspJustFailed || !isBridgeInBackoff(nowMono))) {
                val bridgeCfg = readFromBridgeProviderLocked(ctx, force, nowMono)
                if (bridgeCfg != null) {
                    val changed = applyLoadedConfigLocked(
                        newCfg = bridgeCfg,
                        source = "BridgeProvider",
                        isLiveSource = true,
                        persistToHostCache = true
                    )
                    refreshTodayUsageLocked(ctx, nowMono)
                    return@synchronized changed
                }
            }

            // Tier 3: 宿主本地镜像缓存兜底（避免在后台自启受限时退回硬编码默认配置）
            if (!configLoaded && ctx != null) {
                val cached = loadConfigFromHostCache(ctx)
                if (cached != null) {
                    return@synchronized applyLoadedConfigLocked(
                        newCfg = cached,
                        source = "HostCache",
                        isLiveSource = false,
                        persistToHostCache = false
                    )
                }
            }

            false
        }
    }

    private fun getOrCreateXspLocked(): XSharedPreferences? {
        xSharedPrefs?.let { return it }
        return try {
            val xsp = XSharedPreferences(BuildConfig.APPLICATION_ID, ModuleConfig.PREFS_NAME)
            try { xsp.makeWorldReadable() } catch (_: Throwable) {}
            xSharedPrefs = xsp
            xsp
        } catch (_: Throwable) {
            null
        }
    }

    private fun readFromXSharedPreferencesLocked(): ModuleConfig? {
        val xsp = getOrCreateXspLocked() ?: return null
        return try {
            val file = try { xsp.file } catch (_: Throwable) { null }
            if (file == null || !file.canRead()) {
                xSharedPrefs = null
                return null
            }
            xsp.reload()
            if (!xsp.contains(BridgeContract.KEY_CONFIG_VERSION) && xsp.all.isEmpty()) {
                xSharedPrefs = null
                return null
            }
            BridgeContract.prefsToConfig(xsp)
        } catch (_: Throwable) {
            xSharedPrefs = null
            null
        }
    }

    private fun readFromBridgeProviderLocked(ctx: Context, force: Boolean, nowMono: Long): ModuleConfig? {
        return try {
            val cr = ctx.contentResolver
            if (configLoadedFromLive && !force) {
                val vb = cr.call(BridgeContract.AUTHORITY_URI, BridgeContract.METHOD_GET_VERSION, null, null)
                if (vb == null) {
                    markBridgeFailed(nowMono, null)
                    return null
                }
                val remoteVer = vb.getLong(BridgeContract.KEY_CONFIG_VERSION, -1L)
                if (remoteVer > 0L && remoteVer == config.configVersion) {
                    clearBridgeFailure()
                    return null
                }
            }

            val cb = cr.call(BridgeContract.AUTHORITY_URI, BridgeContract.METHOD_GET_CONFIG, null, null)
            if (cb != null) {
                clearBridgeFailure()
                BridgeContract.bundleToConfig(cb)
            } else {
                markBridgeFailed(nowMono, null)
                null
            }
        } catch (t: Throwable) {
            markBridgeFailed(nowMono, t)
            null
        }
    }

    private fun applyLoadedConfigLocked(
        newCfg: ModuleConfig,
        source: String,
        isLiveSource: Boolean,
        persistToHostCache: Boolean
    ): Boolean {
        val changed = !configLoaded || newCfg != config
        config = newCfg
        configLoaded = true
        if (isLiveSource) {
            configLoadedFromLive = true
        }
        // 先应用日志策略，再记录本次同步，避免违背用户设定的 OFF / ERRORS_ONLY 策略
        XLog.configure(newCfg.logMode, newCfg.logMaxEntries)
        if (persistToHostCache) {
            appContext?.let { persistConfigToHostCache(it, newCfg) }
        }
        if (changed) {
            XLog.i(
                "配置同步完成 source=$source ver=${newCfg.configVersion} master=${newCfg.masterEnabled} " +
                    "perm=${newCfg.permanentBlockMode} follow=${newCfg.allowFollowTab} " +
                    "default=${newCfg.defaultSessionMinutes}m max=${newCfg.maxSessionMinutes}m " +
                    "cooldown=${newCfg.cooldownMinutes}m log=${newCfg.logMode.id}/${newCfg.logMaxEntries}"
            )
        }
        return changed
    }

    private fun isBridgeInBackoff(nowMono: Long): Boolean = fallbackState.isInBackoff(nowMono)

    private fun markBridgeFailed(nowMono: Long, t: Throwable?, isConfigFallback: Boolean = true) {
        when (fallbackState.recordBridgeFailure(nowMono, isConfigFallback)) {
            BridgeFailureLogAction.LOG_XSP_SOFT ->
                XLog.d("BridgeProvider 暂不可达（XSharedPreferences 已生效，跳过后台统计上报）: ${t?.message ?: "null"}")
            BridgeFailureLogAction.LOG_BACKGROUND_SOFT ->
                XLog.d("BridgeProvider 后台上报暂不可达（已进入退避）: ${t?.message ?: "null"}")
            BridgeFailureLogAction.LOG_CONFIG_ERROR -> {
                if (t != null) {
                    XLog.e("BridgeProvider 暂不可达（已启用本地缓存/退避，不会重复刷屏）", t)
                } else {
                    XLog.e("BridgeProvider 返回空结果（已启用本地缓存/退避，不会重复刷屏）")
                }
            }
            BridgeFailureLogAction.SUPPRESS -> Unit
        }
    }

    private fun clearBridgeFailure() {
        fallbackState.clearBridgeFailure()
    }

    private fun resetBridgeBackoffForLiveChange() {
        fallbackState.resetBackoffOnly()
        lastHeartbeatAttemptMono = 0L
    }

    private fun refreshTodayUsageLocked(ctx: Context, nowMono: Long) {
        val fallbackDay = DisciplineEngine.computeDayKey(System.currentTimeMillis(), config.dayResetHour)
        normalizeLocalUsageDay(fallbackDay)
        try {
            val ub = ctx.contentResolver.call(BridgeContract.AUTHORITY_URI, BridgeContract.METHOD_GET_TODAY_USAGE, null, null)
            if (ub != null) {
                clearBridgeFailure()
                usageSyncedFromBridge = true
                val remote = BridgeContract.bundleToUsage(ub, fallbackDay)
                updateTodayUsageLocally(mergeUsage(todayUsage, remote, fallbackDay))
            } else {
                markBridgeFailed(nowMono, null, isConfigFallback = false)
            }
        } catch (t: Throwable) {
            markBridgeFailed(nowMono, t, isConfigFallback = false)
        }
    }

    fun reportHeartbeatIfNeeded(force: Boolean = false) {
        val ctx = appContext ?: return
        if (heartbeatSucceeded.get()) return
        val nowMono = SystemClock.elapsedRealtime()
        if (!force && lastHeartbeatAttemptMono > 0L && (nowMono - lastHeartbeatAttemptMono) < HEARTBEAT_RETRY_INTERVAL_MS) {
            return
        }
        if (!force && isBridgeInBackoff(nowMono)) return
        lastHeartbeatAttemptMono = nowMono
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
            val res = ctx.contentResolver.call(BridgeContract.AUTHORITY_URI, BridgeContract.METHOD_REPORT_HEARTBEAT, null, extras)
            if (res != null) {
                heartbeatSucceeded.set(true)
                clearBridgeFailure()
            } else {
                markBridgeFailed(nowMono, null, isConfigFallback = false)
            }
        } catch (t: Throwable) {
            markBridgeFailed(nowMono, t, isConfigFallback = false)
        }
    }

    fun reportInterceptIfDue() {
        val ctx = appContext ?: return
        val nowMono = SystemClock.elapsedRealtime()
        if (nowMono - lastInterceptReportMono < INTERCEPT_COOLDOWN_MS) return
        lastInterceptReportMono = nowMono

        val dayKey = DisciplineEngine.computeDayKey(System.currentTimeMillis(), config.dayResetHour)
        val localNext = normalizeDay(todayUsage, dayKey).let { it.copy(interceptedCount = it.interceptedCount + 1) }
        updateTodayUsageLocally(localNext)

        if (isBridgeInBackoff(nowMono)) return
        try {
            val ub = ctx.contentResolver.call(BridgeContract.AUTHORITY_URI, BridgeContract.METHOD_REPORT_INTERCEPT, null, null)
            if (ub != null) {
                clearBridgeFailure()
                val remote = BridgeContract.bundleToUsage(ub, dayKey)
                updateTodayUsageLocally(mergeUsage(localNext, remote, dayKey))
            } else {
                markBridgeFailed(nowMono, null, isConfigFallback = false)
            }
        } catch (t: Throwable) {
            markBridgeFailed(nowMono, t, isConfigFallback = false)
        }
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

    private fun ensureUsageLoaded() {
        if (usageLoaded) return
        val ctx = appContext ?: return
        synchronized(this) {
            if (usageLoaded) return
            try {
                val sp = ctx.getSharedPreferences(HOST_USAGE_CACHE_SP, Context.MODE_PRIVATE)
                val savedDay = sp.getString(KEY_USAGE_DAY, "") ?: ""
                val todayKey = DisciplineEngine.computeDayKey(System.currentTimeMillis(), config.dayResetHour)
                todayUsage = if (savedDay == todayKey) {
                    DailyUsageRecord(
                        dayKey = savedDay,
                        interceptedCount = sp.getInt(KEY_USAGE_INTERCEPT, 0),
                        sessionsCount = sp.getInt(KEY_USAGE_SESSIONS, 0),
                        browsedMinutes = sp.getInt(KEY_USAGE_MINUTES, 0),
                        earlyEndedCount = sp.getInt(KEY_USAGE_EARLY, 0)
                    )
                } else {
                    DailyUsageRecord(todayKey)
                }
                usageLoaded = true
            } catch (_: Throwable) {}
        }
    }

    fun saveTimerOnSessionStart(snapshot: TimerSnapshot) {
        persistTimerLocally(snapshot)
        val dayKey = DisciplineEngine.computeDayKey(System.currentTimeMillis(), config.dayResetHour)
        val localNext = normalizeDay(todayUsage, dayKey).let { it.copy(sessionsCount = it.sessionsCount + 1) }
        updateTodayUsageLocally(localNext)

        val ctx = appContext ?: return
        val nowMono = SystemClock.elapsedRealtime()
        if (isBridgeInBackoff(nowMono)) return
        try {
            val extras = BridgeContract.timerToBundle(snapshot)
            val ub = ctx.contentResolver.call(BridgeContract.AUTHORITY_URI, BridgeContract.METHOD_REPORT_SESSION_START, null, extras)
            if (ub != null) {
                clearBridgeFailure()
                val remote = BridgeContract.bundleToUsage(ub, dayKey)
                updateTodayUsageLocally(mergeUsage(localNext, remote, dayKey))
            } else {
                markBridgeFailed(nowMono, null, isConfigFallback = false)
            }
        } catch (t: Throwable) {
            markBridgeFailed(nowMono, t, isConfigFallback = false)
        }
    }

    fun saveTimerOnSessionSettle(
        snapshot: TimerSnapshot,
        startedAtMs: Long,
        plannedMinutes: Int,
        actualMinutes: Int,
        endedEarly: Boolean
    ) {
        persistTimerLocally(snapshot)
        val dayKey = DisciplineEngine.computeDayKey(System.currentTimeMillis(), config.dayResetHour)
        val localNext = normalizeDay(todayUsage, dayKey).let {
            it.copy(
                browsedMinutes = it.browsedMinutes + actualMinutes.coerceAtLeast(0),
                earlyEndedCount = it.earlyEndedCount + if (endedEarly) 1 else 0
            )
        }
        updateTodayUsageLocally(localNext)

        val ctx = appContext ?: return
        val nowMono = SystemClock.elapsedRealtime()
        if (isBridgeInBackoff(nowMono)) return
        try {
            val extras = BridgeContract.timerToBundle(snapshot).apply {
                putLong(BridgeContract.KEY_STARTED_WALL_MS, startedAtMs)
                putInt(BridgeContract.KEY_PLANNED_MIN, plannedMinutes)
                putInt(BridgeContract.KEY_ACTUAL_MIN, actualMinutes)
                putBoolean(BridgeContract.KEY_ENDED_EARLY, endedEarly)
            }
            val ub = ctx.contentResolver.call(BridgeContract.AUTHORITY_URI, BridgeContract.METHOD_REPORT_SESSION_SETTLE, null, extras)
            if (ub != null) {
                clearBridgeFailure()
                val remote = BridgeContract.bundleToUsage(ub, dayKey)
                updateTodayUsageLocally(mergeUsage(localNext, remote, dayKey))
            } else {
                markBridgeFailed(nowMono, null, isConfigFallback = false)
            }
        } catch (t: Throwable) {
            markBridgeFailed(nowMono, t, isConfigFallback = false)
        }
    }

    private fun normalizeDay(rec: DailyUsageRecord, targetDay: String): DailyUsageRecord =
        if (rec.dayKey == targetDay) rec else DailyUsageRecord(targetDay)

    private fun normalizeLocalUsageDay(targetDay: String) {
        if (todayUsage.dayKey != targetDay) {
            updateTodayUsageLocally(DailyUsageRecord(targetDay))
        }
    }

    private fun mergeUsage(local: DailyUsageRecord, remote: DailyUsageRecord, dayKey: String): DailyUsageRecord {
        val l = normalizeDay(local, dayKey)
        val r = normalizeDay(remote, dayKey)
        return DailyUsageRecord(
            dayKey = dayKey,
            interceptedCount = maxOf(l.interceptedCount, r.interceptedCount),
            sessionsCount = maxOf(l.sessionsCount, r.sessionsCount),
            browsedMinutes = maxOf(l.browsedMinutes, r.browsedMinutes),
            earlyEndedCount = maxOf(l.earlyEndedCount, r.earlyEndedCount)
        )
    }

    private fun updateTodayUsageLocally(rec: DailyUsageRecord) {
        todayUsage = rec
        usageLoaded = true
        val ctx = appContext ?: return
        try {
            ctx.getSharedPreferences(HOST_USAGE_CACHE_SP, Context.MODE_PRIVATE).edit()
                .putString(KEY_USAGE_DAY, rec.dayKey)
                .putInt(KEY_USAGE_INTERCEPT, rec.interceptedCount)
                .putInt(KEY_USAGE_SESSIONS, rec.sessionsCount)
                .putInt(KEY_USAGE_MINUTES, rec.browsedMinutes)
                .putInt(KEY_USAGE_EARLY, rec.earlyEndedCount)
                .apply()
        } catch (_: Throwable) {}
    }

    private fun loadConfigFromHostCache(ctx: Context): ModuleConfig? = try {
        val sp = ctx.getSharedPreferences(HOST_CONFIG_CACHE_SP, Context.MODE_PRIVATE)
        if (!sp.contains(BridgeContract.KEY_CONFIG_VERSION)) null
        else BridgeContract.prefsToConfig(sp)
    } catch (_: Throwable) {
        null
    }

    private fun persistConfigToHostCache(ctx: Context, cfg: ModuleConfig) {
        try {
            val editor = ctx.getSharedPreferences(HOST_CONFIG_CACHE_SP, Context.MODE_PRIVATE).edit()
            BridgeContract.writeConfigToEditor(editor, cfg).apply()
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
