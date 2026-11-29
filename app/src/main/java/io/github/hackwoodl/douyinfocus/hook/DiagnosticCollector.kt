package io.github.hackwoodl.douyinfocus.hook

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import io.github.hackwoodl.douyinfocus.XLog
import io.github.hackwoodl.douyinfocus.core.logic.FeedMatcher

/**
 * 诊断辅助：仅在诊断开关打开时对每个 Fragment 根视图 dump 一次结构，避免刷屏与卡顿。
 */
object DiagnosticCollector {

    fun maybeDump(root: ViewGroup, fragName: String, phase: String, matchResult: FeedMatcher.MatchResult) {
        if (!HostBridgeClient.config.diagnosticEnabled) return
        try {
            if (root.getTag(HookAnchors.KEY_DUMPED) != null) return
            root.setTag(HookAnchors.KEY_DUMPED, true)
            XLog.d("=== DUMP[$phase] frag=$fragName match=$matchResult ===")
            dumpTree(root, 0)
        } catch (_: Throwable) {}
    }

    private fun dumpTree(v: View, depth: Int) {
        if (depth > 20) return
        try {
            val sb = StringBuilder()
            sb.append("  ".repeat(depth)).append(v.javaClass.simpleName)
            idNameOf(v)?.let { sb.append(" id=").append(it) }
            sb.append(" ").append(boundsOf(v)).append(" vis=").append(visName(v.visibility))
            if (v is TextView) {
                val s = v.text?.toString()?.trim()
                if (!s.isNullOrEmpty()) sb.append(" text=\"").append(s.take(40)).append("\"")
            }
            v.contentDescription?.toString()?.let {
                if (it.isNotEmpty()) sb.append(" desc=\"").append(it.take(40)).append("\"")
            }
            XLog.d(sb.toString())
        } catch (_: Throwable) {}
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                val c = try { v.getChildAt(i) } catch (_: Throwable) { null } ?: continue
                dumpTree(c, depth + 1)
            }
        }
    }

    private fun idNameOf(v: View): String? = try {
        if (v.id == View.NO_ID) null else v.resources.getResourceEntryName(v.id)
    } catch (_: Throwable) { null }

    private fun visName(vis: Int): String = when (vis) {
        View.VISIBLE -> "V"
        View.INVISIBLE -> "I"
        View.GONE -> "G"
        else -> "?"
    }

    private fun boundsOf(v: View): String = try {
        val loc = IntArray(2)
        v.getLocationOnScreen(loc)
        "[${loc[0]},${loc[1]}][${loc[0] + v.width},${loc[1] + v.height}]"
    } catch (_: Throwable) { "?" }
}
