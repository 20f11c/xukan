package com.xukan.capture

import android.content.Context
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 节点树快照与落盘。
 *
 * 输出格式：JSONL（一行一个快照），方便 `grep` / `jq` / 直接读。
 * 位置：`Download/DSH-Go/capture/nodes-YYYY-MM-DD.jsonl`（公共下载目录）。
 * 这个目录不需要「所有文件访问」权限，ADB 和本机 shell 都能读。
 */
object Capture {

    /** 一次快照的结果：id 用来和标注文件关联，nodes 是抓到多少节点。 */
    data class Snapshot(val id: String, val nodes: Int)

    /** 同一毫秒内多次抓取时用来区分 id。 */
    private var seq = 0

    private fun dayName(prefix: String): String {
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        return "$prefix-$day.jsonl"
    }

    fun nodesFile(): String = dayName("nodes")

    /**
     * 一个节点精简后的字段。层级用 depth 表示，不用嵌套 —— 扁平更好 grep。
     *
     * 完全空白的节点只保留「可点 / 可滚」的，因为要的是结构信息；
     * 纯装饰节点会占据大量行数却没有分析价值。
     */
    private fun nodeToJson(node: AccessibilityNodeInfo, depth: Int): JSONObject? {
        val rect = Rect()
        node.getBoundsInScreen(rect)
        val text = node.text?.toString().orEmpty()
        val desc = node.contentDescription?.toString().orEmpty()
        if (text.isBlank() && desc.isBlank() && !node.isClickable && !node.isScrollable) return null

        return JSONObject().apply {
            put("d", depth)
            put("cls", node.className?.toString()?.substringAfterLast('.') ?: "")
            if (node.viewIdResourceName != null) put("id", node.viewIdResourceName)
            if (text.isNotBlank()) put("t", text)
            if (desc.isNotBlank()) put("cd", desc)
            put("b", JSONArray(listOf(rect.left, rect.top, rect.right, rect.bottom)))
            if (node.isClickable) put("c", true)
            if (node.isScrollable) put("s", true)
            if (node.isEditable) put("e", true)
            if (!node.isEnabled) put("dis", true)
        }
    }

    private fun walk(node: AccessibilityNodeInfo, depth: Int, out: MutableList<JSONObject>) {
        nodeToJson(node, depth)?.let { out.add(it) }
        for (i in 0 until node.childCount) {
            val child = try { node.getChild(i) } catch (_: Throwable) { null } ?: continue
            try {
                walk(child, depth + 1, out)
            } finally {
                @Suppress("DEPRECATION")
                runCatching { child.recycle() }
            }
        }
    }

    /**
     * 抓一次快照并落盘。
     *
     * @return 快照信息；null 表示没有任何可用内容（不写文件）
     */
    fun snapshot(
        ctx: Context,
        roots: List<AccessibilityNodeInfo>,
        fgPkg: String,
        frameW: Int,
        frameH: Int,
        note: String = "",
    ): Snapshot? {
        val nodes = ArrayList<JSONObject>(256)
        for (root in roots) {
            walk(root, 0, nodes)
        }
        if (nodes.isEmpty()) return null

        val now = System.currentTimeMillis()
        // 唯一 id：标注文件靠它关联到具体快照
        val id = "s" + now.toString(36) + "-" + (seq++)
        val obj = JSONObject().apply {
            put("id", id)
            put("ts", now)
            put("pkg", fgPkg)
            put("w", frameW)
            put("h", frameH)
            put("n", nodes.size)
            if (note.isNotBlank()) put("note", note)
            put("nodes", JSONArray(nodes))
        }
        Jsonl.append(ctx, nodesFile(), obj.toString() + "\n")
        return Snapshot(id, nodes.size)
    }

    /**
     * 空树也写一条。
     *
     * 为什么：在直播间这类页面，节点树可能真的读不出来。这时候如果什么都不写，
     * 用户那一下标注就白点了，而且我们事后无法知道「哪一屏读不到」。
     * 写一条 n=0 的快照，等于把这次失败变成可分析的数据。
     */
    fun emptySnapshot(ctx: Context, fgPkg: String, frameW: Int, frameH: Int, note: String): Snapshot {
        val now = System.currentTimeMillis()
        val id = "e" + now.toString(36) + "-" + (seq++)
        val obj = JSONObject().apply {
            put("id", id)
            put("ts", now)
            put("pkg", fgPkg)
            put("w", frameW)
            put("h", frameH)
            put("n", 0)
            put("empty", true)
            if (note.isNotBlank()) put("note", note)
            put("nodes", JSONArray())
        }
        Jsonl.append(ctx, nodesFile(), obj.toString() + "\n")
        return Snapshot(id, 0)
    }

    /** 当天快照数（行数）与字节数。 */
    fun stats(ctx: Context): Pair<Int, Long> = runCatching {
        Jsonl.countLines(ctx, nodesFile()) to Jsonl.sizeOf(ctx, nodesFile())
    }.getOrDefault(0 to 0L)

    fun clear(ctx: Context) {
        Jsonl.deleteAll(ctx, nodesFile())
    }
}
