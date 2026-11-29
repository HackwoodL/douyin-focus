package io.github.hackwoodl.douyinfocus.hook

import android.os.SystemClock
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import io.github.hackwoodl.douyinfocus.XLog
import java.util.Collections
import java.util.WeakHashMap

/**
 * 三层本地静音引擎：
 * 1. TTVideoEngine 实例注册表 + 主动 setIsMute(true) & pause()；
 * 2. 拦截解除静音与设音量调用；
 * 3. android.media.AudioTrack 终极静音（覆盖直播 SDK 等任意播放器）。
 * 带有最小间隔节流，避免高频布局刷新导致过多反射调用。
 */
class AudioSilencer {

    @Volatile var muteAll: Boolean = false
        private set

    private val engines = Collections.newSetFromMap(WeakHashMap<Any, Boolean>())
    private val audioTracks = Collections.newSetFromMap(WeakHashMap<Any, Boolean>())
    @Volatile private var lastEnforceMono = 0L
    @Volatile private var muteLogged = false

    fun install(classLoader: ClassLoader) {
        installPlayerHooks(classLoader)
        installAudioTrackHooks()
    }

    fun setMuted(muted: Boolean, force: Boolean = false) {
        val stateChanged = muteAll != muted
        muteAll = muted
        val nowMono = SystemClock.elapsedRealtime()
        if (!stateChanged && !force && (nowMono - lastEnforceMono) < ENFORCE_THROTTLE_MS) {
            return
        }
        lastEnforceMono = nowMono
        if (muted) muteAllTracked() else unmuteAllTracked()
    }

    private fun installPlayerHooks(classLoader: ClassLoader) {
        for (clazzName in HookAnchors.PLAYER_ENGINE_CLASSES) {
            val clazz = XposedHelpers.findClassIfExists(clazzName, classLoader)
            if (clazz == null) {
                XLog.d("未找到播放器类: $clazzName（跳过）")
                continue
            }

            try {
                XposedBridge.hookAllConstructors(clazz, object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        registerEngine(param.thisObject)
                        if (muteAll) silenceEngine(param.thisObject)
                    }
                })
            } catch (_: Throwable) {}

            for (m in HookAnchors.PLAYER_CAPTURE_METHODS) {
                try {
                    XposedBridge.hookAllMethods(clazz, m, object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            registerEngine(param.thisObject)
                            if (muteAll) silenceEngine(param.thisObject)
                        }
                    })
                } catch (_: Throwable) {}
            }

            for (m in HookAnchors.PLAYER_MUTE_METHODS) {
                try {
                    XposedBridge.hookAllMethods(clazz, m, object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            if (!muteAll) return
                            val a = param.args
                            if (a != null && a.isNotEmpty() && a[0] is Boolean && a[0] == false) {
                                a[0] = true
                            }
                        }
                    })
                } catch (_: Throwable) {}
            }

            try {
                XposedBridge.hookAllMethods(clazz, "setVolume", object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!muteAll) return
                        val a = param.args ?: return
                        for (i in a.indices) if (a[i] is Float) a[i] = 0f
                    }
                })
            } catch (_: Throwable) {}

            XLog.i("已挂播放器 Hook: $clazzName")
        }
    }

    private fun installAudioTrackHooks() {
        val at = try {
            XposedHelpers.findClass("android.media.AudioTrack", null)
        } catch (_: Throwable) {
            null
        } ?: return

        try {
            XposedBridge.hookAllConstructors(at, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    registerAudioTrack(param.thisObject)
                    if (muteAll) silenceAudioTrack(param.thisObject)
                }
            })
        } catch (_: Throwable) {}

        try {
            XposedBridge.hookAllMethods(at, "play", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    registerAudioTrack(param.thisObject)
                    if (muteAll) silenceAudioTrack(param.thisObject)
                }
            })
        } catch (_: Throwable) {}

        for (m in listOf("setVolume", "setStereoVolume")) {
            try {
                XposedBridge.hookAllMethods(at, m, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!muteAll) return
                        val a = param.args ?: return
                        for (i in a.indices) if (a[i] is Float) a[i] = 0f
                    }
                })
            } catch (_: Throwable) {}
        }

        XLog.i("已挂 AudioTrack Hook（终极静音）")
    }

    private fun registerEngine(engine: Any?) {
        if (engine == null) return
        try { synchronized(engines) { engines.add(engine) } } catch (_: Throwable) {}
    }

    private fun registerAudioTrack(track: Any?) {
        if (track == null) return
        try { synchronized(audioTracks) { audioTracks.add(track) } } catch (_: Throwable) {}
    }

    private fun muteAllTracked() {
        val el = try { synchronized(engines) { engines.toList() } } catch (_: Throwable) { emptyList() }
        for (e in el) silenceEngine(e)
        val al = try { synchronized(audioTracks) { audioTracks.toList() } } catch (_: Throwable) { emptyList() }
        for (t in al) silenceAudioTrack(t)
    }

    private fun unmuteAllTracked() {
        val el = try { synchronized(engines) { engines.toList() } } catch (_: Throwable) { emptyList() }
        for (e in el) unsilenceEngine(e)
        val al = try { synchronized(audioTracks) { audioTracks.toList() } } catch (_: Throwable) { emptyList() }
        for (t in al) restoreAudioTrack(t)
    }

    private fun silenceEngine(engine: Any?) {
        if (engine == null) return
        var muted = false
        var via = "-"
        for (m in HookAnchors.PLAYER_MUTE_METHODS) {
            try {
                XposedHelpers.callMethod(engine, m, true)
                muted = true
                via = m
                break
            } catch (_: Throwable) {}
        }
        if (!muted) {
            try { XposedHelpers.callMethod(engine, "setVolume", 0f, 0f); muted = true; via = "setVolume2" } catch (_: Throwable) {}
        }
        if (!muted) {
            try { XposedHelpers.callMethod(engine, "setVolume", 0f); muted = true; via = "setVolume1" } catch (_: Throwable) {}
        }
        for (m in HookAnchors.PLAYER_PAUSE_METHODS) {
            try { XposedHelpers.callMethod(engine, m); break } catch (_: Throwable) {}
        }
        if (HostBridgeClient.config.diagnosticEnabled && muted && !muteLogged) {
            muteLogged = true
            XLog.d("已静音 via=$via cls=${engine.javaClass.simpleName}")
        }
    }

    private fun unsilenceEngine(engine: Any?) {
        if (engine == null) return
        for (m in HookAnchors.PLAYER_MUTE_METHODS) {
            try { XposedHelpers.callMethod(engine, m, false); break } catch (_: Throwable) {}
        }
        try { XposedHelpers.callMethod(engine, "setVolume", 1f, 1f) } catch (_: Throwable) {}
        try { XposedHelpers.callMethod(engine, "setVolume", 1f) } catch (_: Throwable) {}
    }

    private fun silenceAudioTrack(track: Any?) {
        if (track == null) return
        var ok = false
        try { XposedHelpers.callMethod(track, "setVolume", 0f); ok = true } catch (_: Throwable) {}
        if (!ok) try { XposedHelpers.callMethod(track, "setStereoVolume", 0f, 0f) } catch (_: Throwable) {}
    }

    private fun restoreAudioTrack(track: Any?) {
        if (track == null) return
        var ok = false
        try { XposedHelpers.callMethod(track, "setVolume", 1f); ok = true } catch (_: Throwable) {}
        if (!ok) try { XposedHelpers.callMethod(track, "setStereoVolume", 1f, 1f) } catch (_: Throwable) {}
    }

    companion object {
        private const val ENFORCE_THROTTLE_MS = 600L
    }
}
