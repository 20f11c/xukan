package com.xukan.capture

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 采集服务：界面变化时自动抓节点树。
 *
 * 触发策略（三层，避免漏抓也避免刷爆）：
 * 1. 事件驱动：窗口状态变化 / 内容变化 / 点击 / 滚动时抓
 * 2. 节流：两次抓取至少间隔 [MIN_GAP_MS]，滚动时尤其容易连续触发
 * 3. 兜底：完全静止的页面不产生事件，靠定时轮询补（和主 App 的看门狗同一思路）
 *
 * 关键：必须带 flagIncludeNotImportantViews（见 accessibility_service_config.xml），
 * 否则广告浮层在节点树里不存在，采到的数据会系统性缺失广告。
 */
class CaptureService : AccessibilityService() {

    companion object {
        /** 两次抓取的最小间隔。滚动时内容事件极密集，不节流会写出巨量重复快照。 */
        private const val MIN_GAP_MS = 400L

        /** 静止页面的兜底轮询间隔。 */
        private const val POLL_MS = 2_000L

        /** 抓取开关。关闭后仍保持服务连接，只是不写文件。 */
        @Volatile
        var enabled: Boolean = true

        /** 已抓取的快照数，供界面显示。 */
        @Volatile
        var count: Int = 0

        @Volatile
        var lastPackage: String = ""

        @Volatile
        var lastAt: Long = 0L

        @Volatile
        var instance: CaptureService? = null
    }

    private var lastCaptureAt = 0L
    private val busy = AtomicBoolean(false)
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())

    private val poll = object : Runnable {
        override fun run() {
            capture("poll")
            handler.postDelayed(this, POLL_MS)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        handler.postDelayed(poll, POLL_MS)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        // 自己 App 的界面不采：会和目标应用的数据混在一起
        if (event.packageName?.toString() == packageName) return
        capture("event:${event.eventType}")
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        handler.removeCallbacks(poll)
        instance = null
        super.onDestroy()
    }

    private fun capture(reason: String) {
        if (!enabled) return
        val now = System.currentTimeMillis()
        if (now - lastCaptureAt < MIN_GAP_MS) return
        // 抓取涉及遍历与写文件，重入会导致同一屏写出多份
        if (!busy.compareAndSet(false, true)) return
        try {
            val fg = foregroundPackage() ?: return
            val roots = collectRoots(fg)
            if (roots.isEmpty()) return
            val metrics = resources.displayMetrics
            val snapshotId = Capture.snapshot(
                ctx = this,
                roots = roots,
                fgPkg = fg,
                frameW = metrics.widthPixels,
                frameH = metrics.heightPixels,
            )
            if (snapshotId != null) {
                lastCaptureAt = now
                count += 1
                lastPackage = fg
                lastAt = now
            }
            roots.forEach { runCatching { it.recycle() } }
        } finally {
            busy.set(false)
        }
    }

    /**
     * 悬浮窗点「标记广告」时调用：抓当前前台节点树 + 立刻写标注。
     *
     * 和定时采集的区别：这条一定落盘（不受节流影响），并且直接标记为广告。
     * 因为用户点的时候目标应用就在前台，抓到的就是他要标的那一屏。
     */
    fun captureAndMark(callback: (Boolean, String) -> Unit) {
        if (!busy.compareAndSet(false, true)) {
            callback(false, "上一次抓取还没完成")
            return
        }
        try {
            val fg = foregroundPackage()
            if (fg.isNullOrBlank()) {
                callback(false, "读不到前台应用")
                return
            }
            val roots = collectRoots(fg)
            if (roots.isEmpty()) {
                callback(false, "当前窗口没有可读内容")
                return
            }
            val metrics = resources.displayMetrics
            val id = Capture.snapshot(
                ctx = this,
                roots = roots,
                fgPkg = fg,
                frameW = metrics.widthPixels,
                frameH = metrics.heightPixels,
            )
            roots.forEach { runCatching { it.recycle() } }
            if (id == null) {
                callback(false, "节点树为空")
                return
            }
            Labels.mark(this, id, Labels.AD)
            count += 1
            lastPackage = fg
            lastAt = System.currentTimeMillis()
            callback(true, "已标记 ${id} · ${fg.substringAfterLast('.')}")
        } catch (e: Throwable) {
            callback(false, e.message ?: "未知错误")
        } finally {
            busy.set(false)
        }
    }

    /**
     * 取所有窗口的根节点。
     *
     * 不能只用 rootInActiveWindow：广告浮层常在自己的窗口里，
     * 只看活动窗口会漏掉。这和主 App 的做法一致。
     */
    private fun collectRoots(fgPkg: String): List<AccessibilityNodeInfo> {
        val out = ArrayList<AccessibilityNodeInfo>(4)
        val windows = runCatching { windows }.getOrNull() ?: emptyList()
        for (win in windows) {
            if (win.type != AccessibilityWindowInfo.TYPE_APPLICATION &&
                win.type != AccessibilityWindowInfo.TYPE_SYSTEM
            ) continue
            val root = runCatching { win.root }.getOrNull() ?: continue
            val pkg = root.packageName?.toString()
            if (pkg == packageName) {
                runCatching { root.recycle() }
                continue
            }
            // 非活动窗口只收当前前台应用的，避免把后台窗口也抓进来
            if (!win.isActive && pkg != fgPkg) {
                runCatching { root.recycle() }
                continue
            }
            out.add(root)
        }
        if (out.isEmpty()) {
            runCatching { rootInActiveWindow }.getOrNull()?.let { out.add(it) }
        }
        return out
    }

    private fun foregroundPackage(): String? {
        val active = runCatching { windows.firstOrNull { it.isActive } }.getOrNull()
        val root = active?.let { runCatching { it.root }.getOrNull() }
        val pkg = root?.packageName?.toString()
        runCatching { root?.recycle() }
        if (!pkg.isNullOrBlank()) return pkg
        return runCatching { rootInActiveWindow?.packageName?.toString() }.getOrNull()
    }
}
