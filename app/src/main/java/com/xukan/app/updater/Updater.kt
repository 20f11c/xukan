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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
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

            val currentCode = currentVersionCode(ctx)
            val releaseNotes = root.optString("body", "")
            // 优先读 release body 里的版本标记（调试包的 tag 固定是 "debug"，不能当版本用）；
            // 正式版的 tag 形如 v1.0.8+9，可以直接解析。
            val incoming = parseBodyVersion(releaseNotes) ?: parseVersion(tag)
            // 只比 versionCode：它是整数，没有解析歧义。
            // 版本名不可靠 —— 调试版带 -debug 后缀（versionNameSuffix），
            // 按 '.' 切分时 "11-debug" 解析失败被丢弃，会让 1.0.11-debug 退化并误报。
            if (incoming.first <= currentCode) return@withContext null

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

    /** 当前安装包的 versionCode。只用来比新旧，不关心版本名。 */
    private fun currentVersionCode(ctx: Context): Int = try {
        val p = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            p.longVersionCode.toInt()
        } else {
            @Suppress("DEPRECATION")
            p.versionCode
        }
    } catch (_: Exception) {
        0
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


    /** 用系统 DownloadManager 后台下载，下载完成由 [DownloadReceiver] 拉起安装。 */
    fun download(ctx: Context, release: Release) {
        // 不用 setDestinationUri：Android 10+ 的 scoped storage 下它经常被忽略，
        // 文件没落到指定路径，下载完成的回调里 file.exists() 为 false 就静默失败了。
        // 交给 DownloadManager 自己管理位置，完成时用 getUriForDownloadedFile 取真实 URI。
        val fileName = "xukan-${release.versionCode}.apk"
        val request = DownloadManager.Request(Uri.parse(release.apkUrl))
            .setTitle("续看 ${release.versionName}")
            .setDescription("后台下载更新包")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(ctx, Environment.DIRECTORY_DOWNLOADS, fileName)
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(false)

        val dm = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val id = dm.enqueue(request)
        prefs(ctx).edit().putLong("pending_download", id).apply()
        Toast.makeText(ctx, "已开始后台下载", Toast.LENGTH_SHORT).show()
    }

    /** 下载完成后调用：拉起系统安装器（最后一步仍需用户确认）。 */
    fun install(ctx: Context, uri: Uri) {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        // DownloadManager 返回的是 content://downloads/... ，
        // 需要把读权限显式授给将要处理它的安装器，否则会报「解析包时出现问题」。
        runCatching {
            ctx.grantUriPermission(
                ctx.packageManager.resolveActivity(intent, 0)?.activityInfo?.packageName,
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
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
        prefs.edit().remove("pending_download").apply()

        val dm = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager

        // 先确认下载真的成功：失败时 getUriForDownloadedFile 返回 null，
        // 以前这里直接 return 什么都不提示，用户只看到「下载了但没变化」。
        val ok = runCatching {
            dm.query(DownloadManager.Query().setFilterById(id)).use { c ->
                c != null && c.moveToFirst() &&
                    c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)) ==
                    DownloadManager.STATUS_SUCCESSFUL
            }
        }.getOrDefault(false)
        if (!ok) {
            Toast.makeText(ctx, "更新包下载失败，请稍后重试", Toast.LENGTH_LONG).show()
            return
        }

        // 用 DownloadManager 给出的真实 URI：自己拼路径在 scoped storage 下可能拿不到文件
        val uri = dm.getUriForDownloadedFile(id)
        if (uri == null) {
            Toast.makeText(ctx, "找不到已下载的更新包", Toast.LENGTH_LONG).show()
            return
        }
        runCatching { Updater.install(ctx, uri) }
            .onFailure { Toast.makeText(ctx, "无法启动安装器", Toast.LENGTH_LONG).show() }
    }
}
