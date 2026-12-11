package com.xukan.app.updater

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * 更新器：检查 GitHub Release → 后台下载 APK → 拉起系统安装器。
 *
 * 边界说清楚：Android 不允许普通 App 静默安装，最后一下"确认安装"必须用户点，
 * 所以这里做到的是「提示 + 自动下载 + 自动拉起安装界面」，不是无人值守更新。
 *
 * 正式版（com.xukan.app）检查 latest release；
 * 调试版（com.xukan.app.debug）检查 debug prerelease。
 */
object Updater {

    private const val OWNER = "20f11c"
    private const val REPO = "xukan"
    private const val API_LATEST = "https://api.github.com/repos/$OWNER/$REPO/releases/latest"
    private const val API_DEBUG = "https://api.github.com/repos/$OWNER/$REPO/releases/tags/debug"
    private const val PREFS = "sd_updater"
    private const val KEY_LAST_CHECK = "last_check_ms"
    private const val CHECK_INTERVAL_MS = 24L * 60 * 60 * 1000

    data class Release(
        val tag: String,
        val versionName: String,
        val versionCode: Int,
        val apkUrl: String,
        val notes: String,
    )

    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isDebug(ctx: Context): Boolean = ctx.packageName.endsWith(".debug")

    /** 距上次检查超过一天才真正请求，避免每次启动都打 API。 */
    fun shouldAutoCheck(ctx: Context): Boolean {
        val last = prefs(ctx).getLong(KEY_LAST_CHECK, 0L)
        return System.currentTimeMillis() - last >= CHECK_INTERVAL_MS
    }

    /** 检查是否有新版本；返回 null 表示已是最新或检查失败。 */
    suspend fun check(ctx: Context): Release? = withContext(Dispatchers.IO) {
        val isDebug = isDebug(ctx)
        val api = if (isDebug) API_DEBUG else API_LATEST
        try {
            val conn = URL(api).openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.setRequestProperty("User-Agent", "xukan-updater")
            conn.connectTimeout = 10_000
            conn.readTimeout = 10_000
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val root = JSONObject(body)
            val tag = root.optString("tag_name", "")
            if (tag.isBlank()) return@withContext null

            // 从 APK 资源名找 download_url：正式 app-release.apk / 调试 app-debug.apk
            val assets = root.optJSONArray("assets")
            var apkUrl = ""
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.optJSONObject(i) ?: continue
                    val name = a.optString("name", "")
                    if (name == "app-release.apk" || name == "app-debug.apk") {
                        apkUrl = a.optString("browser_download_url", "")
                        break
                    }
                }
            }
            if (apkUrl.isBlank()) return@withContext null

            val current = currentVersion(ctx)
            val releaseNotes = root.optString("body", "")
            // 优先读 release body 里的版本标记（调试包的 tag 固定是 "debug"，不能当版本用）；
            // 正式版的 tag 形如 v1.0.8+9，可以直接解析。
            val incoming = parseBodyVersion(releaseNotes) ?: parseVersion(tag)
            val newer = incoming.first > current.first ||
                (incoming.first == current.first && compareVer(incoming.second, current.second) > 0)
            if (!newer) return@withContext null

            prefs(ctx).edit().putLong(KEY_LAST_CHECK, System.currentTimeMillis()).apply()
            Release(
                tag = tag,
                versionName = incoming.second,
                versionCode = incoming.first,
                apkUrl = apkUrl,
                notes = releaseNotes
                    .lines()
                    .filterNot { it.startsWith("xukan-version") || it.startsWith("xukan-code") }
                    .joinToString("\n")
                    .trim()
                    .take(300),
            )
        } catch (_: Exception) {
            null // 网络失败静默忽略，不打扰用户
        }
    }

    private fun currentVersion(ctx: Context): Pair<Int, String> = try {
        val p = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            Pair(p.longVersionCode.toInt(), p.versionName ?: "")
        } else {
            @Suppress("DEPRECATION")
            Pair(p.versionCode, p.versionName ?: "")
        }
    } catch (_: Exception) {
        Pair(0, "")
    }

    /**
     * 从 release body 解析 CI 写入的版本标记：
     * `xukan-version: 1.0.8` / `xukan-code: 9`。
     * 调试包的 tag 固定是 "debug"，只能靠这两行判断版本。
     */
    private fun parseBodyVersion(body: String): Pair<Int, String>? {
        val name = Regex("xukan-version:\\s*([\\w.]+)").find(body)?.groupValues?.get(1)
        val code = Regex("xukan-code:\\s*(\\d+)").find(body)?.groupValues?.get(1)?.toIntOrNull()
        if (name == null || code == null) return null
        return Pair(code, name)
    }

    /** 从 tag 解析：v1.0.2+3 → (3, 1.0.2)；1.0.2 → (0, 1.0.2)。 */
    private fun parseVersion(tag: String): Pair<Int, String> {
        val t = tag.trim().trimStart('v')
        val plus = t.indexOf('+')
        val name = if (plus >= 0) t.substring(0, plus) else t
        val code = if (plus >= 0) t.substring(plus + 1).toIntOrNull() ?: 0 else 0
        return Pair(code, name)
    }

    /**
     * 版本名比较：1.0.2 > 1.0.1。
     *
     * 先剥掉非数字后缀 —— 调试版的 versionName 带 `-debug`（build.gradle 的
     * versionNameSuffix），不剥的话 `"10-debug".toIntOrNull()` 返回 null 被丢弃，
     * 1.0.10-debug 会退化成 [1,0]，反而被判成比 1.0.10 更旧/更新，导致误报。
     */
    private fun compareVer(a: String, b: String): Int {
        val va = a.substringBefore('-').split('.').mapNotNull { it.toIntOrNull() }
        val vb = b.substringBefore('-').split('.').mapNotNull { it.toIntOrNull() }
        for (i in 0 until maxOf(va.size, vb.size)) {
            val x = va.getOrElse(i) { 0 }
            val y = vb.getOrElse(i) { 0 }
            if (x != y) return x - y
        }
        return 0
    }

    /** 用系统 DownloadManager 后台下载，下载完成由 [DownloadReceiver] 拉起安装。 */
    fun download(ctx: Context, release: Release) {
        val dir = File(ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "updates")
        dir.mkdirs()
        val file = File(dir, "xukan-${release.tag.replace(Regex("[^\\w.-]"), "_")}.apk")
        if (file.exists()) file.delete()

        val request = DownloadManager.Request(Uri.parse(release.apkUrl))
            .setTitle("续看 ${release.versionName}")
            .setDescription("后台下载更新包")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationUri(Uri.fromFile(file))
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(false)

        val dm = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val id = dm.enqueue(request)
        prefs(ctx).edit().putLong("pending_download", id).putString("pending_file", file.absolutePath).apply()
        Toast.makeText(ctx, "已开始后台下载", Toast.LENGTH_SHORT).show()
    }

    /** 下载完成后调用：拉起系统安装器（最后一步仍需用户确认）。 */
    fun install(ctx: Context, file: File) {
        val uri = FileProvider.getUriForFile(
            ctx,
            "${ctx.packageName}.fileprovider",
            file,
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (intent.resolveActivity(ctx.packageManager) == null) {
            Toast.makeText(ctx, "没有可用的安装器", Toast.LENGTH_SHORT).show()
            return
        }
        ctx.startActivity(intent)
    }
}

/** 收系统下载完成广播，自动拉起安装界面。 */
class DownloadReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
        val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
        val prefs = ctx.getSharedPreferences("sd_updater", Context.MODE_PRIVATE)
        if (id != prefs.getLong("pending_download", -2L)) return
        val path = prefs.getString("pending_file", null) ?: return
        val file = File(path)
        if (!file.exists()) return
        prefs.edit().remove("pending_download").remove("pending_file").apply()
        try {
            Updater.install(ctx, file)
        } catch (_: Exception) {
            // 用系统安装器失败时，退回打开文件让用户选应用处理
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
            val fallback = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try { ctx.startActivity(fallback) } catch (_: Exception) { }
        }
    }
}
