package com.evcarhud.layoutlab

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View

/**
 * Canvas vẽ vùng ứng dụng host cấp: tối đa 2 ô + divider dọc, PiP giả lập.
 * Vẽ thuần Canvas, không thư viện ngoài: nhẹ cho máy nhỏ.
 */
@SuppressLint("ViewConstructor")
class LabView(
    ctx: Context,
    private val ctl: LabController,
    private val feed: MockFeed,
    private val onChanged: () -> Unit,
    private val onLocked: () -> Unit,
    private val onPickApp: (left: Boolean) -> Unit,
    private val onCloseSecondary: () -> Unit,
) : View(ctx) {

    var parked = true
        set(v) { field = v; invalidate() }

    /** Phần bề ngang màn hình mô phỏng vùng host cấp (1.0 = toàn bộ). */
    var hostWidthFrac = 1f
        set(v) { field = v; reflowPips(); invalidate() }

    private val dp = resources.displayMetrics.density
    private val minSlotPx = 160 * dp
    private val minPipW = 64 * dp
    private val minPipH = 52 * dp

    // Bảng màu theo app LANE hiện có
    private val cBg = 0xff0b0e13.toInt()
    private val cText = 0xffeff5ff.toInt()
    private val cMuted = 0xffaab3c0.toInt()
    private val cGreen = 0xff48db9b.toInt()
    private val cAmber = 0xfff4bf50.toInt()
    private val cRed = 0xffff7474.toInt()

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cText }
    private val dash = DashPathEffect(floatArrayOf(8 * dp, 6 * dp), 0f)
    private val rf = RectF()
    private val path = Path()

    private var vL = 0f; private var vT = 0f; private var vW = 1f; private var vH = 1f
    private var mapPanX = 0f; private var mapPanY = 0f

    private fun computeViewport() {
        vW = width * hostWidthFrac
        vH = height.toFloat()
        vL = (width - vW) / 2f
        vT = 0f
    }

    fun effRatio(): Float? = ctl.state.layout.effectiveRatio(vW, minSlotPx)

    fun zones() = Placement.protectedZones(ctl.state.layout, effRatio())

    /**
     * Reflow: vị trí người dùng lưu giữ nguyên (chuẩn hóa); khi vẽ/chạm thì kẹp theo tỷ lệ chia
     * và kích thước host hiện tại. Kéo divider về lại → PiP trở lại chỗ cũ.
     */
    fun reflowPips() { invalidate() }

    private fun shown(r: NRect) = Placement.clamp(r, zones(), minPipW / vW, minPipH / vH)

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { reflowPips() }

    private fun px(r: NRect, out: RectF) = out.set(vL + r.x * vW, vT + r.y * vH, vL + r.right * vW, vT + r.bottom * vH)

    // ---------------- Vẽ ----------------
    override fun onDraw(c: Canvas) {
        computeViewport()
        c.drawColor(0xff05070a.toInt())
        val now = System.currentTimeMillis()
        val L = ctl.state.layout
        val eff = effRatio()
        for (s in Placement.slots(L, eff)) drawSlot(c, s)
        for (z in zones()) drawTurnCard(c, z)
        if (eff != null) drawDivider(c, vL + eff * vW)
        if (L.secondaryOpen && eff == null) {
            text.textSize = 12 * dp; text.color = cAmber
            c.drawText("Vùng host quá hẹp cho 2 ô · đang hiện 1 ô", vL + 12 * dp, vT + vH - 40 * dp, text)
        }
        for (p in ctl.state.pips.values) if (feed.visible(p, now)) drawPip(c, p, now)
        feed.criticalOverride(ctl.state, now)?.let { drawCritical(c, it) }
        drawBadges(c)
        if (hostWidthFrac < 1f) {
            stroke.color = cMuted; stroke.strokeWidth = 1 * dp; stroke.pathEffect = dash
            c.drawRect(vL, vT, vL + vW, vT + vH, stroke); stroke.pathEffect = null
        }
    }

    private fun appColor(a: MockApp) = when (a) {
        MockApp.MAP, MockApp.GOOGLE_MAPS, MockApp.WAZE, MockApp.VIETMAP -> 0xff10161f.toInt()
        MockApp.LANE -> 0xff0f1a17.toInt()
        MockApp.CAMERA -> 0xff15131c.toInt()
        MockApp.MUSIC -> 0xff1a1410.toInt()
    }

    private fun drawSlot(c: Canvas, s: Placement.Slot) {
        px(s.rect, rf)
        fill.color = appColor(s.app); c.drawRect(rf, fill)
        c.save(); c.clipRect(rf)
        if (s.app.isNav) drawMockMap(c, rf) else drawMockApp(c, rf, s.app)
        c.restore()
        // Chip chọn app: giữa-trên mỗi ô
        val chip = chipRect(s)
        fill.color = if (parked) 0xcc1e2733.toInt() else 0x991e2733.toInt()
        c.drawRoundRect(chip, 16 * dp, 16 * dp, fill)
        text.textSize = 13 * dp; text.color = if (parked) cText else cMuted
        val label = s.app.label + if (parked) "  ▾" else ""
        c.drawText(label, chip.left + 12 * dp, chip.centerY() + 4.5f * dp, text)
        if (parked && !s.isLeft) {
            val x = closeRect(s)
            fill.color = 0xcc2a1416.toInt(); c.drawRoundRect(x, 16 * dp, 16 * dp, fill)
            text.color = cRed; c.drawText("✕", x.centerX() - 5 * dp, x.centerY() + 5 * dp, text)
        }
    }

    private fun chipRect(s: Placement.Slot): RectF {
        px(s.rect, rf)
        text.textSize = 13 * dp
        val w = text.measureText(s.app.label + "  ▾") + 24 * dp
        val cx = rf.centerX()
        return RectF(cx - w / 2, rf.top + 8 * dp, cx + w / 2, rf.top + 40 * dp)
    }

    private fun closeRect(s: Placement.Slot): RectF {
        val ch = chipRect(s)
        return RectF(ch.right + 6 * dp, ch.top, ch.right + 38 * dp, ch.bottom)
    }

    private fun drawMockMap(c: Canvas, r: RectF) {
        stroke.pathEffect = null
        stroke.color = 0xff1d2733.toInt(); stroke.strokeWidth = 10 * dp
        val step = 90 * dp
        var x = r.left + ((mapPanX % step) + step) % step - step
        while (x < r.right + step) { c.drawLine(x, r.top, x + 40 * dp, r.bottom, stroke); x += step }
        var y = r.top + ((mapPanY % step) + step) % step - step
        while (y < r.bottom + step) { c.drawLine(r.left, y, r.right, y - 20 * dp, stroke); y += step }
        // Tuyến đường giả lập
        stroke.color = cGreen; stroke.strokeWidth = 6 * dp
        path.reset()
        path.moveTo(r.centerX(), r.bottom)
        path.lineTo(r.centerX() + mapPanX * 0.2f, r.top + r.height() * 0.45f + mapPanY * 0.2f)
        path.lineTo(r.right, r.top + r.height() * 0.38f + mapPanY * 0.2f)
        c.drawPath(path, stroke)
        // Xe
        fill.color = cText
        path.reset()
        val cx = r.centerX(); val cy = r.bottom - 28 * dp
        path.moveTo(cx, cy - 14 * dp); path.lineTo(cx + 10 * dp, cy + 10 * dp)
        path.lineTo(cx, cy + 4 * dp); path.lineTo(cx - 10 * dp, cy + 10 * dp); path.close()
        c.drawPath(path, fill)
        text.textSize = 11 * dp; text.color = cMuted
        c.drawText("Bản đồ giả lập · kéo để xem", r.left + 10 * dp, r.bottom - 10 * dp, text)
    }

    private fun drawMockApp(c: Canvas, r: RectF, a: MockApp) {
        text.color = cText; text.textSize = minOf(r.width() / 7f, 28 * dp)
        val w = text.measureText(a.label)
        c.drawText(a.label, r.centerX() - w / 2, r.centerY(), text)
        text.color = cMuted; text.textSize = 12 * dp
        val sub = "Xem trước giả lập · không phải app thật"
        val sw = text.measureText(sub)
        c.drawText(sub, r.centerX() - minOf(sw, r.width() - 16 * dp) / 2, r.centerY() + 22 * dp, text)
    }

    private fun drawTurnCard(c: Canvas, z: NRect) {
        px(z, rf); rf.inset(8 * dp, 8 * dp)
        fill.color = 0xf0182230.toInt(); c.drawRoundRect(rf, 12 * dp, 12 * dp, fill)
        text.color = cText; text.textSize = minOf(rf.height() * 0.34f, 26 * dp)
        c.drawText("↱ 300 m", rf.left + 10 * dp, rf.top + text.textSize + 6 * dp, text)
        text.color = cMuted; text.textSize = 11 * dp
        c.drawText("Rẽ phải · giả lập", rf.left + 10 * dp, rf.bottom - 10 * dp, text)
    }

    private fun drawDivider(c: Canvas, x: Float) {
        fill.color = 0xff2b3642.toInt(); c.drawRect(x - 1.5f * dp, vT, x + 1.5f * dp, vT + vH, fill)
        val cy = vT + vH / 2
        fill.color = if (parked) cText else cMuted
        rf.set(x - 4 * dp, cy - 26 * dp, x + 4 * dp, cy + 26 * dp)
        c.drawRoundRect(rf, 4 * dp, 4 * dp, fill)
        val eff = effRatio() ?: return
        if (dragMode == Drag.DIVIDER) {
            text.textSize = 13 * dp; text.color = cText
            val s = "${Math.round(eff * 100)} / ${Math.round((1 - eff) * 100)}"
            val w = text.measureText(s)
            fill.color = 0xee1e2733.toInt()
            rf.set(x - w / 2 - 8 * dp, cy - 60 * dp, x + w / 2 + 8 * dp, cy - 34 * dp)
            c.drawRoundRect(rf, 8 * dp, 8 * dp, fill)
            c.drawText(s, x - w / 2, cy - 42 * dp, text)
        }
    }

    private fun drawPip(c: Canvas, p: PipState, now: Long) {
        px(shown(p.rect), rf)
        val value = feed.display(p.kind, now)
        val alert = p.kind == PipKind.FCW && value != null
        fill.color = if (alert) 0xf0a12a2a.toInt() else 0xe6141a22.toInt()
        c.drawRoundRect(rf, 12 * dp, 12 * dp, fill)
        stroke.strokeWidth = 1.5f * dp
        stroke.color = if (parked) 0xff5a6878.toInt() else 0xff2b3642.toInt()
        stroke.pathEffect = if (parked) dash else null
        c.drawRoundRect(rf, 12 * dp, 12 * dp, stroke); stroke.pathEffect = null
        val pad = 8 * dp
        text.textSize = minOf(11 * dp, rf.height() * 0.2f); text.color = cMuted
        c.drawText(p.kind.short + if (value != null) " · GL" else "", rf.left + pad, rf.top + pad + text.textSize, text)
        val big = value ?: "—"
        text.textSize = minOf(rf.height() * 0.38f, rf.width() * 0.26f)
        text.color = when {
            alert -> cText
            value == null -> cMuted
            p.kind == PipKind.TRAFFIC_LIGHT -> when {
                big.startsWith("ĐỎ") -> cRed; big.startsWith("VÀNG") -> cAmber; else -> cGreen
            }
            p.kind == PipKind.SPEED_CAMERA -> cAmber
            else -> cText
        }
        var shown = big
        while (shown.length > 2 && text.measureText(shown) > rf.width() - 2 * pad) shown = shown.dropLast(1)
        c.drawText(shown, rf.left + pad, rf.bottom - pad - 2 * dp, text)
        if (p.kind == PipKind.SPEED_LIMIT && value != null) {
            stroke.color = cRed; stroke.strokeWidth = 3 * dp
            val rad = minOf(rf.width(), rf.height()) * 0.18f
            c.drawCircle(rf.right - pad - rad, rf.top + pad + rad, rad, stroke)
        }
        if (parked) { // tay nắm resize góc dưới phải
            fill.color = cMuted
            path.reset()
            path.moveTo(rf.right - 4 * dp, rf.bottom - 18 * dp)
            path.lineTo(rf.right - 4 * dp, rf.bottom - 4 * dp)
            path.lineTo(rf.right - 18 * dp, rf.bottom - 4 * dp); path.close()
            c.drawPath(path, fill)
        }
    }

    private fun drawCritical(c: Canvas, e: SimEvent) {
        val w = minOf(vW * 0.6f, 420 * dp)
        rf.set(vL + (vW - w) / 2, vT + vH * 0.36f, vL + (vW + w) / 2, vT + vH * 0.36f + 48 * dp)
        fill.color = 0xf0c62828.toInt(); c.drawRoundRect(rf, 12 * dp, 12 * dp, fill)
        text.color = cText; text.textSize = 16 * dp
        val s = "⚠ " + e.kind.label + " · " + e.text + " (GL)"
        c.drawText(s, rf.centerX() - text.measureText(s) / 2, rf.centerY() + 6 * dp, text)
    }

    private fun drawBadges(c: Canvas) {
        text.textSize = 11 * dp
        val s = "GIẢ LẬP · GL = dữ liệu giả lập" + if (!parked) " · ĐANG CHẠY: khóa chỉnh" else ""
        val w = text.measureText(s)
        rf.set(vL + vW - w - 20 * dp, vT + vH - 26 * dp, vL + vW - 6 * dp, vT + vH - 6 * dp)
        fill.color = 0xcc2a2310.toInt(); c.drawRoundRect(rf, 8 * dp, 8 * dp, fill)
        text.color = cAmber; c.drawText(s, rf.left + 7 * dp, rf.bottom - 6 * dp, text)
    }

    // ---------------- Chạm ----------------
    private enum class Drag { NONE, PIP_MOVE, PIP_RESIZE, DIVIDER, MAP, CHIP, CLOSE }
    private var dragMode = Drag.NONE
    private var dragKind: PipKind? = null
    private var chipLeft = true
    private var lastX = 0f; private var lastY = 0f; private var downX = 0f; private var downY = 0f
    private var startRect: NRect? = null

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        computeViewport()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; lastX = e.x; lastY = e.y
                dragMode = hitTest(e.x, e.y)
                if (!parked && dragMode in setOf(Drag.PIP_MOVE, Drag.PIP_RESIZE, Drag.DIVIDER, Drag.CHIP, Drag.CLOSE)) {
                    dragMode = Drag.NONE; onLocked()
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.x - lastX; val dy = e.y - lastY
                lastX = e.x; lastY = e.y
                when (dragMode) {
                    Drag.DIVIDER -> {
                        val L = ctl.state.layout
                        ctl.state = ctl.state.copy(layout = L.withRatio((e.x - vL) / vW))
                        reflowPips()
                    }
                    Drag.PIP_MOVE, Drag.PIP_RESIZE -> movePip(e)
                    Drag.MAP -> { mapPanX += dx; mapPanY += dy }
                    else -> {}
                }
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val tap = Math.hypot((e.x - downX).toDouble(), (e.y - downY).toDouble()) < 12 * dp
                val up = e.actionMasked == MotionEvent.ACTION_UP
                when (dragMode) {
                    Drag.CHIP -> if (up && tap) onPickApp(chipLeft)
                    Drag.CLOSE -> if (up && tap) onCloseSecondary()
                    Drag.PIP_MOVE, Drag.PIP_RESIZE -> { dockPip(); onChanged() }
                    Drag.DIVIDER -> onChanged()
                    else -> {}
                }
                dragMode = Drag.NONE; dragKind = null
                invalidate()
            }
        }
        return true
    }

    private fun hitTest(x: Float, y: Float): Drag {
        val now = System.currentTimeMillis()
        val slots = Placement.slots(ctl.state.layout, effRatio())
        for (s in slots) {
            if (chipRect(s).also { it.inset(-6 * dp, -6 * dp) }.contains(x, y)) { chipLeft = s.isLeft; return Drag.CHIP }
            if (!s.isLeft && closeRect(s).also { it.inset(-6 * dp, -6 * dp) }.contains(x, y)) return Drag.CLOSE
        }
        for (p in ctl.state.pips.values.reversed()) {
            if (!feed.visible(p, now)) continue
            val sr = shown(p.rect)
            px(sr, rf)
            val grow = RectF(rf); grow.inset(-6 * dp, -6 * dp)
            if (grow.contains(x, y)) {
                dragKind = p.kind; startRect = sr
                val corner = x > rf.right - 28 * dp && y > rf.bottom - 28 * dp
                return if (corner) Drag.PIP_RESIZE else Drag.PIP_MOVE
            }
        }
        val eff = effRatio()
        if (eff != null && Math.abs(x - (vL + eff * vW)) < 18 * dp) return Drag.DIVIDER
        return Drag.MAP
    }

    private fun movePip(e: MotionEvent) {
        val k = dragKind ?: return
        val start = startRect ?: return
        val dx = (e.x - downX) / vW; val dy = (e.y - downY) / vH
        val raw = if (dragMode == Drag.PIP_RESIZE) start.copy(w = start.w + dx, h = start.h + dy)
                  else start.copy(x = start.x + dx, y = start.y + dy)
        val r = Placement.clamp(raw, zones(), minPipW / vW, minPipH / vH)
        val p = ctl.state.pips[k] ?: return
        ctl.state = ctl.state.copy(pips = ctl.state.pips + (k to p.copy(rect = r)))
    }

    /** Dock: thả gần mép (≤ 3%) thì hít vào mép. */
    private fun dockPip() {
        val k = dragKind ?: return
        val p = ctl.state.pips[k] ?: return
        var r = p.rect
        if (r.x < 0.03f) r = r.copy(x = 0f)
        if (1f - r.right < 0.03f) r = r.copy(x = 1f - r.w)
        if (r.y < 0.03f) r = r.copy(y = 0f)
        if (1f - r.bottom < 0.03f) r = r.copy(y = 1f - r.h)
        r = Placement.clamp(r, zones(), minPipW / vW, minPipH / vH)
        ctl.state = ctl.state.copy(pips = ctl.state.pips + (k to p.copy(rect = r)))
    }
}
