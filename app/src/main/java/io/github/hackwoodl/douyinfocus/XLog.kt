package io.github.hackwoodl.douyinfocus

import android.util.Log
import de.robv.android.xposed.XposedBridge
import io.github.hackwoodl.douyinfocus.core.model.ModuleConfig

/**
 * 轻量日志工具：同时写入 logcat 与 LSPosed 日志，绝不写外存、绝不联网。
 */
object XLog {

    fun i(msg: String) {
        try {
            Log.i(ModuleConfig.LOG_TAG, msg)
        } catch (_: Throwable) {}
        try {
            XposedBridge.log("[${ModuleConfig.LOG_TAG}] $msg")
        } catch (_: Throwable) {}
    }

    fun d(msg: String) {
        try {
            Log.d(ModuleConfig.LOG_TAG, msg)
        } catch (_: Throwable) {}
        try {
            XposedBridge.log("[${ModuleConfig.LOG_TAG}] $msg")
        } catch (_: Throwable) {}
    }

    fun e(msg: String, t: Throwable? = null) {
        try {
            Log.e(ModuleConfig.LOG_TAG, msg, t)
        } catch (_: Throwable) {}
        try {
            XposedBridge.log("[${ModuleConfig.LOG_TAG}][E] $msg")
            if (t != null) XposedBridge.log(t)
        } catch (_: Throwable) {}
    }
}
