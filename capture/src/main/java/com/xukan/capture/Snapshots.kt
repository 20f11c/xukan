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
 * 已采集快照的读取。
 *
 * 标注界面要「看着内容点」，所以需要把最近几条快照读回内存，
 * 展示成可读的摘要（应用、关键文案），供用户判断是不是广告。
 */
object Snapshots {

    /** 标注界面用的一条快照摘要。 */
    data class Brief(
        val id: String,
        val at: Long,
        val pkg: String,
        /** 页面上所有非空文案拼起来，供人扫一眼判断。 */
        val text: String,
        /** 是否含「广告」标识 —— 界面上高亮出来，方便核对。 */
        val hasAdBadge: Boolean,
        /** 是否含购买/直播等商业入口。 */
        val hasCommerce: Boolean,
    )

    private fun todayFile(): String {
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        return "nodes-$day.jsonl"
    }

    /**
     * 读当天最近 [limit] 条快照（倒序，最新在前）。
     *
     * 按 id 去重：同一条视频会被反复抓，界面上只保留最新那次，
     * 否则用户要重复标同一屏好几次。
     */
    fun recent(ctx: Context, limit: Int = 50): List<Brief> {
        val raw = readToday(ctx) ?: return emptyList()
        val byKey = LinkedHashMap<String, Brief>()
        raw.lineSequence().forEach { line ->
            if (line.isBlank()) return@forEach
            val b = runCatching { parse(line) }.getOrNull() ?: return@forEach
            // 用「包名 + 文案指纹」当 key 去重：同一屏反复抓只留一条
            val key = b.pkg + "|" + b.text.take(120)
            byKey[key] = b
        }
        return byKey.values.sortedByDescending { it.at }.take(limit)
    }

    private fun parse(line: String): Brief? {
        val o = JSONObject(line)
        val id = o.optString("id", "")
        if (id.isBlank()) return null
        val nodes = o.optJSONArray("nodes") ?: return null
        val sb = StringBuilder()
        var hasAd = false
        var hasCommerce = false
        for (i in 0 until nodes.length()) {
            val n = nodes.optJSONObject(i) ?: continue
            val t = n.optString("t", "").ifBlank { n.optString("cd", "") }
            if (t.isBlank()) continue
            // 导航栏这些噪音不展示
            if (t in NOISE) continue
            if (t.length > 80) continue
            sb.append(t).append(" · ")
            if (Regex("(^|\\s)广告(\\s|$)").containsMatchIn(t)) hasAd = true
            if (COMMERCE.any { t.contains(it) }) hasCommerce = true
        }
        return Brief(
            id = id,
            at = o.optLong("ts", 0L),
            pkg = o.optString("pkg", ""),
            text = sb.toString().trim().trimEnd('·').trim(),
            hasAdBadge = hasAd,
            hasCommerce = hasCommerce,
        )
    }

    private val NOISE = setOf(
        "首页", "朋友", "消息", "我", "拍摄", "关注", "热点", "商城", "团购",
        "推荐", "直播", "精选", "经验", "搜索", "山阳",
    )

    private val COMMERCE = listOf("购买同款", "限时抢购", "已售", "旗舰店", "点击进入直播间")

    private fun readToday(ctx: Context): String? = runCatching {
        val name = todayFile()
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
}
