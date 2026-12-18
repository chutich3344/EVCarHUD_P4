package com.evcarhud.adas.car

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import com.evcarhud.adas.Snap
import com.evcarhud.adas.WazeNav
import kotlin.math.roundToInt

/**
 * 05/12 bo cuc thanh so lieu Kevin chot (dung cho CA man xe Android Auto lan dien thoai):
 *  - Thanh tren (trong suot toi): XE TRUOC (so lon) | bien AI (camera doc) | bien MAP (Waze/GOFA/ban do) | km/h
 *  - Ngay duoi o xe truoc: day chip HUD / GOFA / WAZE (sang = dang noi, xam = chua)
 *  - Thanh duoi: nhiet do pin | nguon cam (70Mai...) | den giao thong + giay | nut ◫ ⚙ (ben phai)
 *  - navCard = true (1 man tren xe): the re nho goc phai duoi thanh tren (mui ten, met, ten duong, phut · km · gio den).
 * Ve de len camera (Overlay.bars = false de Overlay khong ve thanh cu).
 */
class HudBar(ctx: Context) : View(ctx) {
    var snap: Snap? = null
        set(v) { field = v; invalidate() }
    var navCard = false
        set(v) { field = v; invalidate() }
    var showButtons = true
    /** 06/12: o hep (Cavio) khong chia doi duoc -> an nut ◫, chi con ⚙. */
    var showSplit = true
    var onSplit: () -> Unit = {}
    var onGear: () -> Unit = {}

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bold = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    private val splitR = RectF(); private val gearR = RectF()

    private val green = Color.rgb(56, 233, 128); private val red = Color.rgb(255, 65, 72)
    private val yellow = Color.rgb(255, 204, 63); private val blue = Color.rgb(51, 204, 255)
    private val grey = Color.rgb(150, 156, 170); private val panel = Color.argb(215, 10, 13, 18)

    /** Chieu cao thanh tren (px) - man xe dung de ban do ngang mep. */
    fun topH(w: Int = width, h: Int = height): Float = minOf(h * 0.17f, w * 0.20f).coerceAtLeast(1f)
    fun botH(w: Int = width, h: Int = height): Float = minOf(h * 0.125f, w * 0.15f).coerceAtLeast(1f)

    override fun onDraw(cv: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w < 10 || h < 10) return
        val sn = snap
        val th = topH(); val bh = botH()
        // ---- thanh tren ----
        fill.shader = null; fill.color = panel; cv.drawRect(0f, 0f, w, th, fill)
        val lead = if (sn != null && sn.camLive) sn.leadM?.takeIf { it.isFinite() } else null
        val leadCol = when { sn == null || lead == null -> Color.WHITE; sn.level >= 2 -> red; sn.level == 1 -> yellow; else -> Color.WHITE }
        // ranh: xe truoc | AI | MAP | km/h. 06/12: khung hep (o Cavio, rong < 1,3 x cao) chia 4 o deu cho can (truoc: AI/MAP chat, km/h rong)
        val nrw = w < h * 1.3f
        val c1 = w * (if (nrw) 0.27f else 0.30f); val c2 = w * (if (nrw) 0.50f else 0.46f); val c3 = w * (if (nrw) 0.73f else 0.62f)
        val big = th * 0.50f; val small = th * 0.13f
        text(if (lead == null) "--" else "${lead.roundToInt()}", c1 / 2 - th * 0.10f, th * 0.62f, big, leadCol, Paint.Align.CENTER)
        text("m", c1 / 2 + measure(if (lead == null) "--" else "${lead.roundToInt()}", big) / 2 - th * 0.02f, th * 0.62f, big * 0.42f, leadCol, Paint.Align.LEFT)
        text("XE TRƯỚC", c1 / 2, th * 0.86f, small, grey, Paint.Align.CENTER)
        sep(c1, th)
        val ai = sn?.limCam; val mp = sn?.limNav
        if (ai != null) sign(ai, (c1 + c2) / 2, th * 0.44f, th * 0.62f) else ring((c1 + c2) / 2, th * 0.44f, th * 0.62f)
        text("AI", (c1 + c2) / 2, th * 0.92f, small, green, Paint.Align.CENTER)
        if (mp != null) sign(mp, (c2 + c3) / 2, th * 0.44f, th * 0.50f) else ring((c2 + c3) / 2, th * 0.44f, th * 0.50f)
        text(sn?.limNavSrc ?: "MAP", (c2 + c3) / 2, th * 0.92f, small, grey, Paint.Align.CENTER)
        sep(c3, th)
        val over = sn?.over == true
        text("${sn?.vKmh?.roundToInt() ?: 0}", (c3 + w) / 2, th * 0.64f, big * 1.05f, if (over) red else Color.WHITE, Paint.Align.CENTER)
        text("km/h", (c3 + w) / 2, th * 0.86f, small, grey, Paint.Align.CENTER)
        // ---- chip HUD / GOFA / WAZE duoi o xe truoc ----
        val cy = th + bh * 0.12f; val chH = bh * 0.34f; var cx = w * 0.02f
        val wz = WazeNav.active && WazeNav.src == "waze" || sn?.limitSrc == "Waze"
        val gf = sn?.limitSrc == "GOFA"
        for ((label, on, col) in listOf(Triple("HUD", sn?.hudOk == true, green), Triple("GOFA", gf, yellow), Triple("WAZE", wz, blue))) {
            val t = if (on) "$label ●" else label
            val tw = measure(t, chH * 0.5f) + chH * 0.7f
            fill.color = Color.argb(200, 10, 13, 18); cv.drawRoundRect(cx, cy, cx + tw, cy + chH, chH * 0.25f, chH * 0.25f, fill)
            line.color = if (on) col else Color.rgb(85, 90, 100); line.strokeWidth = chH * 0.05f
            cv.drawRoundRect(cx, cy, cx + tw, cy + chH, chH * 0.25f, chH * 0.25f, line)
            text(t, cx + tw / 2, cy + chH * 0.68f, chH * 0.5f, if (on) col else grey, Paint.Align.CENTER)
            cx += tw + chH * 0.3f
        }
        // ---- the re (1 man) ----
        if (navCard && WazeNav.active) drawNavCard(cv, w, th, bh)
        // ---- thanh duoi ----
        val by = h - bh
        fill.color = Color.rgb(10, 13, 18); cv.drawRect(0f, by, w, h, fill)   // 06/12: dac han, khong lo chu gio 70mai phia sau
        val pad = bh * 0.18f
        text("${sn?.batt?.roundToInt() ?: "--"}°C", pad, by + bh * 0.55f, bh * 0.36f, Color.WHITE, Paint.Align.LEFT)
        text("NHIỆT ĐỘ PIN", pad, by + bh * 0.82f, bh * 0.15f, grey, Paint.Align.LEFT)
        var x = pad + bh * 1.75f
        val tag = sn?.camTag?.substringBefore(' ')?.ifEmpty { null } ?: "Camera"
        x = pill(x, by, bh, tag, if (sn?.camLive == true) green else yellow) + bh * 0.2f
        // 06/12 (ban thiet ke): o den luon hien; chua thay den = 3 bong xam + "--"
        val col = sn?.tl?.takeIf { sn.camLive }
        run {
            val cc = when (col) { 'R' -> red; 'Y' -> yellow; 'G' -> green; else -> Color.rgb(85, 90, 100) }
            val ph = bh * 0.62f; val py = by + (bh - ph) / 2; val r = ph * 0.17f
            val sec = if (col == null) "--" else sn?.tlSoon?.let { if (it == 'G') "SẮP XANH" else "SẮP ĐỎ" } ?: sn?.tlSec?.let { "%02d".format(it) } ?: sn?.tlEst?.let { "~$it" } ?: when (col) { 'R' -> "DỪNG"; 'Y' -> "CHẬM"; else -> "ĐI" }
            // 06/12 anh Kevin chup: "DỪNG" bi nut ◫ de -> o den khong vuot qua nut; chu thu nho cho vua
            val bs = bh * 0.66f
            val maxR = if (showButtons) w - pad - bs * (if (showSplit) 2.2f else 1f) - bh * 0.15f else w - pad
            var fs = ph * 0.55f
            val fixed = r * 2 * 3 + r * 2.4f + ph * 0.5f
            if (x + fixed + measure(sec, fs) > maxR) fs = maxOf(ph * 0.3f, fs * (maxR - x - fixed) / measure(sec, fs).coerceAtLeast(1f))
            val pw = minOf(fixed + measure(sec, fs), (maxR - x).coerceAtLeast(fixed))
            fill.color = Color.argb(230, 21, 26, 34); cv.drawRoundRect(x, py, x + pw, py + ph, ph * 0.2f, ph * 0.2f, fill)
            line.color = cc; line.strokeWidth = ph * 0.04f; cv.drawRoundRect(x, py, x + pw, py + ph, ph * 0.2f, ph * 0.2f, line)
            var lx = x + ph * 0.25f + r
            for (k in "RYG") { fill.color = if (k == col) cc else Color.rgb(63, 65, 69); cv.drawCircle(lx, py + ph / 2, r, fill); lx += r * 2.4f }
            text(sec, lx - r * 0.6f, py + ph * 0.5f + fs * 0.36f, fs, if (col == null) grey else cc, Paint.Align.LEFT)
        }
        if (showButtons) {
            val s = bh * 0.66f; val gy = by + (bh - s) / 2
            gearR.set(w - pad - s, gy, w - pad, gy + s)
            if (showSplit) splitR.set(gearR.left - s * 1.2f, gy, gearR.left - s * 0.2f, gy + s) else splitR.setEmpty()
            for ((r, t) in listOf(splitR to "◫", gearR to "⚙")) {
                if (r.isEmpty) continue
                fill.color = Color.rgb(21, 26, 34); cv.drawRoundRect(r, s * 0.2f, s * 0.2f, fill)
                line.color = Color.rgb(85, 90, 105); line.strokeWidth = s * 0.03f; cv.drawRoundRect(r, s * 0.2f, s * 0.2f, line)
                text(t, r.centerX(), r.centerY() + s * 0.17f, s * 0.48f, Color.WHITE, Paint.Align.CENTER)
            }
        } else { splitR.setEmpty(); gearR.setEmpty() }
    }

    private fun drawNavCard(cv: Canvas, w: Float, th: Float, bh: Float) {
        val cw = minOf(w * 0.34f, th * 3.2f); val ch = th * 0.78f
        val x = w - cw - w * 0.015f; val y = th + bh * 0.12f
        fill.color = Color.argb(225, 10, 13, 18); cv.drawRoundRect(x, y, x + cw, y + ch, ch * 0.14f, ch * 0.14f, fill)
        val d = WazeNav.distM
        val big = when { WazeNav.turn == 17 -> "Đã đến"; d < 1000 -> "${(d / 10) * 10} m"; else -> "%.1f km".format(d / 1000f).replace('.', ',') }
        arrow(cv, WazeNav.turn, x + ch * 0.42f, y + ch * 0.5f, ch * 0.26f)
        val tx = x + ch * 0.85f
        text(big, tx, y + ch * 0.40f, ch * 0.30f, Color.WHITE, Paint.Align.LEFT)
        text(WazeNav.street.take(28), tx, y + ch * 0.63f, ch * 0.15f, Color.rgb(220, 224, 230), Paint.Align.LEFT)
        val parts = ArrayList<String>()
        if (WazeNav.etaMin >= 0) parts += "${WazeNav.etaMin} phút"
        if (WazeNav.remainM >= 0) parts += if (WazeNav.remainM < 1000) "${WazeNav.remainM} m" else "%.1f km".format(WazeNav.remainM / 1000f).replace('.', ',')
        if (WazeNav.etaClock.isNotEmpty()) parts += WazeNav.etaClock
        text(parts.joinToString(" · "), tx, y + ch * 0.84f, ch * 0.14f, green, Paint.Align.LEFT)
    }

    /** Mui ten re don gian theo ma HLP (2 trai, 3 phai, 4/5 cheo, 8/9 quay dau, 10.. vong xuyen, 17 den noi). */
    private fun arrow(cv: Canvas, t: Int, x: Float, y: Float, s: Float) {
        line.color = Color.WHITE; line.strokeWidth = s * 0.3f; line.strokeCap = Paint.Cap.ROUND; line.strokeJoin = Paint.Join.ROUND
        val p = android.graphics.Path()
        when (t) {
            2, 6 -> { p.moveTo(x + s * 0.3f, y + s); p.lineTo(x + s * 0.3f, y - s * 0.2f); p.lineTo(x - s * 0.8f, y - s * 0.2f) }
            3, 7 -> { p.moveTo(x - s * 0.3f, y + s); p.lineTo(x - s * 0.3f, y - s * 0.2f); p.lineTo(x + s * 0.8f, y - s * 0.2f) }
            4 -> { p.moveTo(x, y + s); p.lineTo(x, y); p.lineTo(x - s * 0.6f, y - s * 0.7f) }
            5 -> { p.moveTo(x, y + s); p.lineTo(x, y); p.lineTo(x + s * 0.6f, y - s * 0.7f) }
            8, 9 -> { p.moveTo(x + s * 0.4f, y + s); p.lineTo(x + s * 0.4f, y - s * 0.3f); p.arcTo(RectF(x - s * 0.4f, y - s * 0.7f, x + s * 0.4f, y + s * 0.1f), 0f, -180f); p.lineTo(x - s * 0.4f, y + s * 0.5f) }
            in 10..12, 19, 20 -> { cv.drawCircle(x, y - s * 0.2f, s * 0.5f, line); p.moveTo(x, y + s); p.lineTo(x, y + s * 0.3f) }
            else -> { p.moveTo(x, y + s); p.lineTo(x, y - s * 0.8f) }
        }
        cv.drawPath(p, line); line.strokeCap = Paint.Cap.BUTT
    }

    private fun pill(x: Float, by: Float, bh: Float, t: String, col: Int): Float {
        val ph = bh * 0.62f; val py = by + (bh - ph) / 2
        val pw = measure(t, ph * 0.50f) + ph * 0.8f
        fill.color = Color.argb(230, 21, 26, 34); cv0?.drawRoundRect(x, py, x + pw, py + ph, ph * 0.2f, ph * 0.2f, fill)
        line.color = col; line.strokeWidth = ph * 0.04f; cv0?.drawRoundRect(x, py, x + pw, py + ph, ph * 0.2f, ph * 0.2f, line)
        text(t, x + pw / 2, py + ph * 0.68f, ph * 0.50f, Color.WHITE, Paint.Align.CENTER)
        return x + pw
    }

    private fun sign(v: Int, cx: Float, cy: Float, d: Float) {
        val c = cv0 ?: return
        fill.color = Color.WHITE; c.drawCircle(cx, cy, d / 2, fill)
        line.color = Color.rgb(208, 20, 30); line.strokeWidth = d * 0.12f; c.drawCircle(cx, cy, d / 2 - d * 0.06f, line)
        val t = "$v"; txt.typeface = bold; txt.textSize = d * (if (t.length >= 3) 0.36f else 0.46f)
        text(t, cx, cy + d * 0.16f, txt.textSize, Color.BLACK, Paint.Align.CENTER)
    }

    private fun ring(cx: Float, cy: Float, d: Float) {
        line.color = Color.argb(90, 255, 255, 255); line.strokeWidth = d * 0.06f; cv0?.drawCircle(cx, cy, d / 2 - d * 0.06f, line)
    }

    private fun sep(x: Float, th: Float) { line.color = Color.rgb(51, 59, 72); line.strokeWidth = 2f; cv0?.drawLine(x, th * 0.2f, x, th * 0.8f, line) }

    private fun measure(t: String, size: Float): Float { txt.typeface = bold; txt.textSize = size; return txt.measureText(t) }

    private fun text(t: String, x: Float, y: Float, size: Float, col: Int, al: Paint.Align) {
        txt.typeface = bold; txt.textSize = size; txt.color = col; txt.textAlign = al; cv0?.drawText(t, x, y, txt)
    }

    private var cv0: Canvas? = null
    override fun draw(canvas: Canvas) { cv0 = canvas; super.draw(canvas); cv0 = null }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_DOWN) return splitR.contains(e.x, e.y) || gearR.contains(e.x, e.y)
        if (e.action == MotionEvent.ACTION_UP) {
            if (splitR.contains(e.x, e.y)) { onSplit(); return true }
            if (gearR.contains(e.x, e.y)) { onGear(); return true }
        }
        return false
    }

    /** Man xe: Android Auto chi gui toa do cham (onClick) -> xu ly giong cham tay. */
    fun click(x: Float, y: Float): Boolean {
        if (splitR.contains(x, y)) { onSplit(); return true }
        if (gearR.contains(x, y)) { onGear(); return true }
        return false
    }
}
