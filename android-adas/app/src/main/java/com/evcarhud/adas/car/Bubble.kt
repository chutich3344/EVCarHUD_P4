package com.evcarhud.adas.car

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import com.evcarhud.adas.Snap
import com.evcarhud.adas.WazeNav
import kotlin.math.roundToInt

/**
 * 06/12 (Kevin chot, gia lap gia-lap-1-man-youtube-bong-bong-v2): 1 man YouTube tren man xe -> bong bong ADAS trong suot
 * co dinh 1 co o goc phai tren. Thuong: km/h | bien | xe truoc | re ke tiep. Thay den (xa hoac dung): giu o km/h, phan con lai
 * = 3 bong + giay. Den xanh luc dung: nen xanh "DI". Canh bao va cham (level>=2): phu do ca man (video do CarSurface dung).
 */
class Bubble(ctx: Context) : View(ctx) {
    var snap: Snap? = null
        set(v) { field = v; invalidate() }
    /** Vung bong bong (toa do view) de cham -> ve camera. */
    val pill = RectF()
    val danger get() = (snap?.let { it.camLive && it.level >= 2 && (it.leadM ?: 99f) < 30f }) == true

    private val bold = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = bold }
    private val red = Color.rgb(255, 59, 59); private val green = Color.rgb(56, 233, 128); private val grey = Color.rgb(207, 211, 220)

    override fun onDraw(cv: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w < 10 || h < 10) return
        val sn = snap
        if (sn != null && danger) {
            cv.drawColor(Color.argb(140, 200, 20, 30))
            p.style = Paint.Style.STROKE; p.strokeWidth = h * 0.02f; p.color = red; cv.drawRect(0f, 0f, w, h, p)
            p.style = Paint.Style.FILL; p.color = Color.WHITE; p.textAlign = Paint.Align.CENTER
            p.textSize = h * 0.16f; cv.drawText("${sn.leadM?.roundToInt() ?: "--"} m", w / 2, h * 0.50f, p)
            p.textSize = h * 0.07f; cv.drawText("PHANH! XE TRƯỚC GẦN", w / 2, h * 0.64f, p)
            pill.setEmpty(); return
        }
        // bong bong co dinh: 46% ngang (toi da 6,5x cao), cao 14% man
        val ph = h * 0.14f; val pw = minOf(w * 0.46f, ph * 6.5f)
        val x0 = w - pw - h * 0.03f; val y0 = h * 0.03f
        pill.set(x0, y0, x0 + pw, y0 + ph)
        val go = sn != null && sn.camLive && sn.tl == 'G' && sn.vKmh < 3f
        p.style = Paint.Style.FILL; p.color = if (go) Color.argb(200, 16, 120, 70) else Color.argb(150, 10, 13, 18)
        cv.drawRoundRect(pill, ph / 2, ph / 2, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = ph * 0.02f; p.color = if (go) green else Color.argb(60, 255, 255, 255)
        cv.drawRoundRect(pill, ph / 2, ph / 2, p)
        p.style = Paint.Style.FILL
        // o km/h (luon giu)
        var x = x0 + ph * 0.42f
        val v = sn?.vKmh?.roundToInt() ?: 0
        txt("$v", x, y0 + ph * 0.58f, ph * 0.46f, if (sn?.over == true) red else Color.WHITE, Paint.Align.LEFT)
        val vw = p.measureText("$v")
        txt("km/h", x, y0 + ph * 0.86f, ph * 0.16f, grey, Paint.Align.LEFT)
        x += maxOf(vw, ph * 0.5f) + ph * 0.25f
        sep(x, y0, ph); x += ph * 0.25f
        val tl = sn?.tl?.takeIf { sn.camLive }
        if (go) {
            p.color = green; cv.drawCircle(x + ph * 0.16f, y0 + ph / 2, ph * 0.16f, p)
            txt("ĐI", x + ph * 0.45f, y0 + ph * 0.66f, ph * 0.44f, Color.WHITE, Paint.Align.LEFT)
            txt("xe trước đã chạy", x0 + pw - ph * 0.4f, y0 + ph * 0.62f, ph * 0.2f, Color.WHITE, Paint.Align.RIGHT)
            return
        }
        if (tl != null) {
            val r = ph * 0.15f; var lx = x + r
            for (k in "RYG") { p.color = if (k == tl) (when (k) { 'R' -> red; 'Y' -> Color.rgb(255, 200, 0); else -> green }) else Color.rgb(63, 65, 69); cv.drawCircle(lx, y0 + ph / 2, r, p); lx += r * 2.5f }
            val sec = sn?.tlSoon?.let { if (it == 'G') "SẮP XANH" else "SẮP ĐỎ" } ?: sn?.tlSec?.let { "$it" } ?: sn?.tlEst?.let { "~$it" } ?: when (tl) { 'R' -> "DỪNG"; 'Y' -> "CHẬM"; else -> "ĐI" }
            val cc = when (tl) { 'R' -> red; 'Y' -> Color.rgb(255, 200, 0); else -> green }
            txt(sec, lx + r * 0.2f, y0 + ph * 0.66f, ph * 0.5f, cc, Paint.Align.LEFT)
            if (sn?.tlSec != null) txt("giây", lx + r * 0.4f + p.measureText(sec), y0 + ph * 0.62f, ph * 0.17f, grey, Paint.Align.LEFT)
            txt("đèn phía trước", x0 + pw - ph * 0.4f, y0 + ph * 0.62f, ph * 0.2f, grey, Paint.Align.RIGHT)
            return
        }
        // bien
        val lim = sn?.limNav ?: sn?.limCam
        if (lim != null) {
            val d = ph * 0.62f; val cx = x + d / 2; val cy = y0 + ph / 2
            p.color = Color.WHITE; cv.drawCircle(cx, cy, d / 2, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = d * 0.12f; p.color = Color.rgb(208, 20, 30); cv.drawCircle(cx, cy, d / 2 - d * 0.06f, p); p.style = Paint.Style.FILL
            txt("$lim", cx, cy + d * 0.17f, d * (if (lim >= 100) 0.36f else 0.46f), Color.BLACK, Paint.Align.CENTER)
            x += d + ph * 0.25f
        }
        // xe truoc
        val lead = sn?.leadM?.takeIf { sn.camLive && it.isFinite() }
        txt(lead?.roundToInt()?.toString() ?: "--", x, y0 + ph * 0.58f, ph * 0.42f, if ((sn?.level ?: 0) >= 1) Color.rgb(255, 200, 0) else Color.WHITE, Paint.Align.LEFT)
        val lw = p.measureText(lead?.roundToInt()?.toString() ?: "--")
        txt("m", x + lw + ph * 0.04f, y0 + ph * 0.58f, ph * 0.2f, Color.WHITE, Paint.Align.LEFT)
        txt("xe trước", x, y0 + ph * 0.86f, ph * 0.16f, grey, Paint.Align.LEFT)
        x += lw + ph * 0.55f
        // re ke tiep (Waze/Google Maps; LANE Nav)
        if (WazeNav.active && x < x0 + pw - ph) {
            sep(x, y0, ph); x += ph * 0.22f
            val d = WazeNav.distM
            val big = if (d < 1000) "${(d / 10) * 10} m" else "%.1f km".format(d / 1000f).replace('.', ',')
            txt(big, x, y0 + ph * 0.55f, ph * 0.32f, Color.WHITE, Paint.Align.LEFT)
            txt(WazeNav.street.take(18), x, y0 + ph * 0.84f, ph * 0.16f, grey, Paint.Align.LEFT)
        }
    }

    private var cv0: Canvas? = null
    override fun draw(canvas: Canvas) { cv0 = canvas; super.draw(canvas); cv0 = null }
    private fun txt(t: String, x: Float, y: Float, s: Float, c: Int, a: Paint.Align) { p.textSize = s; p.color = c; p.textAlign = a; cv0?.drawText(t, x, y, p); p.textAlign = Paint.Align.LEFT }
    private fun sep(x: Float, y0: Float, ph: Float) { p.color = Color.argb(60, 255, 255, 255); cv0?.drawRect(x, y0 + ph * 0.25f, x + 2f, y0 + ph * 0.75f, p) }
}
