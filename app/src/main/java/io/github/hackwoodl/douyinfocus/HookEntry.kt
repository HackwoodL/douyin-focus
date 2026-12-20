package io.github.hackwoodl.douyinfocus

import android.os.Process
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.callbacks.XC_LoadPackage
import io.github.hackwoodl.douyinfocus.core.model.ModuleConfig
import io.github.hackwoodl.douyinfocus.hook.AudioSilencer
import io.github.hackwoodl.douyinfocus.hook.DouyinBottomBarGuard
import io.github.hackwoodl.douyinfocus.hook.FeedGuard
import io.github.hackwoodl.douyinfocus.hook.HostBridgeClient
import java.util.concurrent.atomic.AtomicBoolean

/**
 * LSPosed / Xposed 模块主入口（经典 API 82，兼容 LSPosed v1.9 ~ v2.x 与 Android 8.1 ~ 17）。
 * - 构造函数与字段严格惰性初始化，杜绝早于主 Looper 创建时的 <init> 异常；
 * - 进程级 AtomicBoolean 幂等守卫，彻底修复多类加载器触发二次 handleLoadPackage 导致的重复 Hook；
 * - 统一协调配置热同步：仅由 FeedGuard 刷新 HostBridgeClient，再分发至 DouyinBottomBarGuard。
 */
class HookEntry : IXposedHookLoadPackage {

    private val audioSilencer by lazy { AudioSilencer() }
    private val bottomBarGuard by lazy { DouyinBottomBarGuard() }
    private val feedGuard by lazy { FeedGuard(audioSilencer, bottomBarGuard) }

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        if (lpparam.packageName != ModuleConfig.TARGET_PACKAGE) return
        // 只注入抖音主进程，避免推送/辅助子进程无谓挂载
        if (lpparam.processName != ModuleConfig.TARGET_PACKAGE) return
        if (!INSTALLED.compareAndSet(false, true)) {
            XLog.d("检测到同进程重复 handleLoadPackage，已幂等跳过 pid=${Process.myPid()}")
            return
        }

        try {
            // 优先通过 LSPosed XSharedPreferences 预加载配置并立即应用日志策略（零 IPC、零自启动）
            HostBridgeClient.preloadConfig()
            XLog.i("DouyinFocus v${BuildConfig.VERSION_NAME} 注入抖音主进程 pid=${Process.myPid()}")
            bottomBarGuard.onTabSelectionChanged = { tabTag ->
                feedGuard.onBottomTabChanged(tabTag)
            }
            bottomBarGuard.install(lpparam.classLoader)
            feedGuard.install(lpparam.classLoader)
            audioSilencer.install(lpparam.classLoader)
        } catch (t: Throwable) {
            XLog.e("安装 Hook 失败（已隔离，不影响抖音运行）", t)
        }
    }

    companion object {
        private val INSTALLED = AtomicBoolean(false)
    }
}
