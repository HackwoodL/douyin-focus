package io.github.hackwoodl.douyinfocus.hook

import android.view.View
import android.view.ViewGroup
import android.view.ViewStub
import android.widget.TextView
import io.github.hackwoodl.douyinfocus.XLog
import io.github.hackwoodl.douyinfocus.core.logic.FeedMatcher

/**
 * 诊断辅助：仅在完整诊断日志（VERBOSE）模式且日志条数未达上限时输出。
 * - 非信息流容器仅输出 1 行紧凑摘要，避免嵌套容器重复 dump 同一视图树；
 * - 信息流 Fragment 最多输出 20 个关键节点（跳过已隐藏 ViewStub），逐行受 XLog 配额严格计数，
 *   确保 logMaxEntries 真实约束 logcat 与 LSPosed 日志总行数。
 */
object DiagnosticCollector {

    private const val MAX_DUMP_DEPTH = 10
    private const val MAX_NODES_PER_FEED = 20

    fun maybeDump(root: ViewGroup, fragName: String, phase: String, matchResult: FeedMatcher.MatchResult) {
        if (!HostBridgeClient.config.diagnosticEnabled || !XLog.isVerboseAvailable()) return
        try {
            val gen = XLog.policyGeneration()
            if (root.getTag(HookAnchors.KEY_DUMPED) == gen) return
            root.setTag(HookAnchors.KEY_DUMPED, gen)

            XLog.d("DIAG[$phase] frag=$fragName match=$matchResult root=${root.javaClass.simpleName} bounds=${boundsOf(root)}")
            if (matchResult !is FeedMatcher.MatchResult.Feed) return

            val lines = ArrayList<String>(MAX_NODES_PER_FEED)
            collectTree(root, 0, lines)
            for (line in lines) {
                if (!XLog.isVerboseAvailable()) break
                XLog.d(line)
            }
        } catch (_: Throwable) {}
    }

    private fun collectTree(v: View, depth: Int, out: MutableList<String>) {
        if (depth > MAX_DUMP_DEPTH || out.size >= MAX_NODES_PER_FEED) return
        if (v is ViewStub && v.visibility == View.GONE) return
        try {
            val sb = StringBuilder()
            sb.append("  ".repeat(depth)).append(v.javaClass.simpleName)
            idNameOf(v)?.let { sb.append(" id=").append(it) }
            sb.append(" ").append(boundsOf(v)).append(" vis=").append(visName(v.visibility))
            if (v is TextView) {
                val s = v.text?.toString()?.replace('\n', ' ')?.trim()
                if (!s.isNullOrEmpty()) sb.append(" text=\"").append(s.take(40)).append("\"")
            }
            v.contentDescription?.toString()?.replace('\n', ' ')?.let {
                if (it.isNotEmpty()) sb.append(" desc=\"").append(it.take(40)).append("\"")
            }
            out.add(sb.toString())
        } catch (_: Throwable) {}
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                if (out.size >= MAX_NODES_PER_FEED) return
                val c = try { v.getChildAt(i) } catch (_: Throwable) { null } ?: continue
                collectTree(c, depth + 1, out)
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
