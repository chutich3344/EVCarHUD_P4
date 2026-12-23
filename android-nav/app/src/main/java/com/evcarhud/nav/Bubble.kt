package com.evcarhud.nav

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import kotlin.math.abs

/**
 * Bong bong noi khi app chay nen (kieu "long nhau"): vong toc do xanh / vang / do chop khi qua toc,
 * bien gioi han long goc duoi trai, mui ten + met toi cho re o tren. Cham: mo app. Keo xuong day man hinh: an.
 */
class Bubble(private val ctx: Context) {
    private val wm = ctx.getSystemService(WindowManager::class.java)!!
    private val d = ctx.resources.displayMetrics.density
    private val k = d * 1.4f                                // 23/12: bong bong to hon 40%
    private val h = Handler(Looper.getMainLooper())
    private val view = BubbleView(ctx)
    private val lp = WindowManager.LayoutParams(
        (118 * k).toInt(), (132 * k).toInt(),
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT
    ).apply { gravity = Gravity.TOP or Gravity.START; x = (12 * d).toInt(); y = (180 * d).toInt() }
    private var shown = false
    private val tick = object : Runnable { override fun run() { view.invalidate(); h.postDelayed(this, 250) } }

    fun show() { if (!shown) { try { wm.addView(view, lp); shown = true; h.post(tick) } catch (_: Exception) {} } }
    fun hide() { h.removeCallbacks(tick); if (shown) { try { wm.removeView(view) } catch (_: Exception) {}; shown = false } }
    fun update() { if (shown) view.invalidate() }

    @SuppressLint("ViewConstructor", "ClickableViewAccessibility")
    private inner class BubbleView(c: Context) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private var dx = 0f; private var dy = 0f; private var sx = 0f; private var sy = 0f; private var down = 0L

        init {
            setOnTouchListener { _, e ->
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> { dx = lp.x - e.rawX; dy = lp.y - e.rawY; sx = e.rawX; sy = e.rawY; down = SystemClock.uptimeMillis() }
                    MotionEvent.ACTION_MOVE -> { lp.x = (e.rawX + dx).toInt(); lp.y = (e.rawY + dy).toInt(); try { wm.updateViewLayout(this, lp) } catch (_: Exception) {} }
                    MotionEvent.ACTION_UP -> {
                        val moved = abs(e.rawX - sx) + abs(e.rawY - sy) > 12 * d
                        if (!moved && SystemClock.uptimeMillis() - down < 400) {
                            ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
                        } else if (e.rawY > ctx.resources.displayMetrics.heightPixels - 110 * d) hide()
                    }
                }
                true
            }
        }

        override fun onDraw(cv: Canvas) {
            val d = k
            val st = Core.stateJson()
            val kmh = st.optInt("kmh"); val lim = st.optInt("lim")
            val over = lim > 0 && kmh > lim + 2
            val warn = st.has("alert")
            val blink = (SystemClock.uptimeMillis() / 400) % 2 == 0L
            val cx = 64 * d; val cy = 74 * d; val r = 40 * d
            // the re o tren
            if (st.optBoolean("active")) {
                p.style = Paint.Style.FILL; p.color = Color.argb(235, 18, 21, 31)
                cv.drawRoundRect(14 * d, 0f, 114 * d, 26 * d, 13 * d, 13 * d, p)
                p.color = Color.WHITE; p.textSize = 14 * d; p.typeface = Typeface.DEFAULT_BOLD; p.textAlign = Paint.Align.CENTER
                val m = st.optInt("dist")
                val ds = if (m >= 1000) "%.1f km".format(m / 1000.0).replace('.', ',') else "$m m"
                cv.drawText("${arrow(st.optInt("turn"))} $ds", 64 * d, 18 * d, p)
            }
            // vong toc do
            val col = if (over) Color.rgb(255, 77, 79) else if (warn) Color.rgb(255, 194, 26) else Color.rgb(34, 197, 94)
            p.style = Paint.Style.FILL; p.color = Color.rgb(10, 11, 15)
            cv.drawCircle(cx, cy, r, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = 5 * d
            p.color = if (over && !blink) Color.rgb(90, 20, 22) else col
            cv.drawCircle(cx, cy, r - 2.5f * d, p)
            p.style = Paint.Style.FILL; p.color = col; p.textSize = 30 * d; p.typeface = Typeface.DEFAULT_BOLD; p.textAlign = Paint.Align.CENTER
            cv.drawText("$kmh", cx, cy + 6 * d, p)
            p.color = Color.WHITE; p.textSize = 9 * d
            cv.drawText("KM/H", cx, cy + 20 * d, p)
            // bien gioi han long goc duoi trai
            if (lim > 0) {
                val bx = cx - 34 * d; val by = cy + 34 * d; val br = 19 * d
                p.color = Color.WHITE; cv.drawCircle(bx, by, br, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = 4 * d; p.color = Color.rgb(224, 30, 38); cv.drawCircle(bx, by, br - 2 * d, p)
                p.style = Paint.Style.FILL; p.color = Color.BLACK; p.textSize = 16 * d
                cv.drawText("$lim", bx, by + 6 * d, p)
            }
        }

        private fun arrow(t: Int) = when (t) { 2, 6 -> "↰"; 3, 7 -> "↱"; 4, 13, 15 -> "↖"; 5, 14, 16 -> "↗"; 8 -> "↶"; 11 -> "⟳"; 17 -> "⚑"; else -> "↑" }
    }
}
