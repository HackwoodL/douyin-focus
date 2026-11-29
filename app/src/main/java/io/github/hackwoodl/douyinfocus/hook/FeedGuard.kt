package io.github.hackwoodl.douyinfocus.hook

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.Toast
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import io.github.hackwoodl.douyinfocus.XLog
import io.github.hackwoodl.douyinfocus.core.i18n.AppStrings
import io.github.hackwoodl.douyinfocus.core.logic.DisciplineEngine
import io.github.hackwoodl.douyinfocus.core.logic.FeedMatcher
import io.github.hackwoodl.douyinfocus.core.model.FloatingPillMode
import io.github.hackwoodl.douyinfocus.core.model.GateDecision
import io.github.hackwoodl.douyinfocus.core.model.ModuleConfig
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap

/**
 * 抖音首页信息流守卫：
 * - 挂载 Fragment 生命周期 Hook（onResume / onViewCreated）；
 * - 按 FeedMatcher 分类，配合 hasWindowFocus 焦点门控静音与 O(1) keeper 守护；
 * - 管理放风倒计时、里程碑提醒、悬浮微胶囊（支持点击提前结束）与热更新刷新。
 */
class FeedGuard(private val audioSilencer: AudioSilencer) {

    private val feedRoots = Collections.newSetFromMap(WeakHashMap<ViewGroup, Boolean>())
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private val reminderCallbacks = ArrayList<Runnable>()
    @Volatile private var currentActivityRef: WeakReference<Activity>? = null
    @Volatile private var scheduledForBrowseUntil = 0L

    private val overlayRenderer: OverlayRenderer by lazy {
        OverlayRenderer(
            evaluateCurrentGate = { evaluateNow() },
            onStartBrowseRequested = { minutes, ctx -> startBrowseSession(minutes, ctx) },
            onEndBrowseEarlyRequested = { ctx -> endBrowseEarly(ctx) }
        )
    }

    private val reblackRunnable = Runnable { settleAndReblack(endedEarly = false) }

    private val pillTickerRunnable = object : Runnable {
        override fun run() {
            val nowWall = System.currentTimeMillis()
            val nowMono = SystemClock.elapsedRealtime()
            val left = DisciplineEngine.browseRemainingMs(HostBridgeClient.timerSnapshot, nowWall, nowMono)
            if (left <= 0L) {
                settleAndReblack(endedEarly = false)
                return
            }
            val cfg = HostBridgeClient.config
            val inLastMinute = left <= ModuleConfig.LAST_MINUTE_PILL_SECONDS * 1000L
            val inFinalWarning = left <= ModuleConfig.FINAL_WARNING_SECONDS * 1000L
            val shouldShowPill = when (cfg.floatingPillMode) {
                FloatingPillMode.ALWAYS -> true
                FloatingPillMode.LAST_MINUTE -> inLastMinute
                FloatingPillMode.OFF -> false
            }
            if (shouldShowPill) {
                overlayRenderer.showOrUpdateFloatingPill(
                    activity = currentActivityRef?.get(),
                    remainingMs = left,
                    isFinalCountdown = inFinalWarning
                )
            } else {
                overlayRenderer.removeFloatingPill()
            }
            val nextDelay = if (shouldShowPill || left <= (ModuleConfig.LAST_MINUTE_PILL_SECONDS + 5) * 1000L) 1000L else 5000L
            mainHandler.postDelayed(this, nextDelay)
        }
    }

    fun install(classLoader: ClassLoader) {
        for (clazzName in HookAnchors.FRAGMENT_BASE_CLASSES) {
            val fragClass = XposedHelpers.findClassIfExists(clazzName, classLoader) ?: continue
            for (method in HookAnchors.FRAGMENT_LIFECYCLE_METHODS) {
                val mName = method
                try {
                    XposedBridge.hookAllMethods(fragClass, method, object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            try {
                                onFragmentLifecycle(param.thisObject, mName)
                            } catch (t: Throwable) {
                                XLog.e("Fragment 回调异常（已忽略）", t)
                            }
                        }
                    })
                    XLog.i("已挂 Fragment Hook: $clazzName#$method")
                } catch (t: Throwable) {
                    XLog.e("挂载 $clazzName#$method 失败", t)
                }
            }
        }
    }

    private fun onFragmentLifecycle(fragment: Any?, method: String) {
        if (fragment == null) return
        val root = (try {
            XposedHelpers.callMethod(fragment, "getView") as? View
        } catch (_: Throwable) {
            null
        }) as? ViewGroup ?: return

        HostBridgeClient.attachContext(root.context)
        val configChanged = HostBridgeClient.refreshConfigIfNeeded()
        settleIfExpiredUnsettled()
        applyForceLockIfRequested()

        val isResume = method == "onResume"
        try {
            (XposedHelpers.callMethod(fragment, "getActivity") as? Activity)?.let {
                currentActivityRef = WeakReference(it)
            }
        } catch (_: Throwable) {}

        if (configChanged) {
            refreshAllTrackedRoots()
        }

        val config = HostBridgeClient.config
        if (!config.masterEnabled) {
            if (isResume) audioSilencer.setMuted(false)
            overlayRenderer.removeOverlay(root)
            overlayRenderer.removeFloatingPill()
            return
        }

        val fragName = fragment.javaClass.name
        val isUnderHome = if (fragName.lowercase().contains("photos")) isUnderHomeContainer(fragment) else false
        val initialMatch = FeedMatcher.classify(fragName, isUnderHomeContainer = isUnderHome, hasVideoMarker = false)
        val match = if (initialMatch is FeedMatcher.MatchResult.NonFeed && !FeedMatcher.isContainerDenied(fragName)) {
            if (treeHasVideoMarker(root, 0)) {
                FeedMatcher.MatchResult.Feed(FeedMatcher.CATCHALL_KEY, "视频流")
            } else {
                initialMatch
            }
        } else {
            initialMatch
        }

        DiagnosticCollector.maybeDump(root, fragName, method, match)

        when (match) {
            is FeedMatcher.MatchResult.Excluded -> {
                if (isResume) audioSilencer.setMuted(false, force = true)
                return
            }
            is FeedMatcher.MatchResult.NonFeed -> return
            is FeedMatcher.MatchResult.Feed -> {
                try { root.setTag(HookAnchors.KEY_FEED_KEY, match.feedKey) } catch (_: Throwable) {}
                attachKeeper(root)
                applyDecisionToRoot(root, isForegroundEvent = isResume, feedLabel = match.label, fragName = fragName)
            }
        }
    }

    private fun applyDecisionToRoot(
        root: ViewGroup,
        isForegroundEvent: Boolean,
        feedLabel: String? = null,
        fragName: String? = null
    ) {
        val config = HostBridgeClient.config
        val decision = evaluateNow()
        when (decision) {
            is GateDecision.Allow -> {
                if (isForegroundEvent) audioSilencer.setMuted(false)
                overlayRenderer.removeOverlay(root)
                setSurfacesVisibility(root, invisible = false)
                if (decision.isFromTimer) {
                    ensureBrowseTimersScheduled()
                } else {
                    overlayRenderer.removeFloatingPill()
                }
            }
            is GateDecision.Block -> {
                overlayRenderer.removeFloatingPill()
                if (isForegroundEvent && config.mutePlayer) {
                    audioSilencer.setMuted(true)
                } else if (isForegroundEvent && !config.mutePlayer) {
                    audioSilencer.setMuted(false)
                }
                val rebuilt = overlayRenderer.ensureOverlay(root, config, decision)
                if (rebuilt && config.mutePlayer) {
                    setSurfacesVisibility(root, invisible = true)
                }
                if (isForegroundEvent) {
                    HostBridgeClient.reportInterceptIfDue()
                    if (config.diagnosticEnabled && feedLabel != null) {
                        XLog.d("已屏蔽 feed=$feedLabel reason=${decision.reason} frag=$fragName")
                    }
                }
            }
        }
    }

    private fun evaluateNow(): GateDecision {
        val nowWall = System.currentTimeMillis()
        val nowMono = SystemClock.elapsedRealtime()
        val minuteOfDay = DisciplineEngine.currentMinuteOfDay(nowWall)
        return DisciplineEngine.evaluateGate(
            rawConfig = HostBridgeClient.config,
            snapshot = HostBridgeClient.timerSnapshot,
            todayUsage = HostBridgeClient.todayUsage,
            nowWallMs = nowWall,
            nowElapsedMs = nowMono,
            minuteOfDay = minuteOfDay
        )
    }

    private fun settleIfExpiredUnsettled() {
        val snap = HostBridgeClient.timerSnapshot
        if (snap.settled || snap.browseUntilWallMs <= 0L) return
        val nowWall = System.currentTimeMillis()
        val nowMono = SystemClock.elapsedRealtime()
        if (DisciplineEngine.browseRemainingMs(snap, nowWall, nowMono) <= 0L) {
            val result = DisciplineEngine.settleSession(
                rawConfig = HostBridgeClient.config,
                snapshot = snap,
                nowWallMs = nowWall,
                nowElapsedMs = nowMono,
                endedEarly = false
            )
            HostBridgeClient.saveTimerOnSessionSettle(
                snapshot = result.updatedSnapshot,
                startedAtMs = snap.sessionStartedWallMs,
                plannedMinutes = snap.plannedMinutes,
                actualMinutes = result.actualMinutes,
                endedEarly = false
            )
        }
    }

    /** 若用户在模块主页点了「提前结束放风」，宿主检测到新的 forceLockRequestedAtMs 即刻落盘并锁屏。 */
    private fun applyForceLockIfRequested() {
        val snap = HostBridgeClient.timerSnapshot
        val reqAt = HostBridgeClient.config.forceLockRequestedAtMs
        if (!snap.settled && snap.sessionStartedWallMs > 0L && reqAt > snap.sessionStartedWallMs) {
            settleAndReblack(endedEarly = true)
            XLog.i("收到模块主页提前结束信号，已立即恢复黑屏")
        }
    }

    private fun startBrowseSession(requestedMinutes: Int, context: Context) {
        val cfg = HostBridgeClient.config
        val nowWall = System.currentTimeMillis()
        val nowMono = SystemClock.elapsedRealtime()
        val (snapshot, granted) = DisciplineEngine.startSession(
            rawConfig = cfg,
            requestedMinutes = requestedMinutes,
            todayUsage = HostBridgeClient.todayUsage,
            nowWallMs = nowWall,
            nowElapsedMs = nowMono
        )
        HostBridgeClient.saveTimerOnSessionStart(snapshot)
        audioSilencer.setMuted(false, force = true)

        val roots = snapshotRoots()
        for (r in roots) {
            overlayRenderer.removeOverlay(r)
            setSurfacesVisibility(r, invisible = false)
        }

        scheduledForBrowseUntil = 0L
        ensureBrowseTimersScheduled()
        val s = AppStrings.of(cfg.language)
        val cdText = s.formatDuration(cfg.cooldownMinutes)
        val msg = if (cfg.cooldownMinutes > 0) {
            s.toastBrowseStartWithCooldown(granted, cdText)
        } else {
            s.toastBrowseStartNoCooldown(granted)
        }
        toast(context, msg)
        XLog.i("放风开始: $granted 分钟，冷静期 ${cfg.cooldownMinutes} 分钟")
    }

    private fun endBrowseEarly(context: Context) {
        settleAndReblack(endedEarly = true)
        toast(context, AppStrings.of(HostBridgeClient.config.language).toastBrowseEndedEarly)
        XLog.i("用户提前结束放风")
    }

    private fun settleAndReblack(endedEarly: Boolean) {
        cancelScheduledTimers()
        overlayRenderer.removeFloatingPill()

        val snap = HostBridgeClient.timerSnapshot
        if (!snap.settled && snap.browseUntilWallMs > 0L) {
            val nowWall = System.currentTimeMillis()
            val nowMono = SystemClock.elapsedRealtime()
            val settlement = DisciplineEngine.settleSession(
                rawConfig = HostBridgeClient.config,
                snapshot = snap,
                nowWallMs = nowWall,
                nowElapsedMs = nowMono,
                endedEarly = endedEarly
            )
            HostBridgeClient.saveTimerOnSessionSettle(
                snapshot = settlement.updatedSnapshot,
                startedAtMs = snap.sessionStartedWallMs,
                plannedMinutes = snap.plannedMinutes,
                actualMinutes = settlement.actualMinutes,
                endedEarly = endedEarly
            )
        }

        refreshAllTrackedRoots(forceMuteCheck = true)
    }

    private fun refreshAllTrackedRoots(forceMuteCheck: Boolean = false) {
        val cfg = HostBridgeClient.config
        val decision = evaluateNow()
        val roots = snapshotRoots()
        for (r in roots) {
            try {
                if (!cfg.masterEnabled || decision is GateDecision.Allow) {
                    overlayRenderer.removeOverlay(r)
                    setSurfacesVisibility(r, invisible = false)
                } else if (decision is GateDecision.Block) {
                    val rebuilt = overlayRenderer.ensureOverlay(r, cfg, decision)
                    if (rebuilt && cfg.mutePlayer) {
                        setSurfacesVisibility(r, invisible = true)
                    }
                    if ((forceMuteCheck || r.hasWindowFocus()) && cfg.mutePlayer) {
                        audioSilencer.setMuted(true, force = forceMuteCheck)
                    }
                }
            } catch (_: Throwable) {}
        }
        if (!cfg.masterEnabled || decision is GateDecision.Allow) {
            audioSilencer.setMuted(false)
        }
    }

    private fun ensureBrowseTimersScheduled() {
        val snap = HostBridgeClient.timerSnapshot
        val bu = snap.browseUntilWallMs
        if (bu <= 0L || scheduledForBrowseUntil == bu) return
        scheduledForBrowseUntil = bu

        val nowWall = System.currentTimeMillis()
        val nowMono = SystemClock.elapsedRealtime()
        val leftMs = DisciplineEngine.browseRemainingMs(snap, nowWall, nowMono)
        if (leftMs <= 0L) {
            settleAndReblack(endedEarly = false)
            return
        }

        cancelScheduledTimers()
        scheduledForBrowseUntil = bu
        try {
            mainHandler.postDelayed(reblackRunnable, leftMs)
            val cfg = HostBridgeClient.config
            if (cfg.remindEnabled) {
                for (m in ModuleConfig.REMINDER_MINUTES) {
                    val delay = leftMs - m * 60_000L
                    if (delay > 10_000L) {
                        val cb = Runnable {
                            val s = AppStrings.of(HostBridgeClient.config.language)
                            toastCurrent(s.toastBrowseRemainingMin(m))
                        }
                        reminderCallbacks.add(cb)
                        mainHandler.postDelayed(cb, delay)
                    }
                }
            }
            mainHandler.post(pillTickerRunnable)
        } catch (_: Throwable) {}
    }

    private fun cancelScheduledTimers() {
        scheduledForBrowseUntil = 0L
        try {
            mainHandler.removeCallbacks(reblackRunnable)
            mainHandler.removeCallbacks(pillTickerRunnable)
            for (cb in reminderCallbacks) mainHandler.removeCallbacks(cb)
            reminderCallbacks.clear()
        } catch (_: Throwable) {}
    }

    private fun attachKeeper(root: ViewGroup) {
        try { synchronized(feedRoots) { feedRoots.add(root) } } catch (_: Throwable) {}
        try {
            if (root.getTag(HookAnchors.KEY_KEEPER) != null) return
            val vto = root.viewTreeObserver ?: return
            val listener = ViewTreeObserver.OnGlobalLayoutListener {
                try {
                    val cfg = HostBridgeClient.config
                    if (!cfg.masterEnabled) {
                        overlayRenderer.removeOverlay(root)
                        setSurfacesVisibility(root, invisible = false)
                        return@OnGlobalLayoutListener
                    }
                    val decision = evaluateNow()
                    when (decision) {
                        is GateDecision.Block -> {
                            val rebuilt = overlayRenderer.ensureOverlay(root, cfg, decision)
                            if (rebuilt && cfg.mutePlayer) {
                                setSurfacesVisibility(root, invisible = true)
                            }
                            if (root.hasWindowFocus()) {
                                audioSilencer.setMuted(cfg.mutePlayer)
                            }
                        }
                        is GateDecision.Allow -> {
                            audioSilencer.setMuted(false)
                            overlayRenderer.removeOverlay(root)
                            setSurfacesVisibility(root, invisible = false)
                            if (decision.isFromTimer) ensureBrowseTimersScheduled()
                        }
                    }
                } catch (_: Throwable) {}
            }
            vto.addOnGlobalLayoutListener(listener)
            root.setTag(HookAnchors.KEY_KEEPER, listener)
        } catch (t: Throwable) {
            XLog.e("挂载 O(1) keeper 失败", t)
        }
    }

    private fun isUnderHomeContainer(fragment: Any?): Boolean {
        var f = fragment
        var depth = 0
        while (f != null && depth < 12) {
            if (FeedMatcher.isHomeContainerName(f.javaClass.name)) return true
            f = try { XposedHelpers.callMethod(f, "getParentFragment") } catch (_: Throwable) { null }
            depth++
        }
        return false
    }

    private fun treeHasVideoMarker(v: View, depth: Int): Boolean {
        if (depth > HookAnchors.MAX_TREE_DEPTH) return false
        val sn = v.javaClass.simpleName
        if (FeedMatcher.VIDEO_MARKER_KEYWORDS.any { sn.contains(it) }) return true
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                val c = try { v.getChildAt(i) } catch (_: Throwable) { null } ?: continue
                if (treeHasVideoMarker(c, depth + 1)) return true
            }
        }
        return false
    }

    private fun setSurfacesVisibility(root: View, invisible: Boolean) {
        try {
            forEachSurface(root, 0) { s ->
                val target = if (invisible) View.INVISIBLE else View.VISIBLE
                if (s.visibility != target) s.visibility = target
            }
        } catch (_: Throwable) {}
    }

    private fun forEachSurface(v: View, depth: Int, action: (View) -> Unit) {
        if (depth > HookAnchors.MAX_TREE_DEPTH) return
        if (v is SurfaceView || v is TextureView) {
            action(v)
            return
        }
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                val c = try { v.getChildAt(i) } catch (_: Throwable) { null } ?: continue
                forEachSurface(c, depth + 1, action)
            }
        }
    }

    private fun snapshotRoots(): List<ViewGroup> = try {
        synchronized(feedRoots) { feedRoots.toList() }
    } catch (_: Throwable) {
        emptyList()
    }

    private fun toastCurrent(msg: String) {
        val ctx = currentActivityRef?.get() ?: HostBridgeClient.appContext ?: return
        toast(ctx, msg)
    }

    private fun toast(context: Context, msg: String) {
        try { Toast.makeText(context, msg, Toast.LENGTH_SHORT).show() } catch (_: Throwable) {}
    }
}
