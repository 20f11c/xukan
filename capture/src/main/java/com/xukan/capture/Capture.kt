package com.xukan.capture

import android.content.ContentValues
import android.content.Context
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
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

    /** 同一毫秒内多次抓取时用来区分 id。 */
    private var seq = 0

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
     * @return 写入的快照 id；null 表示没有可用内容（不写文件）
     */
    fun snapshot(
        ctx: Context,
        roots: List<AccessibilityNodeInfo>,
        fgPkg: String,
        frameW: Int,
        frameH: Int,
    ): String? {
        val nodes = ArrayList<JSONObject>(256)
        for (root in roots) {
            walk(root, 0, nodes)
        }
        if (nodes.isEmpty()) return null

        val now = System.currentTimeMillis()
        // 唯一 id：标记文件靠它关联到具体快照
        val id = "s" + now.toString(36) + "-" + (seq++)
        val obj = JSONObject().apply {
            put("id", id)
            put("ts", now)
            put("pkg", fgPkg)
            put("w", frameW)
            put("h", frameH)
            put("n", nodes.size)
            put("nodes", JSONArray(nodes))
        }

        return runCatching {
            val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now))
            appendToPublic(ctx, "nodes-$day.jsonl", obj.toString() + "\n")
            id
        }.getOrNull()
    }

    /**
     * 写到公共下载目录 `Download/DSH-Go/capture/`。
     *
     * 为什么不用 getExternalFilesDir：那个路径在 Android/data 下，
     * 外部工具（ADB、文件管理器、proot 里的 shell）读不到，
     * 采集完还得手动复制一次。公共目录用 MediaStore 写，
     * 不需要「所有文件访问」这种重权限。
     */
    private fun appendToPublic(ctx: Context, name: String, content: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = ctx.contentResolver
            val relPath = "${Environment.DIRECTORY_DOWNLOADS}/DSH-Go/capture"
            val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
            // 先找已存在的同名文件，存在就追加
            val existing = resolver.query(
                collection,
                arrayOf(MediaStore.Downloads._ID),
                "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
                arrayOf(name, "$relPath/"),
                null,
            )?.use { if (it.moveToFirst()) it.getLong(0) else null }

            if (existing != null) {
                resolver.openOutputStream(Uri.withAppendedPath(collection, existing.toString()), "wa")
                    ?.use { it.write(content.toByteArray()) }
                return
            }
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, "application/json")
                put(MediaStore.Downloads.RELATIVE_PATH, relPath)
            }
            val uri = resolver.insert(collection, values)
                ?: throw IllegalStateException("无法创建文件")
            resolver.openOutputStream(uri)?.use { it.write(content.toByteArray()) }
        } else {
            // Android 9 及以下：直接写公共目录（需要 WRITE_EXTERNAL_STORAGE）
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "DSH-Go/capture",
            ).apply { mkdirs() }
            File(dir, name).appendText(content)
        }
    }

    /** 当天文件的行数（快照数）与字节数。 */
    fun stats(ctx: Context): Pair<Int, Long> {
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = ctx.contentResolver
                val relPath = "${Environment.DIRECTORY_DOWNLOADS}/DSH-Go/capture/"
                resolver.query(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    arrayOf(MediaStore.Downloads.SIZE),
                    "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
                    arrayOf("nodes-$day.jsonl", relPath),
                    null,
                )?.use { c ->
                    if (c.moveToFirst()) {
                        val size = c.getLong(0)
                        // 快照数按行估算：读一遍内容
                        val uri = resolver.query(
                            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                            arrayOf(MediaStore.Downloads._ID),
                            "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
                            arrayOf("nodes-$day.jsonl", relPath), null,
                        )?.use { if (it.moveToFirst()) Uri.withAppendedPath(
                            MediaStore.Downloads.EXTERNAL_CONTENT_URI, it.getLong(0).toString()) else null }
                        val lines = uri?.let {
                            resolver.openInputStream(it)?.bufferedReader()?.use { r -> r.lineSequence().count() }
                        } ?: 0
                        lines to size
                    } else 0 to 0L
                } ?: (0 to 0L)
            } else {
                val f = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "DSH-Go/capture/nodes-$day.jsonl",
                )
                if (!f.exists()) 0 to 0L
                else f.useLines { it.count() } to f.length()
            }
        }.getOrDefault(0 to 0L)
    }

    fun clear(ctx: Context) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = ctx.contentResolver
                val relPath = "${Environment.DIRECTORY_DOWNLOADS}/DSH-Go/capture/"
                resolver.delete(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    "${MediaStore.Downloads.RELATIVE_PATH}=?",
                    arrayOf(relPath),
                )
            } else {
                File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "DSH-Go/capture",
                ).listFiles()?.forEach { it.delete() }
            }
        }
    }
}
