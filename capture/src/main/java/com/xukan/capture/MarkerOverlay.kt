package com.xukan.capture

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * 标记悬浮窗。
 *
 * 用法：刷到广告时点一下「标记」——立刻抓当前前台应用的节点树，
 * 和这条标注一起落盘。不用事后回看列表，也不会记错是哪一屏。
 *
 * 为什么用悬浮窗而不是回 App 里标：
 * 回 App 会切走前台，目标应用的界面已经不在了，抓不到当时的节点树。
 * 悬浮窗常驻，点的时候目标应用还在前台，数据最准确。
 */
object MarkerOverlay {

    private var view: View? = null
    private var wm: WindowManager? = null
    private var params: WindowManager.LayoutParams? = null
    private var statusText: TextView? = null

    /** 是否已挂上。 */
    fun isShowing(): Boolean = view != null

    fun show(ctx: Context): Boolean {
        if (view != null) return true
        val manager = ctx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return false
        wm = manager

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                cornerRadius = dp(ctx, 14).toFloat()
                setColor(Color.parseColor("#E6000000"))
                setStroke(dp(ctx, 1), Color.parseColor("#33FFFFFF"))
            }
            setPadding(dp(ctx, 10), dp(ctx, 8), dp(ctx, 10), dp(ctx, 8))
        }

        // 主按钮：标记为广告
        val markBtn = TextView(ctx).apply {
            text = "标记广告"
            setTextColor(Color.WHITE)
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(dp(ctx, 6), dp(ctx, 6), dp(ctx, 6), dp(ctx, 6))
        }
        root.addView(markBtn)

        // 状态行：显示抓到了多少节点
        statusText = TextView(ctx).apply {
            text = "点击抓取当前屏"
            setTextColor(Color.parseColor("#99FFFFFF"))
            textSize = 10f
            gravity = Gravity.CENTER
        }
        root.addView(statusText)

        markBtn.setOnClickListener {
            CaptureService.instance?.captureAndMark(MarkerOverlay::onResult)
                ?: Toast.makeText(ctx, "采集服务未连接", Toast.LENGTH_SHORT).show()
        }

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(ctx, 12)
            y = dp(ctx, 200)
        }

        // 可拖动：不然挡住内容没法看
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        root.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.rawX; downY = ev.rawY
                    startX = lp.x; startY = lp.y
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    lp.x = startX + (ev.rawX - downX).toInt()
                    lp.y = startY + (ev.rawY - downY).toInt()
                    runCatching { manager.updateViewLayout(root, lp) }
                    true
                }
                else -> false
            }
        }

        return runCatching {
            manager.addView(root, lp)
            view = root
            params = lp
            true
        }.getOrDefault(false)
    }

    fun hide() {
        val v = view ?: return
        runCatching { wm?.removeView(v) }
        view = null
        statusText = null
    }

    /** 采集服务回报结果时更新状态文字。 */
    fun onResult(ok: Boolean, detail: String) {
        statusText?.let { tv ->
            tv.post {
                tv.text = if (ok) detail else "失败：$detail"
                tv.setTextColor(if (ok) Color.parseColor("#7BE08A") else Color.parseColor("#FF7A6B"))
            }
        }
    }

    private fun dp(ctx: Context, v: Int): Int =
        (v * ctx.resources.displayMetrics.density).toInt()
}
