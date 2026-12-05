package io.github.hackwoodl.douyinfocus.hook

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.TabHost
import android.widget.TextView
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import io.github.hackwoodl.douyinfocus.XLog
import io.github.hackwoodl.douyinfocus.core.logic.BottomTabKind
import io.github.hackwoodl.douyinfocus.core.logic.DouyinBottomBarMatcher
import io.github.hackwoodl.douyinfocus.core.logic.FeedMatcher
import io.github.hackwoodl.douyinfocus.core.model.ModuleConfig
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap

/**
 * 抖音 41.3.0 底部导航栏精简与 Tab 切换监听守卫。
 *
 * 架构要点：
 * - 不直接 Hook Activity#onResume，也不调用 HostBridgeClient.refreshConfigIfNeeded()，
 *   全部配置热同步由 FeedGuard 单一协调入口驱动，杜绝重复消费 configVersion；
 * - Hook 实机核验的 BottomTab（FrameLayout）与 FragmentTabHost，零混淆资源 ID 依赖；
 * - 永远保留「首页」与「我」；隐藏当前所在 Tab 时自动切回首页；总开关关闭时自动还原所有被模块隐藏的 Tab。
 */
class DouyinBottomBarGuard {

    var onTabSelectionChanged: ((tabTag: String) -> Unit)? = null

    private val lock = Any()
    private val trackedTabs = Collections.newSetFromMap(WeakHashMap<View, Boolean>())

    @Volatile private var cachedActivityRef: WeakReference<Activity>? = null
    @Volatile private var cachedTabHostRef: WeakReference<ViewGroup>? = null
    @Volatile private var cachedBottomContainerRef: WeakReference<ViewGroup>? = null
    @Volatile private var currentBottomTabTag: String = DouyinBottomBarMatcher.TAG_HOME
    @Volatile private var lastNotifiedTabTag: String? = null
    @Volatile private var isApplying: Boolean = false
    @Volatile private var switchingToHomeScheduled: Boolean = false

    fun install(classLoader: ClassLoader) {
        installBottomTabViewHook(classLoader)
        installBottomContainerHook(classLoader)
        installFragmentTabHostHook(classLoader)
    }

    private fun installBottomTabViewHook(classLoader: ClassLoader) {
        val tabCls = XposedHelpers.findClassIfExists(HookAnchors.BOTTOM_TAB_VIEW_CLASS, classLoader)
        if (tabCls == null) {
            XLog.d("未找到 BottomTab 类（将使用底栏容器扫描兜底）")
            return
        }
        try {
            XposedBridge.hookAllConstructors(tabCls, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        val view = param.thisObject as? View ?: return
                        val ctorTabId = param.args?.getOrNull(1) as? String
                        registerBottomTabView(view, ctorTabId)
                    } catch (_: Throwable) {}
                }
            })

            XposedBridge.hookAllMethods(tabCls, "onAttachedToWindow", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        val view = param.thisObject as? View ?: return
                        registerBottomTabView(view, null)
                    } catch (_: Throwable) {}
                }
            })

            XLog.i("已挂底栏 BottomTab Hook（构造 + onAttachedToWindow）")
        } catch (t: Throwable) {
            XLog.e("挂载 BottomTab Hook 失败（已忽略）", t)
        }
    }

    private fun installBottomContainerHook(classLoader: ClassLoader) {
        val containerCls = XposedHelpers.findClassIfExists(HookAnchors.BOTTOM_TAB_CONTAINER_CLASS, classLoader)
        if (containerCls == null) {
            XLog.d("未找到 MainBottomTabContainer 类（跳过）")
            return
        }
        try {
            XposedBridge.hookAllMethods(containerCls, "onAttachedToWindow", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        val container = param.thisObject as? ViewGroup ?: return
                        cachedBottomContainerRef = WeakReference(container)
                        scanContainerForTabs(container)
                        applyToTrackedTabs(HostBridgeClient.config)
                    } catch (_: Throwable) {}
                }
            })
            XLog.i("已挂 MainBottomTabContainer Hook")
        } catch (t: Throwable) {
            XLog.e("挂载 MainBottomTabContainer Hook 失败（已忽略）", t)
        }
    }

    private fun installFragmentTabHostHook(classLoader: ClassLoader) {
        val tabHostCls = XposedHelpers.findClassIfExists(HookAnchors.FRAGMENT_TAB_HOST_CLASS, classLoader)
        if (tabHostCls == null) {
            XLog.d("未找到 FragmentTabHost 类（跳过）")
            return
        }
        try {
            XposedBridge.hookAllMethods(tabHostCls, "onAttachedToWindow", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        val host = param.thisObject as? ViewGroup ?: return
                        cachedTabHostRef = WeakReference(host)
                        readCurrentTabTag(host)?.let { currentBottomTabTag = it }
                    } catch (_: Throwable) {}
                }
            })

            XposedBridge.hookAllMethods(tabHostCls, "onTabChanged", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        val host = param.thisObject as? ViewGroup
                        if (host != null) cachedTabHostRef = WeakReference(host)
                        val tag = (param.args?.firstOrNull() as? String)
                            ?: host?.let { readCurrentTabTag(it) }
                            ?: return
                        notifyTabChangedIfNeeded(tag)
                    } catch (_: Throwable) {}
                }
            })

            XposedBridge.hookAllMethods(TabHost::class.java, "setCurrentTabByTag", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        val host = param.thisObject as? ViewGroup ?: return
                        if (!tabHostCls.isInstance(host)) return
                        cachedTabHostRef = WeakReference(host)
                        val tag = (param.args?.firstOrNull() as? String)
                            ?: readCurrentTabTag(host)
                            ?: return
                        notifyTabChangedIfNeeded(tag)
                    } catch (_: Throwable) {}
                }
            })

            XLog.i("已挂 FragmentTabHost 切换 Hook: onTabChanged / setCurrentTabByTag")
        } catch (t: Throwable) {
            XLog.e("挂载 FragmentTabHost Hook 失败（已忽略）", t)
        }
    }

    private fun notifyTabChangedIfNeeded(tag: String) {
        if (tag.isBlank()) return
        currentBottomTabTag = tag
        if (lastNotifiedTabTag == tag) return
        lastNotifiedTabTag = tag
        onTabSelectionChanged?.invoke(tag)
    }

    /** 由 FeedGuard 在 Activity#onResume 统一调用。 */
    fun syncForActivity(activity: Activity?) {
        val act = activity ?: return
        if (act.isDestroyed || act.isFinishing) return
        if (!FeedMatcher.isMainHostActivityName(act.javaClass.name)) return
        cachedActivityRef = WeakReference(act)

        val tabHost = resolveTabHost(act)
        if (tabHost != null) {
            readCurrentTabTag(tabHost)?.let {
                currentBottomTabTag = it
                lastNotifiedTabTag = it
            }
        }

        if (snapshotTrackedTabs().isEmpty()) {
            discoverBottomTabsInActivity(act)
        } else {
            cachedBottomContainerRef?.get()?.takeIf { it.isAttachedToWindow }?.let { scanContainerForTabs(it) }
        }

        applyToTrackedTabs(HostBridgeClient.config)
    }

    fun syncTracked() {
        val act = cachedActivityRef?.get()
        if (act != null && !act.isDestroyed && !act.isFinishing) {
            resolveTabHost(act)?.let { host ->
                readCurrentTabTag(host)?.let { currentBottomTabTag = it }
            }
        }
        applyToTrackedTabs(HostBridgeClient.config)
    }

    /** 返回当前底部 Tab 是否为信息流容器（首页 / 朋友 / 商城）；消息与个人主页返回 false。 */
    fun isCurrentTabFeedContainer(activity: Activity? = null): Boolean {
        val host = cachedTabHostRef?.get()?.takeIf { it.isAttachedToWindow }
            ?: activity?.let { resolveTabHost(it) }
        val liveTag = host?.let { readCurrentTabTag(it) }
        if (!liveTag.isNullOrBlank()) {
            currentBottomTabTag = liveTag
        }
        return DouyinBottomBarMatcher.isFeedBottomTabTag(currentBottomTabTag)
    }

    private fun registerBottomTabView(view: View, hintTabId: String?) {
        val resolvedId = hintTabId?.takeIf { it.isNotBlank() }
            ?: readStringMethod(view, "getCurrentTabId")
            ?: readStringMethod(view, "getTabType")
            ?: (view.getTag(HookAnchors.KEY_TAB_ID) as? String)
        val tabType = readStringMethod(view, "getTabType")
        val tabDesc = readStringMethod(view, "getTabDesc") ?: view.contentDescription?.toString()
        val labelText = readTabTitleText(view) ?: extractVisibleLabel(view)
        val kind = DouyinBottomBarMatcher.classifyTab(
            tabId = resolvedId,
            tabType = tabType,
            contentDesc = tabDesc,
            labelText = labelText
        )

        try {
            if (!resolvedId.isNullOrBlank()) {
                view.setTag(HookAnchors.KEY_TAB_ID, resolvedId)
            }
            if (kind != BottomTabKind.OTHER || view.getTag(HookAnchors.KEY_TAB_KIND) == null) {
                view.setTag(HookAnchors.KEY_TAB_KIND, kind)
            }
        } catch (_: Throwable) {}

        synchronized(lock) {
            trackedTabs.add(view)
        }

        attachGuardListeners(view)
        view.post {
            try {
                refreshClassificationIfNeeded(view)
                attachGuardListeners(view)
                applyToTrackedTabs(HostBridgeClient.config)
            } catch (_: Throwable) {}
        }
    }

    private fun refreshClassificationIfNeeded(view: View): BottomTabKind {
        val cached = view.getTag(HookAnchors.KEY_TAB_KIND) as? BottomTabKind
        if (cached != null && cached != BottomTabKind.OTHER) return cached
        val tabId = (view.getTag(HookAnchors.KEY_TAB_ID) as? String)
            ?: readStringMethod(view, "getCurrentTabId")
        val tabType = readStringMethod(view, "getTabType")
        val desc = readStringMethod(view, "getTabDesc") ?: view.contentDescription?.toString()
        val label = readTabTitleText(view) ?: extractVisibleLabel(view)
        val kind = DouyinBottomBarMatcher.classifyTab(tabId, tabType, desc, label)
        if (kind != BottomTabKind.OTHER) {
            try { view.setTag(HookAnchors.KEY_TAB_KIND, kind) } catch (_: Throwable) {}
        }
        return kind
    }

    private fun attachGuardListeners(tabView: View) {
        if (tabView.getTag(HookAnchors.KEY_BOTTOM_BAR_GUARDED) != true) {
            try {
                tabView.setTag(HookAnchors.KEY_BOTTOM_BAR_GUARDED, true)
                tabView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                    applyToTrackedTabs(HostBridgeClient.config)
                }
            } catch (_: Throwable) {}
        }
        val parent = tabView.parent as? ViewGroup ?: return
        if (parent.getTag(HookAnchors.KEY_BOTTOM_BAR_GUARDED) != true) {
            try {
                parent.setTag(HookAnchors.KEY_BOTTOM_BAR_GUARDED, true)
                parent.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                    applyToTrackedTabs(HostBridgeClient.config)
                }
            } catch (_: Throwable) {}
        }
    }

    private fun applyToTrackedTabs(config: ModuleConfig) {
        if (isApplying) return
        val views = snapshotTrackedTabs()
        if (views.isEmpty()) return

        isApplying = true
        try {
            val liveCurTag = cachedTabHostRef?.get()?.takeIf { it.isAttachedToWindow }?.let { readCurrentTabTag(it) }
            if (!liveCurTag.isNullOrBlank()) {
                currentBottomTabTag = liveCurTag
            }

            var anyChanged = false
            var hidingCurrentTab = false
            var homeView: View? = null
            var parentToRelayout: ViewGroup? = null

            for (view in views) {
                val kind = refreshClassificationIfNeeded(view)
                val tabId = view.getTag(HookAnchors.KEY_TAB_ID) as? String
                if (kind == BottomTabKind.HOME) {
                    homeView = view
                }
                val wasHiddenByModule = view.getTag(HookAnchors.KEY_HIDDEN_BY_MODULE) == true

                if (kind == BottomTabKind.HOME || kind == BottomTabKind.PROFILE || kind == BottomTabKind.OTHER) {
                    if (wasHiddenByModule) {
                        view.setTag(HookAnchors.KEY_HIDDEN_BY_MODULE, null)
                        if (view.visibility != View.VISIBLE) {
                            view.visibility = View.VISIBLE
                            anyChanged = true
                        }
                        if (!view.isClickable) view.isClickable = true
                        if (!view.isEnabled) view.isEnabled = true
                        if (parentToRelayout == null) parentToRelayout = view.parent as? ViewGroup
                    }
                    continue
                }

                val shouldHide = DouyinBottomBarMatcher.shouldHideTab(kind, config)
                if (shouldHide) {
                    val isCurrentByTag = (!tabId.isNullOrBlank() && currentBottomTabTag.equals(tabId, ignoreCase = true)) ||
                        DouyinBottomBarMatcher.classifyTab(tabId = currentBottomTabTag, tabType = currentBottomTabTag) == kind
                    if (view.isSelected || isCurrentByTag) {
                        hidingCurrentTab = true
                    }
                    if (view.visibility != View.GONE) {
                        view.setTag(HookAnchors.KEY_HIDDEN_BY_MODULE, true)
                        view.visibility = View.GONE
                        anyChanged = true
                    }
                    if (view.getTag(HookAnchors.KEY_HIDDEN_BY_MODULE) == true) {
                        if (view.isClickable) view.isClickable = false
                        if (view.isEnabled) view.isEnabled = false
                    }
                    if (parentToRelayout == null) parentToRelayout = view.parent as? ViewGroup
                } else if (wasHiddenByModule) {
                    view.setTag(HookAnchors.KEY_HIDDEN_BY_MODULE, null)
                    if (view.visibility != View.VISIBLE) {
                        view.visibility = View.VISIBLE
                        anyChanged = true
                    }
                    if (!view.isClickable) view.isClickable = true
                    if (!view.isEnabled) view.isEnabled = true
                    if (parentToRelayout == null) parentToRelayout = view.parent as? ViewGroup
                }
            }

            if (anyChanged) {
                try { parentToRelayout?.requestLayout() } catch (_: Throwable) {}
                if (config.diagnosticEnabled) {
                    XLog.d("底栏精简已刷新 friends=${config.hideFriendsTab} mall=${config.hideMallTab} pub=${config.hidePublishButton} msg=${config.hideMessagesTab}")
                }
            }

            if (hidingCurrentTab && !switchingToHomeScheduled) {
                switchingToHomeScheduled = true
                val targetHome = homeView
                val host = cachedTabHostRef?.get()
                val poster: View? = targetHome ?: host ?: parentToRelayout
                poster?.post {
                    try {
                        switchBackToHome(targetHome, host)
                    } finally {
                        switchingToHomeScheduled = false
                    }
                } ?: run {
                    switchingToHomeScheduled = false
                }
            }
        } catch (t: Throwable) {
            XLog.e("应用抖音底栏精简规则异常（已忽略）", t)
        } finally {
            isApplying = false
        }
    }

    private fun switchBackToHome(homeView: View?, tabHost: ViewGroup?) {
        var switched = false
        if (homeView != null && homeView.isAttachedToWindow && homeView.visibility == View.VISIBLE) {
            try {
                switched = homeView.performClick()
            } catch (_: Throwable) {}
        }
        if (!switched && tabHost is TabHost) {
            for (candidate in listOf(DouyinBottomBarMatcher.TAG_HOME, DouyinBottomBarMatcher.ID_HOME)) {
                try {
                    tabHost.setCurrentTabByTag(candidate)
                    val cur = readCurrentTabTag(tabHost)
                    if (DouyinBottomBarMatcher.classifyTab(tabId = cur, tabType = cur) == BottomTabKind.HOME) {
                        switched = true
                        break
                    }
                } catch (_: Throwable) {}
            }
        }
        if (switched) {
            XLog.i("隐藏了当前所在底部标签，已自动切回抖音首页")
        }
    }

    private fun discoverBottomTabsInActivity(activity: Activity) {
        val decor = try { activity.window?.decorView as? ViewGroup } catch (_: Throwable) { null } ?: return
        val container = findFirstViewByClassName(decor, HookAnchors.BOTTOM_TAB_CONTAINER_CLASS, 0) as? ViewGroup
        if (container != null) {
            cachedBottomContainerRef = WeakReference(container)
            scanContainerForTabs(container)
            return
        }
        scanForBottomTabViews(decor, 0)
    }

    private fun scanContainerForTabs(container: ViewGroup) {
        scanForBottomTabViews(container, 0)
    }

    private fun scanForBottomTabViews(node: View, depth: Int) {
        if (depth > 18) return
        val clsName = node.javaClass.name
        if (clsName == HookAnchors.BOTTOM_TAB_VIEW_CLASS || clsName.endsWith(".BottomTab")) {
            registerBottomTabView(node, null)
            return
        }
        if (node is ViewGroup) {
            for (i in 0 until node.childCount) {
                val c = try { node.getChildAt(i) } catch (_: Throwable) { null } ?: continue
                scanForBottomTabViews(c, depth + 1)
            }
        }
    }

    private fun resolveTabHost(activity: Activity): ViewGroup? {
        cachedTabHostRef?.get()?.takeIf { it.isAttachedToWindow }?.let { return it }
        val decor = try { activity.window?.decorView as? ViewGroup } catch (_: Throwable) { null } ?: return null
        val found = findFirstTabHost(decor, 0) ?: return null
        cachedTabHostRef = WeakReference(found)
        return found
    }

    private fun findFirstTabHost(v: View, depth: Int): ViewGroup? {
        if (depth > 22) return null
        if (v is TabHost && v.javaClass.name.contains("FragmentTabHost")) return v
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                val c = try { v.getChildAt(i) } catch (_: Throwable) { null } ?: continue
                findFirstTabHost(c, depth + 1)?.let { return it }
            }
        }
        return null
    }

    private fun findFirstViewByClassName(v: View, targetName: String, depth: Int): View? {
        if (depth > 22) return null
        if (v.javaClass.name == targetName) return v
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                val c = try { v.getChildAt(i) } catch (_: Throwable) { null } ?: continue
                findFirstViewByClassName(c, targetName, depth + 1)?.let { return it }
            }
        }
        return null
    }

    private fun readCurrentTabTag(host: ViewGroup): String? = try {
        (host as? TabHost)?.currentTabTag?.takeIf { it.isNotBlank() }
    } catch (_: Throwable) {
        null
    }

    private fun readStringMethod(target: Any, methodName: String): String? = try {
        (XposedHelpers.callMethod(target, methodName) as? String)?.takeIf { it.isNotBlank() }
    } catch (_: Throwable) {
        null
    }

    private fun readTabTitleText(view: View): String? = try {
        val tv = XposedHelpers.callMethod(view, "getTabTitle") as? TextView
        tv?.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
    } catch (_: Throwable) {
        null
    }

    private fun extractVisibleLabel(v: View, depth: Int = 0): String? {
        if (depth > 5) return null
        if (v is TextView) {
            val txt = v.text?.toString()?.trim()
            if (!txt.isNullOrEmpty() && txt.length <= 12 && !txt.all { it.isDigit() || it == '+' }) {
                return txt
            }
        }
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                val c = try { v.getChildAt(i) } catch (_: Throwable) { null } ?: continue
                extractVisibleLabel(c, depth + 1)?.let { return it }
            }
        }
        return null
    }

    private fun snapshotTrackedTabs(): List<View> = try {
        synchronized(lock) { trackedTabs.toList() }
    } catch (_: Throwable) {
        emptyList()
    }
}
