package io.github.hackwoodl.douyinfocus.hook

import android.media.AudioTrack
import android.os.SystemClock
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import io.github.hackwoodl.douyinfocus.XLog
import io.github.hackwoodl.douyinfocus.core.logic.DouyinFocusPolicy
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap

/**
 * 字节系三层本地静音与自动续播引擎（基于抖音 41.3.0 实机 DEX 验证）：
 * 1. com.ss.ttm.player.TTPlayer Native JNI 层（_prepare / _start / _setVolume / _setIntValue(key=12) / _release / _close）：
 *    覆盖短视频与直播间，并在 OpenSL ES / AAudio 原生输出前预静音，杜绝冷启动首帧漏音；
 * 2. com.ss.ttvideoengine.TTVideoEngine Java 层 + PausedEngineTracker：
 *    仅暂停真正请求播放的实例，避免周期性 pause 抖动，并在「刷一会儿」或放行关注时精准续播；
 * 3. android.media.AudioTrack 兜底静音。
 */
class AudioSilencer {

    @Volatile var muteAll: Boolean = false
        private set

    private val handleLock = Any()
    private val engineLock = Any()
    private val activeTtHandles = HashSet<Long>()
    private val savedAudioVolumes = HashMap<Long, Float>()
    private val engines = Collections.newSetFromMap(WeakHashMap<Any, Boolean>())
    private val pausedTracker = DouyinFocusPolicy.PausedEngineTracker()
    private val silencerCallingPause = ThreadLocal<Boolean>()
    private val audioTracks = Collections.newSetFromMap(WeakHashMap<AudioTrack, Boolean>())

    @Volatile private var ttSetIntValueMethod: Method? = null
    @Volatile private var ttSetVolumeMethod: Method? = null
    @Volatile private var ttSetAudioVolumeMethod: Method? = null
    @Volatile private var engineSetVolumeMethod: Method? = null
    @Volatile private var lastEnforceMono = 0L
    @Volatile private var muteLogged = false

    fun install(classLoader: ClassLoader) {
        installTtPlayerNativeHooks(classLoader)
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
        if (muted) {
            muteAllTracked(pauseUnpausedEngines = stateChanged)
        } else {
            unmuteAllTracked()
        }
    }

    /**
     * 恢复最近一个被本静音器暂停的活跃视频引擎。
     * 仅在用户主动「刷一会儿」、切入放行的关注页、或关闭总开关时调用，绝不在切消息/我时误触预加载视频。
     */
    fun resumePausedEngines() {
        if (muteAll) return
        val candidates = synchronized(engineLock) {
            pausedTracker.drainEnginesToResume()
        }
        for (engine in candidates) {
            val released = try {
                XposedHelpers.callMethod(engine, "isReleased") as? Boolean == true
            } catch (_: Throwable) {
                false
            }
            if (released) continue
            unsilenceEngine(engine)
            var resumed = false
            try {
                XposedHelpers.callMethod(engine, "play")
                resumed = true
            } catch (_: Throwable) {}
            if (!resumed) {
                try {
                    XposedHelpers.callMethod(engine, "start")
                    resumed = true
                } catch (_: Throwable) {}
            }
            if (resumed) break
        }
    }

    private fun installTtPlayerNativeHooks(classLoader: ClassLoader) {
        val clazz = XposedHelpers.findClassIfExists(HookAnchors.TT_PLAYER_CLASS, classLoader)
        if (clazz == null) {
            XLog.d("未找到 TTPlayer 类（将由 TTVideoEngine 与 AudioTrack 兜底）")
            return
        }
        try {
            ttSetIntValueMethod = clazz.declaredMethods.firstOrNull {
                it.name == "_setIntValue" &&
                    it.parameterTypes.contentEquals(
                        arrayOf(Long::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                    )
            }?.apply { isAccessible = true }

            ttSetVolumeMethod = clazz.declaredMethods.firstOrNull {
                it.name == "_setVolume" &&
                    it.parameterTypes.contentEquals(
                        arrayOf(Long::class.javaPrimitiveType, Float::class.javaPrimitiveType, Float::class.javaPrimitiveType)
                    )
            }?.apply { isAccessible = true }

            ttSetAudioVolumeMethod = clazz.declaredMethods.firstOrNull {
                it.name == "_setAudioVolume" &&
                    it.parameterTypes.contentEquals(
                        arrayOf(Long::class.javaPrimitiveType, Float::class.javaPrimitiveType)
                    )
            }?.apply { isAccessible = true }

            // 在 _prepare / _start 首帧播放前预静音，杜绝冷启动漏音
            for (mName in listOf("_prepare", "_start")) {
                try {
                    XposedBridge.hookAllMethods(clazz, mName, object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            val handle = (param.args?.firstOrNull() as? Long) ?: return
                            if (handle == 0L) return
                            synchronized(handleLock) {
                                activeTtHandles.add(handle)
                                if (muteAll) {
                                    applyNativeMuteLocked(handle, true)
                                }
                            }
                        }

                        override fun afterHookedMethod(param: MethodHookParam) {
                            if (!muteAll) return
                            val handle = (param.args?.firstOrNull() as? Long) ?: return
                            if (handle == 0L) return
                            synchronized(handleLock) {
                                if (handle in activeTtHandles && muteAll) {
                                    applyNativeMuteLocked(handle, true)
                                }
                            }
                        }
                    })
                } catch (_: Throwable) {}
            }

            // 在原生层释放 C++ 指针前移除句柄，防止 use-after-free
            for (closeName in listOf("_release", "_close", "_prevClose")) {
                try {
                    XposedBridge.hookAllMethods(clazz, closeName, object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            val handle = (param.args?.firstOrNull() as? Long) ?: return
                            synchronized(handleLock) {
                                activeTtHandles.remove(handle)
                                savedAudioVolumes.remove(handle)
                            }
                        }
                    })
                } catch (_: Throwable) {}
            }

            try {
                XposedBridge.hookAllMethods(clazz, "_setIntValue", object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!muteAll) return
                        val args = param.args ?: return
                        if (args.size >= 3 && args[1] == HookAnchors.TT_PLAYER_OPTION_IS_MUTE && args[2] == 0) {
                            args[2] = 1
                        }
                    }
                })
            } catch (_: Throwable) {}

            try {
                XposedBridge.hookAllMethods(clazz, "_setIntValueArray", object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!muteAll) return
                        val args = param.args ?: return
                        if (args.size >= 3) {
                            val keys = args[1] as? IntArray ?: return
                            val values = args[2] as? IntArray ?: return
                            val count = minOf(keys.size, values.size)
                            for (i in 0 until count) {
                                if (keys[i] == HookAnchors.TT_PLAYER_OPTION_IS_MUTE && values[i] == 0) {
                                    values[i] = 1
                                }
                            }
                        }
                    }
                })
            } catch (_: Throwable) {}

            try {
                XposedBridge.hookAllMethods(clazz, "_setVolume", object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!muteAll) return
                        val args = param.args ?: return
                        for (i in 1 until args.size) {
                            if (args[i] is Float) args[i] = 0f
                        }
                    }
                })
            } catch (_: Throwable) {}

            if (ttSetAudioVolumeMethod != null) {
                try {
                    XposedBridge.hookAllMethods(clazz, "_setAudioVolume", object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            if (!muteAll) return
                            val args = param.args ?: return
                            if (args.size >= 2) {
                                val handle = args[0] as? Long ?: 0L
                                val vol = args[1] as? Float ?: return
                                if (handle != 0L && vol > 0f) {
                                    synchronized(handleLock) { savedAudioVolumes[handle] = vol }
                                }
                                args[1] = 0f
                            }
                        }
                    })
                } catch (_: Throwable) {}
            }

            XLog.i("已挂 TTPlayer Native JNI 静音钩子（短视频 + 直播零冷启动漏音）")
        } catch (t: Throwable) {
            XLog.e("挂载 TTPlayer Native Hook 失败（已降级至上层兜底）", t)
        }
    }

    private fun installPlayerHooks(classLoader: ClassLoader) {
        for (clazzName in HookAnchors.PLAYER_ENGINE_CLASSES) {
            val clazz = XposedHelpers.findClassIfExists(clazzName, classLoader)
            if (clazz == null) {
                XLog.d("未找到播放器类: $clazzName（跳过）")
                continue
            }

            val volMethod = clazz.declaredMethods.firstOrNull { m ->
                !Modifier.isStatic(m.modifiers) &&
                    m.returnType == Void.TYPE &&
                    m.parameterTypes.contentEquals(arrayOf(Float::class.javaPrimitiveType, Float::class.javaPrimitiveType))
            }?.apply { isAccessible = true }
            if (engineSetVolumeMethod == null) {
                engineSetVolumeMethod = volMethod
            }

            try {
                XposedBridge.hookAllConstructors(clazz, object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val e = param.thisObject ?: return
                        registerEngine(e)
                        if (muteAll) silenceEngine(e, pause = false)
                    }
                })
            } catch (_: Throwable) {}

            for (m in HookAnchors.PLAYER_CAPTURE_METHODS) {
                val isPlaybackStart = m in HookAnchors.PLAYER_PLAYBACK_START_METHODS
                try {
                    XposedBridge.hookAllMethods(clazz, m, object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            val e = param.thisObject ?: return
                            synchronized(engineLock) {
                                engines.add(e)
                                if (isPlaybackStart) {
                                    pausedTracker.onPlaybackRequested(e)
                                }
                            }
                            if (muteAll) silenceEngine(e, pause = false)
                        }

                        override fun afterHookedMethod(param: MethodHookParam) {
                            val e = param.thisObject ?: return
                            if (muteAll) silenceEngine(e, pause = isPlaybackStart)
                        }
                    })
                } catch (_: Throwable) {}
            }

            try {
                XposedBridge.hookAllMethods(clazz, "pause", object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (silencerCallingPause.get() == true) return
                        val e = param.thisObject ?: return
                        synchronized(engineLock) {
                            pausedTracker.onHostPausedOrStopped(e)
                        }
                    }
                })
            } catch (_: Throwable) {}

            for (stopMethod in HookAnchors.PLAYER_STOP_METHODS) {
                try {
                    XposedBridge.hookAllMethods(clazz, stopMethod, object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            val e = param.thisObject ?: return
                            synchronized(engineLock) {
                                pausedTracker.onHostPausedOrStopped(e)
                            }
                        }
                    })
                } catch (_: Throwable) {}
            }

            for (relMethod in HookAnchors.PLAYER_RELEASE_METHODS) {
                try {
                    XposedBridge.hookAllMethods(clazz, relMethod, object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            val e = param.thisObject ?: return
                            synchronized(engineLock) {
                                engines.remove(e)
                                pausedTracker.onReleased(e)
                            }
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
        try {
            XposedBridge.hookAllConstructors(AudioTrack::class.java, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val t = param.thisObject as? AudioTrack ?: return
                    registerAudioTrack(t)
                    if (muteAll) silenceAudioTrack(t)
                }
            })
        } catch (_: Throwable) {}

        try {
            XposedBridge.hookAllMethods(AudioTrack::class.java, "play", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val t = param.thisObject as? AudioTrack ?: return
                    registerAudioTrack(t)
                    if (muteAll) silenceAudioTrack(t)
                }

                override fun afterHookedMethod(param: MethodHookParam) {
                    val t = param.thisObject as? AudioTrack ?: return
                    if (muteAll) silenceAudioTrack(t)
                }
            })
        } catch (_: Throwable) {}

        for (m in listOf("setVolume", "setStereoVolume")) {
            try {
                XposedBridge.hookAllMethods(AudioTrack::class.java, m, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!muteAll) return
                        val a = param.args ?: return
                        for (i in a.indices) if (a[i] is Float) a[i] = 0f
                    }
                })
            } catch (_: Throwable) {}
        }

        XLog.i("已挂 AudioTrack Hook（终极兜底静音）")
    }

    private fun registerEngine(engine: Any) {
        try { synchronized(engineLock) { engines.add(engine) } } catch (_: Throwable) {}
    }

    private fun registerAudioTrack(track: AudioTrack) {
        try { synchronized(audioTracks) { audioTracks.add(track) } } catch (_: Throwable) {}
    }

    private fun muteAllTracked(pauseUnpausedEngines: Boolean) {
        synchronized(handleLock) {
            for (h in activeTtHandles) {
                applyNativeMuteLocked(h, true)
            }
        }
        val el = try { synchronized(engineLock) { engines.toList() } } catch (_: Throwable) { emptyList() }
        for (e in el) {
            val needPause = synchronized(engineLock) {
                if (pauseUnpausedEngines) {
                    !pausedTracker.isAlreadyPausedBySilencer(e)
                } else {
                    pausedTracker.shouldSilencerPause(e)
                }
            }
            silenceEngine(e, pause = needPause)
        }
        val al = try { synchronized(audioTracks) { audioTracks.toList() } } catch (_: Throwable) { emptyList() }
        for (t in al) silenceAudioTrack(t)
    }

    private fun unmuteAllTracked() {
        synchronized(handleLock) {
            for (h in activeTtHandles) {
                applyNativeMuteLocked(h, false)
            }
        }
        val el = try { synchronized(engineLock) { engines.toList() } } catch (_: Throwable) { emptyList() }
        for (e in el) unsilenceEngine(e)
        val al = try { synchronized(audioTracks) { audioTracks.toList() } } catch (_: Throwable) { emptyList() }
        for (t in al) restoreAudioTrack(t)
    }

    private fun applyNativeMuteLocked(handle: Long, mute: Boolean) {
        if (handle == 0L) return
        try {
            ttSetIntValueMethod?.invoke(null, handle, HookAnchors.TT_PLAYER_OPTION_IS_MUTE, if (mute) 1 else 0)
        } catch (_: Throwable) {}
        try {
            val vol = if (mute) 0f else 1f
            ttSetVolumeMethod?.invoke(null, handle, vol, vol)
        } catch (_: Throwable) {}
        if (!mute) {
            val savedVol = savedAudioVolumes.remove(handle)
            if (savedVol != null && savedVol > 0f) {
                try {
                    ttSetAudioVolumeMethod?.invoke(null, handle, savedVol)
                } catch (_: Throwable) {}
            }
        }
    }

    private fun silenceEngine(engine: Any, pause: Boolean) {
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
        try {
            engineSetVolumeMethod?.invoke(engine, 0f, 0f)
            if (!muted) {
                muted = true
                via = "setVolume2"
            }
        } catch (_: Throwable) {}
        if (pause) {
            val prev = silencerCallingPause.get() == true
            silencerCallingPause.set(true)
            var pausedOk = false
            try {
                XposedHelpers.callMethod(engine, "pause")
                pausedOk = true
            } catch (_: Throwable) {
            } finally {
                if (prev) {
                    silencerCallingPause.set(true)
                } else {
                    silencerCallingPause.remove()
                }
            }
            if (pausedOk) {
                synchronized(engineLock) {
                    pausedTracker.onSilencerPaused(engine)
                }
            }
        }
        if (HostBridgeClient.config.diagnosticEnabled && muted && !muteLogged) {
            muteLogged = true
            XLog.d("已静音 via=$via cls=${engine.javaClass.simpleName}")
        }
    }

    private fun unsilenceEngine(engine: Any) {
        for (m in HookAnchors.PLAYER_MUTE_METHODS) {
            try { XposedHelpers.callMethod(engine, m, false); break } catch (_: Throwable) {}
        }
        try { engineSetVolumeMethod?.invoke(engine, 1f, 1f) } catch (_: Throwable) {}
    }

    private fun silenceAudioTrack(track: AudioTrack) {
        applyTrackVolume(track, 0f)
    }

    private fun restoreAudioTrack(track: AudioTrack) {
        applyTrackVolume(track, 1f)
    }

    private fun applyTrackVolume(track: AudioTrack, vol: Float) {
        try {
            if (track.state != AudioTrack.STATE_UNINITIALIZED) {
                var ok = false
                try {
                    XposedHelpers.callMethod(track, "setVolume", vol)
                    ok = true
                } catch (_: Throwable) {}
                if (!ok) {
                    try { XposedHelpers.callMethod(track, "setStereoVolume", vol, vol) } catch (_: Throwable) {}
                }
            }
        } catch (_: Throwable) {}
    }

    companion object {
        private const val ENFORCE_THROTTLE_MS = 500L
    }
}
