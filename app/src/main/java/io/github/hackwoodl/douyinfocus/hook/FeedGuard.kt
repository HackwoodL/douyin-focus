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
import io.github.hackwoodl.douyinfocus.core.logic.BottomTabKind
import io.github.hackwoodl.douyinfocus.core.logic.DisciplineEngine
import io.github.hackwoodl.douyinfocus.core.logic.DouyinBottomBarMatcher
import io.github.hackwoodl.douyinfocus.core.logic.DouyinFocusPolicy
import io.github.hackwoodl.douyinfocus.core.logic.FeedMatcher
import io.github.hackwoodl.douyinfocus.core.logic.TimeFormatter
import io.github.hackwoodl.douyinfocus.core.model.BlockReason
import io.github.hackwoodl.douyinfocus.core.model.FloatingPillMode
import io.github.hackwoodl.douyinfocus.core.model.GateDecision
import io.github.hackwoodl.douyinfocus.core.model.ModuleConfig
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap

/**
 * 抖音首页信息流与配置热同步总协调守卫：
 * - 单一协调入口在 Activity#onResume 刷新 HostBridgeClient.refreshConfigIfNeeded()，
 *   统一同步遮罩、关注放行、永久屏蔽与 DouyinBottomBarGuard，防止多守卫重复抢消费 configVersion；
 * - 挂载 Fragment 生命周期（onResume / onViewCreated / setUserVisibleHint）与 FeedFragment#handlePageResume，
 *   精准识别顶部「推荐 / 关注」水平滑动切换与「放行关注页」热切换；
 * - 配合 TTPlayer Native JNI 三层焦点静音与放风自动续播，确保冷启动零漏音、非首页与放风丝滑恢复。
 */
class FeedGuard(
    private val audioSilencer: AudioSilencer,
    private val bottomBarGuard: DouyinBottomBarGuard
) {

    private val feedRoots = Collections.newSetFromMap(WeakHashMap<ViewGroup, Boolean>())
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private val reminderCallbacks = ArrayList<Runnable>()
    @Volatile private var currentActivityRef: WeakReference<Activity>? = null
    @Volatile private var scheduledForBrowseUntil = 0L
    @Volatile private var activeFeedKey: String? = null
    @Volatile private var isMainHostForeground: Boolean = false
    @Volatile private var feedFragmentClass: Class<*>? = null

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
            val cfg = HostBridgeClient.config
            if (!cfg.masterEnabled || cfg.permanentBlockMode) {
                overlayRenderer.removeFloatingPill()
                return
            }
            val nowWall = System.currentTimeMillis()
            val nowMono = SystemClock.elapsedRealtime()
            val left = DisciplineEngine.browseRemainingMs(HostBridgeClient.timerSnapshot, nowWall, nowMono)
            if (left <= 0L) {
                settleAndReblack(endedEarly = false)
                return
            }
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
        installActivityResumeCoordinator()
        installFragmentHooks(classLoader)
        installFeedFragmentPageResumeHook(classLoader)
    }

    private fun installActivityResumeCoordinator() {
        try {
            XposedBridge.hookAllMethods(Activity::class.java, "onResume", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        val act = param.thisObject as? Activity ?: return
                        onActivityResumed(act)
                    } catch (t: Throwable) {
                        XLog.e("Activity#onResume 协调回调异常（已忽略）", t)
                    }
                }
            })
            XLog.i("已挂 Activity#onResume 统一配置热同步协调入口")
        } catch (t: Throwable) {
            XLog.e("挂载 Activity#onResume 失败", t)
        }
    }

    private fun installFragmentHooks(classLoader: ClassLoader) {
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

            try {
                XposedBridge.hookAllMethods(fragClass, "setUserVisibleHint", object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        try {
                            val visible = param.args?.firstOrNull() as? Boolean ?: return
                            if (visible) {
                                onFragmentBecameVisible(param.thisObject, "setUserVisibleHint")
                            }
                        } catch (_: Throwable) {}
                    }
                })
                XLog.i("已挂 Fragment#setUserVisibleHint 切换 Hook")
            } catch (_: Throwable) {}

            try {
                XposedBridge.hookAllMethods(fragClass, "onHiddenChanged", object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        try {
                            val hidden = param.args?.firstOrNull() as? Boolean ?: return
                            if (!hidden) {
                                onFragmentBecameVisible(param.thisObject, "onHiddenChanged")
                            }
                        } catch (_: Throwable) {}
                    }
                })
                XLog.i("已挂 Fragment#onHiddenChanged 底栏显隐 Hook")
            } catch (_: Throwable) {}
        }
    }

    private fun installFeedFragmentPageResumeHook(classLoader: ClassLoader) {
        val feedFragCls = XposedHelpers.findClassIfExists(HookAnchors.FEED_FRAGMENT_BASE_CLASS, classLoader) ?: return
        feedFragmentClass = feedFragCls
        try {
            XposedBridge.hookAllMethods(feedFragCls, "handlePageResume", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        val resumed = param.args?.firstOrNull() as? Boolean ?: true
                        if (resumed) {
                            onFragmentBecameVisible(param.thisObject, "handlePageResume")
                        }
                    } catch (_: Throwable) {}
                }
            })
            XLog.i("已挂 FeedFragment#handlePageResume 顶栏切换 Hook")
        } catch (_: Throwable) {}
    }

    private fun onActivityResumed(activity: Activity) {
        currentActivityRef = WeakReference(activity)
        HostBridgeClient.attachContext(activity)

        val prevConfig = HostBridgeClient.config
        val configChanged = HostBridgeClient.refreshConfigIfNeeded(bypassThrottle = true)
        val newConfig = HostBridgeClient.config
        HostBridgeClient.reportHeartbeatIfNeeded()
        settleIfExpiredUnsettled()
        applyForceLockIfRequested()

        val isMain = FeedMatcher.isMainHostActivityName(activity.javaClass.name)
        isMainHostForeground = isMain

        if (isMain) {
            bottomBarGuard.syncForActivity(activity)
        } else {
            // 切入搜索页、视频详情页、私信独立 Activity 等非首页界面，立刻恢复正常出声
            audioSilencer.setMuted(false)
        }

        if (configChanged) {
            refreshAllTrackedRoots(forceMuteCheck = isMain)
            val turnedOffMaster = prevConfig.masterEnabled && !newConfig.masterEnabled
            val newlyAllowedFollow = !prevConfig.allowFollowTab && newConfig.allowFollowTab &&
                activeFeedKey == FeedMatcher.FEED_FOLLOWING_KEY
            if (isMain && (turnedOffMaster || newlyAllowedFollow)) {
                audioSilencer.setMuted(false, force = true)
                audioSilencer.resumePausedEngines()
            }
            if (newConfig.permanentBlockMode && !prevConfig.permanentBlockMode) {
                cancelScheduledTimers()
                overlayRenderer.removeFloatingPill()
            }
        }
    }

    /** 底部 Tab 切换回调（由 DouyinBottomBarGuard 实时通知）。 */
    fun onBottomTabChanged(tabTag: String) {
        if (!HostBridgeClient.config.masterEnabled) {
            audioSilencer.setMuted(false)
            return
        }
        val isFeedContainer = DouyinBottomBarMatcher.isFeedBottomTabTag(tabTag)
        if (!isFeedContainer) {
            // 切到「消息」或「我」，立刻解除静音
            audioSilencer.setMuted(false, force = true)
            return
        }
        // 切到非首页信息流底栏（朋友 / 商城）时重置 activeFeedKey，避免关注放行态串台
        when (DouyinBottomBarMatcher.classifyTab(tabId = tabTag, tabType = tabTag)) {
            BottomTabKind.FRIENDS -> activeFeedKey = "feed_friends"
            BottomTabKind.MALL -> activeFeedKey = "feed_mall"
            else -> {}
        }
        // 切回首页 / 朋友 / 商城时立即按当前策略重算遮罩与静音
        refreshAllTrackedRoots(forceMuteCheck = true)
    }

    private fun onFragmentBecameVisible(fragment: Any?, source: String) {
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
        if (configChanged) {
            bottomBarGuard.syncTracked()
            refreshAllTrackedRoots(forceMuteCheck = true)
        }

        val config = HostBridgeClient.config
        if (!config.masterEnabled) {
            audioSilencer.setMuted(false)
            overlayRenderer.removeOverlay(root)
            overlayRenderer.removeFloatingPill()
            return
        }

        val match = classifyFragment(fragment, root)
        when (match) {
            is FeedMatcher.MatchResult.Excluded -> {
                audioSilencer.setMuted(false, force = true)
            }
            is FeedMatcher.MatchResult.NonFeed -> {
                if (source == "onHiddenChanged" && FeedMatcher.isHomeContainerName(fragment.javaClass.name)) {
                    if (fragment.javaClass.name.lowercase().contains("familiar")) {
                        activeFeedKey = "feed_friends"
                    }
                    refreshAllTrackedRoots(forceMuteCheck = true)
                }
                return
            }
            is FeedMatcher.MatchResult.Feed -> {
                activeFeedKey = match.feedKey
                try { root.setTag(HookAnchors.KEY_FEED_KEY, match.feedKey) } catch (_: Throwable) {}
                attachKeeper(root)
                applyDecisionToRoot(
                    root = root,
                    feedKey = match.feedKey,
                    isForegroundEvent = true,
                    feedLabel = match.label,
                    fragName = "${fragment.javaClass.name}#$source"
                )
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

        val act = try { XposedHelpers.callMethod(fragment, "getActivity") as? Activity } catch (_: Throwable) { null }
        if (act != null) {
            currentActivityRef = WeakReference(act)
            isMainHostForeground = FeedMatcher.isMainHostActivityName(act.javaClass.name)
        }

        if (configChanged) {
            bottomBarGuard.syncForActivity(act)
            refreshAllTrackedRoots(forceMuteCheck = isMainHostForeground)
        }

        val config = HostBridgeClient.config
        if (!config.masterEnabled) {
            if (method == "onResume") audioSilencer.setMuted(false)
            overlayRenderer.removeOverlay(root)
            overlayRenderer.removeFloatingPill()
            return
        }

        val userVisibleHint = readUserVisibleHint(fragment)
        val isResume = method == "onResume" && userVisibleHint
        val fragName = fragment.javaClass.name
        val match = classifyFragment(fragment, root)

        DiagnosticCollector.maybeDump(root, fragName, method, match)

        when (match) {
            is FeedMatcher.MatchResult.Excluded -> {
                if (isResume) audioSilencer.setMuted(false, force = true)
                return
            }
            is FeedMatcher.MatchResult.NonFeed -> return
            is FeedMatcher.MatchResult.Feed -> {
                if (isResume) {
                    activeFeedKey = match.feedKey
                }
                try { root.setTag(HookAnchors.KEY_FEED_KEY, match.feedKey) } catch (_: Throwable) {}
                attachKeeper(root)
                applyDecisionToRoot(
                    root = root,
                    feedKey = match.feedKey,
                    isForegroundEvent = isResume,
                    feedLabel = match.label,
                    fragName = fragName
                )
            }
        }
    }

    private fun classifyFragment(fragment: Any, root: ViewGroup): FeedMatcher.MatchResult {
        val fragName = fragment.javaClass.name
        val isUnderHome = if (fragName.lowercase().contains("photos")) isUnderHomeContainer(fragment) else false
        val isFeedSub = try { feedFragmentClass?.isInstance(fragment) == true } catch (_: Throwable) { false }
        val initialMatch = FeedMatcher.classify(
            fragmentClassName = fragName,
            isUnderHomeContainer = isUnderHome,
            hasVideoMarker = false,
            isFeedSubclass = isFeedSub
        )
        return if (initialMatch is FeedMatcher.MatchResult.NonFeed && !FeedMatcher.isContainerDenied(fragName)) {
            if (treeHasVideoMarker(root, 0)) {
                FeedMatcher.MatchResult.Feed(FeedMatcher.CATCHALL_KEY, "视频流")
            } else {
                initialMatch
            }
        } else {
            initialMatch
        }
    }

    private fun readUserVisibleHint(fragment: Any): Boolean = try {
        @Suppress("DEPRECATION")
        (XposedHelpers.callMethod(fragment, "getUserVisibleHint") as? Boolean) ?: true
    } catch (_: Throwable) {
        true
    }

    private fun applyDecisionToRoot(
        root: ViewGroup,
        feedKey: String?,
        isForegroundEvent: Boolean,
        feedLabel: String? = null,
        fragName: String? = null
    ) {
        val config = HostBridgeClient.config

        // 开启「放行关注页」时，关注流免遮罩免静音
        if (!DouyinFocusPolicy.shouldShieldFeed(feedKey, config)) {
            overlayRenderer.removeOverlay(root)
            setSurfacesVisibility(root, invisible = false)
            if (isForegroundEvent) {
                val wasMuted = audioSilencer.muteAll
                audioSilencer.setMuted(false, force = true)
                if (wasMuted) audioSilencer.resumePausedEngines()
            }
            return
        }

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
                val inFeedTab = bottomBarGuard.isCurrentTabFeedContainer(currentActivityRef?.get())
                if (isForegroundEvent && inFeedTab) {
                    audioSilencer.setMuted(config.mutePlayer)
                }
                val rebuilt = overlayRenderer.ensureOverlay(root, config, decision)
                if (rebuilt && config.mutePlayer) {
                    setSurfacesVisibility(root, invisible = true)
                }
                if (isForegroundEvent && inFeedTab) {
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
        HostBridgeClient.refreshConfigIfNeeded(bypassThrottle = true)
        settleIfExpiredUnsettled()
        applyForceLockIfRequested()
        val cfg = HostBridgeClient.config
        val s = AppStrings.of(cfg.language)
        val latestDecision = evaluateNow()
        if (latestDecision is GateDecision.Block && latestDecision.reason != BlockReason.READY_TO_BROWSE) {
            refreshAllTrackedRoots(forceMuteCheck = true)
            when (latestDecision.reason) {
                BlockReason.COOLDOWN -> toast(context, s.toastCooldownWait(TimeFormatter.formatCountdown(latestDecision.cooldownRemainingMs)))
                BlockReason.CURFEW -> toast(context, s.toastCurfewActive(latestDecision.curfewWindowText ?: ""))
                BlockReason.DAILY_MINUTES_EXCEEDED -> toast(context, s.toastDailyMinFull)
                BlockReason.DAILY_SESSIONS_EXCEEDED -> toast(context, s.toastDailySessFull)
                else -> {}
            }
            return
        }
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
        // 放风开始后自动续播被静音器暂停的视频，无需用户手动滑动
        audioSilencer.resumePausedEngines()

        scheduledForBrowseUntil = 0L
        ensureBrowseTimersScheduled()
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
        val inFeedTab = bottomBarGuard.isCurrentTabFeedContainer(currentActivityRef?.get())
        val activeFeedAllowed = !DouyinFocusPolicy.shouldShieldFeed(activeFeedKey, cfg)
        var shouldMuteNow = false

        for (r in roots) {
            try {
                val rootFeedKey = r.getTag(HookAnchors.KEY_FEED_KEY) as? String
                val rootAllowedByFollow = !DouyinFocusPolicy.shouldShieldFeed(rootFeedKey, cfg)
                if (!cfg.masterEnabled || decision is GateDecision.Allow || rootAllowedByFollow) {
                    overlayRenderer.removeOverlay(r)
                    setSurfacesVisibility(r, invisible = false)
                } else if (decision is GateDecision.Block) {
                    val rebuilt = overlayRenderer.ensureOverlay(r, cfg, decision)
                    if (rebuilt && cfg.mutePlayer) {
                        setSurfacesVisibility(r, invisible = true)
                    }
                    if (inFeedTab && !activeFeedAllowed && (forceMuteCheck || r.hasWindowFocus()) && cfg.mutePlayer) {
                        shouldMuteNow = true
                    }
                }
            } catch (_: Throwable) {}
        }

        if (!cfg.masterEnabled || decision is GateDecision.Allow || !inFeedTab || activeFeedAllowed || !cfg.mutePlayer) {
            audioSilencer.setMuted(false)
        } else if (shouldMuteNow) {
            audioSilencer.setMuted(true, force = forceMuteCheck)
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
                    val rootFeedKey = root.getTag(HookAnchors.KEY_FEED_KEY) as? String
                    if (!cfg.masterEnabled || !DouyinFocusPolicy.shouldShieldFeed(rootFeedKey, cfg)) {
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
                            val inFeedTab = bottomBarGuard.isCurrentTabFeedContainer(currentActivityRef?.get())
                            val activeFeedAllowed = !DouyinFocusPolicy.shouldShieldFeed(activeFeedKey, cfg)
                            if (root.hasWindowFocus() && inFeedTab && !activeFeedAllowed) {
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
