package com.xukan.capture

import android.content.Context
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 节点树快照与落盘。
 *
 * 输出格式：JSONL（一行一个快照），方便 `grep` / `jq` / 直接读。
 * 位置：`/sdcard/Android/data/com.xukan.capture/files/capture/`
 * 这个目录不需要任何存储权限，ADB 和本机 shell 都能读。
 */
object Capture {

    private const val DIR = "capture"

    /** 一个节点精简后的字段。层级用 depth 表示，不用嵌套 —— 扁平更好 grep。 */
    private fun nodeToJson(node: AccessibilityNodeInfo, depth: Int): JSONObject? {
        val rect = Rect()
        node.getBoundsInScreen(rect)
        val text = node.text?.toString().orEmpty()
        val desc = node.contentDescription?.toString().orEmpty()
        // 完全空白的节点没有分析价值，只保留可点/可滚的（结构信息）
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
     * @return 写入的节点数；0 表示没有可用内容（不写文件）
     */
    fun snapshot(
        ctx: Context,
        roots: List<AccessibilityNodeInfo>,
        fgPkg: String,
        frameW: Int,
        frameH: Int,
    ): Int {
        val nodes = ArrayList<JSONObject>(256)
        for (root in roots) {
            walk(root, 0, nodes)
        }
        if (nodes.isEmpty()) return 0

        val now = System.currentTimeMillis()
        val obj = JSONObject().apply {
            put("ts", now)
            put("pkg", fgPkg)
            put("w", frameW)
            put("h", frameH)
            put("n", nodes.size)
            put("nodes", JSONArray(nodes))
        }

        return runCatching {
            val dir = File(ctx.getExternalFilesDir(null), DIR).apply { mkdirs() }
            // 按天分文件：一天一个，方便按日期取；单文件过大时也不会一次读爆
            val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now))
            File(dir, "nodes-$day.jsonl").appendText(obj.toString() + "\n")
            nodes.size
        }.getOrDefault(0)
    }

    fun dir(ctx: Context): File = File(ctx.getExternalFilesDir(null), DIR)

    /** 当天文件的行数（快照数）与字节数。 */
    fun stats(ctx: Context): Pair<Int, Long> {
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val f = File(dir(ctx), "nodes-$day.jsonl")
        if (!f.exists()) return 0 to 0L
        val lines = runCatching { f.useLines { it.count() } }.getOrDefault(0)
        return lines to f.length()
    }

    fun clear(ctx: Context) {
        runCatching { dir(ctx).listFiles()?.forEach { it.delete() } }
    }
}
