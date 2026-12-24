package com.evcarhud.adas

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * So lieu tren man chinh, noi tren hinh camera (24/12, thay HudBar): khong ve toc do vi launcher tren xe da co.
 *  - goc trai tren: khoang cach xe truoc; giua tren: den giao thong + so giay; goc phai tren: nut Cai dat
 *  - hang duoi: trang thai camera, lan, vat can, box. Cham vao muc nao thi mo dung trang cai dat do.
 */
@SuppressLint("ViewConstructor")
class MainBar(ctx: Context, private val onOpen: (String?) -> Unit) : View(ctx) {
    enum class Box { OFF, WAIT, ON }

    var snap: Snap? = null
        set(v) { field = v; invalidate() }
    var box = Box.OFF
        set(v) { if (field != v) { field = v; invalidate() } }

    private class Chip(val key: String, val text: String, val ok: Boolean)

    private val bold = try { Typeface.createFromAsset(ctx.assets, "fonts/BeVietnamPro-Bold.ttf") } catch (_: Exception) { Typeface.DEFAULT_BOLD }
    private val semi = try { Typeface.createFromAsset(ctx.assets, "fonts/BeVietnamPro-SemiBold.ttf") } catch (_: Exception) { bold }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private val path = Path()
    private val hits = ArrayList<Pair<RectF, String?>>()

    private val red = Color.rgb(255, 82, 82)
    private val yellow = Color.rgb(255, 204, 63)
    private val green = Color.rgb(56, 233, 128)
    private val soft = Color.rgb(196, 206, 212)
    private val panel = Color.argb(205, 14, 20, 24)

    override fun onDraw(cv: Canvas) {
        hits.clear()
        val w = width.toFloat(); val h = height.toFloat()
        if (w < 10 || h < 10) return
        val u = minOf(w / 1280f, h / 720f)
        val m = 24 * u
        val sn = snap
        val right = lead(cv, sn, m, u)
        gear(cv, w - m, m, u)
        light(cv, sn, maxOf(w / 2, right + 150 * u), m, u)
        chips(cv, sn, w, h, m, u)
    }

    private fun lead(cv: Canvas, sn: Snap?, m: Float, u: Float): Float {
        val d = sn?.leadM?.takeIf { sn.camLive && it.isFinite() }
        val lv = if (d == null) 0 else sn.level
        val bg = when { lv >= 2 -> Color.rgb(195, 18, 27); lv == 1 -> yellow; else -> panel }
        val fg = if (lv == 1) Color.rgb(28, 20, 0) else Color.WHITE
        val num = d?.roundToInt()?.toString() ?: "--"
        val sub = when {
            d == null -> "Chưa thấy xe trước"
            else -> (sn.fz?.leadCls?.takeIf { it >= 0 }?.let { VehObj.kind(if (it == 0) 3 else it).replaceFirstChar(Char::uppercase) } ?: "Xe") + " phía trước"
        }
        val nw = size(num, bold, 104 * u); val sw = size(sub, semi, 28 * u)
        val cw = maxOf(nw + 60 * u, sw) + 48 * u
        r.set(m, m, m + cw, m + 164 * u)
        fill.color = bg; cv.drawRoundRect(r, 26 * u, 26 * u, fill)
        put(cv, num, m + 24 * u, m + 104 * u, bold, 104 * u, fg)
        put(cv, "m", m + 24 * u + nw + 10 * u, m + 104 * u, semi, 44 * u, fg)
        put(cv, sub, m + 24 * u, m + 144 * u, semi, 28 * u, if (lv == 0) soft else fg)
        return r.right
    }

    private fun light(cv: Canvas, sn: Snap?, cx: Float, m: Float, u: Float) {
        if (sn == null || !sn.camLive) return
        val col = sn.tl
        val go = sn.tlGo.filter { it in "LUR" }.toList().distinct()
        if (col == null && go.isEmpty()) return
        val c = when (col) { 'R' -> red; 'Y' -> yellow; 'G' -> green; else -> soft }
        val t = when {
            col == null -> ""
            sn.tlSoon == 'G' -> "Sắp xanh"
            sn.tlSoon == 'R' -> "Sắp đỏ"
            else -> sn.tlSec?.toString() ?: sn.tlEst?.let { "~$it" } ?: when (col) { 'R' -> "Đèn đỏ"; 'Y' -> "Đèn vàng"; else -> "Đèn xanh" }
        }
        val number = t.firstOrNull()?.let { it.isDigit() || it == '~' } == true
        val ts = (if (number) 64 else 38) * u
        val lampW = if (col == null) 0f else 74 * u
        val textW = if (t.isEmpty()) 0f else size(t, bold, ts) + 16 * u
        val cw = 40 * u + lampW + textW + go.size * 50 * u
        val x = cx - cw / 2; val y = m; val ch = 96 * u
        r.set(x, y, x + cw, y + ch); fill.color = panel; cv.drawRoundRect(r, ch / 2, ch / 2, fill)
        var px = x + 20 * u; val my = y + ch / 2
        if (col != null) { fill.color = c; cv.drawCircle(px + 30 * u, my, 28 * u, fill); px += lampW }
        if (t.isNotEmpty()) { put(cv, t, px, my + ts * 0.36f, bold, ts, Color.WHITE); px += textW }
        for (k in go) { arrow(cv, k, px + 24 * u, my, 17 * u); px += 50 * u }
    }

    private fun arrow(cv: Canvas, k: Char, x: Float, y: Float, a: Float) {
        cv.save()
        cv.rotate(when (k) { 'L' -> -90f; 'R' -> 90f; else -> 0f }, x, y)
        line.color = green; line.strokeWidth = a * 0.4f
        path.reset(); path.moveTo(x, y + a); path.lineTo(x, y - a); path.moveTo(x - a * 0.7f, y - a * 0.3f); path.lineTo(x, y - a); path.lineTo(x + a * 0.7f, y - a * 0.3f)
        cv.drawPath(path, line)
        cv.restore()
    }

    private fun gear(cv: Canvas, xr: Float, m: Float, u: Float) {
        val s = 88 * u
        r.set(xr - s, m, xr, m + s); fill.color = panel; cv.drawRoundRect(r, 26 * u, 26 * u, fill)
        // 3 thanh truot: dang nut Cai dat ve bang net, khong phu thuoc font cua may
        line.color = Color.WHITE; line.strokeWidth = 5 * u
        for ((i, k) in floatArrayOf(0.66f, 0.36f, 0.58f).withIndex()) {
            val y = m + s * (0.3f + 0.2f * i); val x0 = xr - s * 0.74f; val x1 = xr - s * 0.26f
            cv.drawLine(x0, y, x1, y, line)
            fill.color = Color.WHITE; cv.drawCircle(x0 + (x1 - x0) * k, y, 8 * u, fill)
        }
        hits += RectF(xr - s - m, 0f, xr + m, m + s + m) to null
    }

    private fun states(sn: Snap?): List<Chip> {
        val out = ArrayList<Chip>()
        val live = sn?.camLive == true
        val ai = live && sn.out != null
        out += Chip("cam", (sn?.camTag?.ifEmpty { null } ?: "Camera") + if (live) "" else ": chưa có hình", live)
        val p = sn?.out?.laneProb
        val lanes = ai && p != null && p[1] > 0.5f && p[2] > 0.5f
        val off = sn?.offCm
        out += Chip("lan", when {
            !ai -> "Làn: đang nghỉ"
            !lanes || off == null -> "Làn: chưa rõ vạch"
            abs(off) < 5 -> "Giữa làn"
            off > 0 -> "Lệch trái $off cm"
            else -> "Lệch phải ${-off} cm"
        }, lanes)
        val n = if (live) sn.fz?.tracks?.size ?: sn.wide?.size ?: 0 else 0
        out += Chip("vat", if (!live) "Vật cản: đang nghỉ" else if (n > 0) "Vật cản: $n" else "Vật cản: không thấy", live)
        if (box != Box.OFF) out += Chip("box", if (box == Box.ON) "Box: đã nối" else "Box: đang chờ", box == Box.ON)
        if (sn != null && sn.batt >= 40f) out += Chip("may", "Máy ${sn.batt.roundToInt()}°C", false)
        return out
    }

    private fun chips(cv: Canvas, sn: Snap?, w: Float, h: Float, m: Float, u: Float) {
        val list = states(sn)
        val ch = 60 * u; val gap = 12 * u
        var ts = 28 * u
        fun wide(c: Chip) = size(c.text, semi, ts) + 70 * u
        val total = list.sumOf { wide(it).toDouble() }.toFloat() + gap * (list.size - 1)
        val room = w - 2 * m
        val k = if (total > room) room / total else 1f       // o hep: thu ca hang, khong cat chu
        ts *= k
        var x = m; val y = h - m - ch
        val msg = sn?.msg.orEmpty()
        if (msg.isNotEmpty()) {
            var s = 28 * u; val mw = size(msg, semi, s); if (mw > room - 40 * u) s *= (room - 40 * u) / mw
            r.set(m, y - gap - ch, m + size(msg, semi, s) + 40 * u, y - gap); fill.color = panel; cv.drawRoundRect(r, 18 * u, 18 * u, fill)
            put(cv, msg, m + 20 * u, y - gap - ch / 2 + s * 0.36f, semi, s, yellow)
        }
        for (c in list) {
            val cw = size(c.text, semi, ts) + 70 * u * k
            r.set(x, y, x + cw, y + ch); fill.color = panel; cv.drawRoundRect(r, 18 * u, 18 * u, fill)
            val dx = x + 28 * u * k; val dy = y + ch / 2
            if (c.ok) { fill.color = green; cv.drawCircle(dx, dy, 9 * u * k, fill) }
            else { line.color = yellow; line.strokeWidth = 4 * u * k; cv.drawCircle(dx, dy, 8 * u * k, line) }
            put(cv, c.text, x + 50 * u * k, dy + ts * 0.36f, semi, ts, Color.WHITE)
            hits += RectF(x - gap / 2, y - gap, x + cw + gap / 2, h) to c.key
            x += cw + gap * k
        }
    }

    private fun size(t: String, f: Typeface, s: Float): Float { txt.typeface = f; txt.textSize = s; return txt.measureText(t) }
    private fun put(cv: Canvas, t: String, x: Float, y: Float, f: Typeface, s: Float, c: Int) {
        txt.typeface = f; txt.textSize = s; txt.color = c; cv.drawText(t, x, y, txt)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val hit = hits.firstOrNull { it.first.contains(e.x, e.y) } ?: return false
        if (e.action == MotionEvent.ACTION_UP) onOpen(hit.second)
        return true
    }
}
