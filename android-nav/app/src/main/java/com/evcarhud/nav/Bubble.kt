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
    private val k = d * 1.8f                                // 23/12: bong bong to hon (anh Kevin: 1,4 -> 1,8)
    private val h = Handler(Looper.getMainLooper())
    private val view = BubbleView(ctx)
    private val lp = WindowManager.LayoutParams(
        (132 * k).toInt(), (184 * k).toInt(),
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
            val alert = st.optString("alert", "")
            val warn = alert.isNotEmpty()
            val blink = (SystemClock.uptimeMillis() / 400) % 2 == 0L
            // 23/12 PA B: the re (neu dang dan) + khoi chu nhat: toc do to, vien trai doi mau, bien goc; duoi: dai canh bao
            val W = 132 * d
            var y0 = 0f
            if (st.optBoolean("active")) {
                p.style = Paint.Style.FILL; p.color = Color.argb(235, 18, 21, 31)
                cv.drawRoundRect(0f, 0f, W, 26 * d, 6 * d, 6 * d, p)
                p.color = Color.WHITE; p.textSize = 14 * d; p.typeface = Typeface.DEFAULT_BOLD; p.textAlign = Paint.Align.CENTER
                val m = st.optInt("dist")
                val ds = if (m >= 1000) "%.1f km".format(m / 1000.0).replace('.', ',') else "$m m"
                cv.drawText("${arrow(st.optInt("turn"))} $ds", W / 2, 18 * d, p)
            }
            y0 = 30 * d
            val col = if (over) Color.rgb(255, 77, 79) else if (warn) Color.rgb(255, 194, 26) else Color.rgb(34, 197, 94)
            val f = alert.split('|')
            val code = f.getOrNull(1)?.toIntOrNull() ?: 0
            val dist = f.getOrNull(2)?.toIntOrNull() ?: -1
            val showAl = over || warn
            val h = (if (showAl) 86 + 64 else 86) * d
            p.style = Paint.Style.FILL; p.color = Color.rgb(10, 11, 15)
            cv.drawRoundRect(0f, y0, W, y0 + h, 4 * d, 4 * d, p)
            p.color = if (over && !blink) Color.rgb(90, 20, 22) else col
            cv.drawRect(0f, y0, 6 * d, y0 + h, p)
            p.textAlign = Paint.Align.LEFT; p.typeface = Typeface.DEFAULT_BOLD
            p.color = col; p.textSize = 11 * d
            cv.drawText("KM/H", 14 * d, y0 + 17 * d, p)
            p.textSize = (if (kmh >= 100) 40 else 50) * d
            cv.drawText("$kmh", 11 * d, y0 + 72 * d, p)
            if (lim > 0) {
                val bx = W - 27 * d; val by = y0 + 27 * d; val br = 21 * d
                p.color = Color.WHITE; cv.drawCircle(bx, by, br, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = 4 * d; p.color = Color.rgb(224, 30, 38); cv.drawCircle(bx, by, br - 2 * d, p)
                p.style = Paint.Style.FILL; p.color = Color.BLACK; p.textSize = (if (lim >= 100) 14 else 17) * d; p.textAlign = Paint.Align.CENTER
                cv.drawText("$lim", bx, by + 6 * d, p)
            }
            if (showAl) {
                val ac = if (over) Color.rgb(255, 77, 79) else Alerts.color(code)
                val hy = y0 + 86 * d
                p.style = Paint.Style.FILL; p.color = ac
                cv.drawRect(6 * d, hy, W, hy + 22 * d, p)
                p.color = Color.rgb(20, 10, 0); p.textSize = 12 * d; p.textAlign = Paint.Align.LEFT
                val nm = if (over) "VƯỢT TỐC ĐỘ" else st.optString("alertName", Alerts.name(code))
                cv.save(); cv.clipRect(6 * d, hy, W - 4 * d, hy + 22 * d); cv.drawText(nm, 13 * d, hy + 16 * d, p); cv.restore()
                p.color = Color.WHITE; p.textSize = 24 * d
                val ic = if (over) "⚠" else when { code == 1 -> "👮"; code == 2 || code == 3 || code in 40..46 -> "📷"; code == 5 -> "💥"; code == 6 -> "🚗"; code == 14 -> "🚧"; else -> "⚠" }
                cv.drawText(ic, 13 * d, hy + 52 * d, p)
                val ds = if (over) "$lim km/h" else if (dist < 0) "--" else if (dist >= 1000) "%.1f km".format(dist / 1000.0).replace('.', ',') else "$dist m"
                p.textSize = (if (over) 18 else 22) * d
                cv.drawText(ds, 48 * d, hy + 51 * d, p)
            }
        }

        private fun arrow(t: Int) = when (t) { 2, 6 -> "↰"; 3, 7 -> "↱"; 4, 13, 15 -> "↖"; 5, 14, 16 -> "↗"; 8 -> "↶"; 11 -> "⟳"; 17 -> "⚑"; else -> "↑" }
    }
}
