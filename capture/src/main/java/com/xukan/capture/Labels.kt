package com.xukan.capture

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 人工标注。
 *
 * 思路：先有标注，再找特征 —— 而不是猜特征再去验证。
 * 采集器抓快照，用户逐条标「这是广告 / 不是」，标注文件按 id 关联到快照，
 * 分析时用标注数据反推「广告快照有哪些共同点」。
 *
 * 标注格式（labels-YYYY-MM-DD.jsonl，一行一条）：
 * `{"id":"s...","label":"ad"|"not_ad"|"unknown","at":1733900000000,"note":"可选"}`
 *
 * 单独存文件而不是改原快照：采集数据保持只读、可重复分析，
 * 标注错了删掉对应行即可，不影响原始数据。
 */
object Labels {

    const val AD = "ad"
    const val NOT_AD = "not_ad"
    const val UNKNOWN = "unknown"

    private fun fileName(): String {
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        return "labels-$day.jsonl"
    }

    /** 写一条标注。同一 id 重复标记时，分析侧取最后一条。 */
    fun mark(ctx: Context, snapshotId: String, label: String, note: String = "") {
        val obj = JSONObject().apply {
            put("id", snapshotId)
            put("label", label)
            put("at", System.currentTimeMillis())
            if (note.isNotBlank()) put("note", note)
        }
        write(ctx, fileName(), obj.toString() + "\n")
    }

    /** 读取当天全部标注：id → label（同 id 取最后一条）。 */
    fun load(ctx: Context): Map<String, String> {
        val text = read(ctx, fileName()) ?: return emptyMap()
        val out = HashMap<String, String>()
        text.lineSequence().forEach { line ->
            if (line.isBlank()) return@forEach
            runCatching {
                val o = JSONObject(line)
                val id = o.optString("id", "")
                val label = o.optString("label", "")
                if (id.isNotBlank() && label.isNotBlank()) out[id] = label
            }
        }
        return out
    }

    fun stats(ctx: Context): Triple<Int, Int, Int> {
        val all = load(ctx)
        val ad = all.count { it.value == AD }
        val notAd = all.count { it.value == NOT_AD }
        return Triple(ad, notAd, all.size)
    }

    fun clear(ctx: Context) {
        deleteFile(ctx, fileName())
    }

    // ---------------------------------------------------------- 文件读写

    private fun write(ctx: Context, name: String, content: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = ctx.contentResolver
            val relPath = "${Environment.DIRECTORY_DOWNLOADS}/DSH-Go/capture"
            val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
            val existing = resolver.query(
                collection,
                arrayOf(MediaStore.Downloads._ID),
                "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
                arrayOf(name, "$relPath/"),
                null,
            )?.use { if (it.moveToFirst()) it.getLong(0) else null }
            if (existing != null) {
                resolver.openOutputStream(
                    Uri.withAppendedPath(collection, existing.toString()), "wa",
                )?.use { it.write(content.toByteArray()) }
                return
            }
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, "application/json")
                put(MediaStore.Downloads.RELATIVE_PATH, relPath)
            }
            val uri = resolver.insert(collection, values) ?: return
            resolver.openOutputStream(uri)?.use { it.write(content.toByteArray()) }
        } else {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "DSH-Go/capture",
            ).apply { mkdirs() }
            File(dir, name).appendText(content)
        }
    }

    private fun read(ctx: Context, name: String): String? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = ctx.contentResolver
            val relPath = "${Environment.DIRECTORY_DOWNLOADS}/DSH-Go/capture/"
            val id = resolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Downloads._ID),
                "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
                arrayOf(name, relPath),
                null,
            )?.use { if (it.moveToFirst()) it.getLong(0) else null } ?: return null
            resolver.openInputStream(
                Uri.withAppendedPath(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id.toString()),
            )?.bufferedReader()?.use { it.readText() }
        } else {
            val f = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "DSH-Go/capture/$name",
            )
            if (f.exists()) f.readText() else null
        }
    }.getOrNull()

    private fun deleteFile(ctx: Context, name: String) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ctx.contentResolver.delete(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?",
                    arrayOf(name, "${Environment.DIRECTORY_DOWNLOADS}/DSH-Go/capture/"),
                )
            } else {
                File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "DSH-Go/capture/$name",
                ).delete()
            }
        }
    }
}
