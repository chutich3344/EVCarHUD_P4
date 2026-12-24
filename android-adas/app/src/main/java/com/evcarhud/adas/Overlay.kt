package com.evcarhud.adas

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Lop ve tren camera (dung cho man dien thoai va hinh gui sang box):
 *  - comma.ai: duong di (xanh / vang khi gan hon khoang cach an toan / do khi TTC < 2,5 s), vach lan, mep duong
 *  - YOLOX: hop xe / nguoi kem cu ly xe truoc, hop den giao thong
 *  - lan lan: vach do doc chop o mep bi lan; nguy hiem: vien do; PHANH: phu do toan man
 *  - che do hieu chinh: keo dau + ve diem tu
 * So lieu (cu ly lon, den, trang thai) do MainBar / BoxFeed ve.
 */
class Overlay(ctx: Context) : View(ctx) {
    var snap: Snap? = null
        set(v) { field = v; invalidate() }
    /** Anh camera tu ve (640x360). */
    var frame: android.graphics.Bitmap? = null
        set(v) { field = v; invalidate() }
    /** 12/12 (#38): hinh camera do CamGL (GPU) ve ben duoi -> Overlay khong co Bitmap nhung van coi nhu dang co hinh. */
    var glFrame = false
    /** Khung anh camera theo toa do view (de CamGL ve trung vach/hop xe). */
    fun imgDst(out: android.graphics.RectF) { layoutScale(); out.set(ox, oy, ox + imgW * s, oy + imgH * s) }
    private val dst = RectF()
    var imgW = 1280
    var imgH = 720
    var onCalibDone: (Boolean) -> Unit = {}
    // hieu chinh
    var calib = false
    /** Ve duong di/vach de len taplo (keo xuong day man). */
    var overHood = true
        set(v) { field = v; invalidate() }
    var vpX = 0.5f
    var vpY = 0.5f

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    /** Font Be Vietnam Pro (OFL, thiet ke cho tieng Viet) thay font he thong. */
    private val fBold = try { Typeface.createFromAsset(ctx.assets, "fonts/BeVietnamPro-Bold.ttf") } catch (_: Exception) { Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
    private val fSemi = try { Typeface.createFromAsset(ctx.assets, "fonts/BeVietnamPro-SemiBold.ttf") } catch (_: Exception) { fBold }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; typeface = fSemi }
    private val path = Path()
    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val pt = FloatArray(4)
    private val btnOk = RectF()
    private val btnNo = RectF()

    private var s = 1f
    private var ox = 0f
    private var oy = 0f

    private fun layoutScale() {
        s = max(width / imgW.toFloat(), height / imgH.toFloat())
        ox = (width - imgW * s) / 2
        oy = (height - imgH * s) / 2
    }

    private fun proj(c: Op.Cam, x: Float, y: Float, z: Float, o: Int): Boolean {
        if (!c.project(x, y, z, pt, o)) return false
        pt[o] = ox + pt[o] * s
        pt[o + 1] = oy + pt[o + 1] * s
        return true
    }

    override fun onDraw(cv: Canvas) {
        snap?.cam?.let { if (it.w > 0) { imgW = it.w; imgH = it.h } }   // cam guong: kich thuoc biet sau khi luong len
        layoutScale()
        val u = width / 100f
        frame?.let { dst.set(ox, oy, ox + imgW * s, oy + imgH * s); cv.drawBitmap(it, null, dst, bmpPaint) }
        val sn = snap
        val o = sn?.out
        val c = sn?.cam
        if (o != null && c != null && !calib) {
            // tren mep taplo: ve ro; duoi mep (taplo/capo che duong gan): keo tiep xuong day man nhung mo hon
            // (nhu DriveDeck, de liec nhanh) - tat trong Cai dat thi cat han o mep taplo
            val hy = oy + sn.hood * imgH * s
            cv.save(); cv.clipRect(0f, 0f, width.toFloat(), hy)
            drawScene(cv, sn, o, c)
            cv.restore()
            if (overHood && hy < height) {
                val sc = cv.saveLayerAlpha(0f, hy, width.toFloat(), height.toFloat(), 120)
                cv.clipRect(0f, hy, width.toFloat(), height.toFloat())
                drawScene(cv, sn, o, c)
                cv.restoreToCount(sc)
            }
        }
        if (sn != null && !calib && sn.camLive) { drawObjects(cv, sn); drawLamps(cv, sn) }
        if (sn != null && !calib && sn.level >= 3) {
            fill.color = Color.argb(150, 220, 30, 40); cv.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fill)
            txt.textSize = 14 * u; txt.textAlign = Paint.Align.CENTER; txt.color = Color.WHITE
            cv.drawText("PHANH!", width / 2f, height / 2f + 5 * u, txt)
        }
        sn?.dbg?.let { drawDbg(cv, it, u) }
        if (sn != null && !calib) drawWarn(cv, sn, u)
        if (calib) drawCalib(cv, u)
    }

    private fun levelColor(l: Int, a: Int = 255) = when {
        l >= 2 -> Color.argb(a, 240, 60, 60)
        l == 1 -> Color.argb(a, 245, 200, 40)
        else -> Color.argb(a, 60, 200, 90)
    }

    /** clipOutRect quanh xe chi co hieu luc trong lan ve canh nay: tu save/restore, khong phu thuoc noi goi. */
    private fun drawScene(cv: Canvas, sn: Snap, o: Op.Out, c: Op.Cam) {
        val sc = cv.save()
        try { drawSceneIn(cv, sn, o, c) } finally { cv.restoreToCount(sc) }
    }

    private fun drawSceneIn(cv: Canvas, sn: Snap, o: Op.Out, c: Op.Cam) {
        val d = resources.displayMetrics.density
        // CORE 2D: khong ve vach / duong di XUYEN qua xe (hop YOLO dang theo vet) -> cat bo vung hop khoi lop ve
        val fz = sn.fz
        if (fz != null && fusFresh(fz)) for (t in fz.tracks) {
            if (t.y2 - t.y1 < 0.02f) continue
            cv.clipOutRect(ox + t.x1 * imgW * s, oy + t.y1 * imgH * s, ox + t.x2 * imgW * s, oy + t.y2 * imgH * s)
        }
        // duong di: CORE 2D dung ban da lam muot + chi toi cu ly tin cay (giao lo thieu du lieu -> an), dung o xe truoc
        val pX = fz?.planX ?: o.planX; val pY = fz?.planY ?: o.planY; val pZ = fz?.planZ ?: o.planZ
        val pOk = if (fz != null) fz.planOk && fz.pathMax > 0f else o.planOk
        val pMax = if (fz != null) minOf(fz.pathMax, sn.leadM ?: 999f) else 120f
        if (pOk) {
            val col = levelColor(sn.level)
            for (k in 0 until Op.N - 1) {
                val x0 = pX[k]; val x1 = pX[k + 1]
                if (x0 < 1f || x1 > pMax) continue
                val z0 = pZ[k] + sn.camH; val z1 = pZ[k + 1] + sn.camH
                if (!proj(c, x0, pY[k] - 0.9f, z0, 0) || !proj(c, x0, pY[k] + 0.9f, z0, 2)) continue
                val a0 = pt[0]; val b0 = pt[1]; val a1 = pt[2]; val b1 = pt[3]
                if (!proj(c, x1, pY[k + 1] + 0.9f, z1, 0) || !proj(c, x1, pY[k + 1] - 0.9f, z1, 2)) continue
                path.reset(); path.moveTo(a0, b0); path.lineTo(a1, b1); path.lineTo(pt[0], pt[1]); path.lineTo(pt[2], pt[3]); path.close()
                val alpha = (0.6f * (1 - min(1f, x0 / 90f)) * 255).roundToInt()
                fill.color = (col and 0x00ffffff) or (alpha shl 24)
                cv.drawPath(path, fill)
            }
        }
        // vach lan + mep duong: CORE 2D chi ve doan co do lech chuan thap (fz.laneMax / edgeMax, 0 = an)
        for (i in 0..3) {
            val p = o.laneProb[i]
            if (p < 0.15f) continue
            val upto = fz?.laneMax?.get(i) ?: 80f
            if (upto <= 0f) continue
            val inner = i == 1 || i == 2
            val g = if (inner) (150 + 105 * p).roundToInt() else (160 * p).roundToInt()
            line.color = Color.argb(if (inner) 235 else 170, g, g, g)
            line.strokeWidth = (if (inner) 3f else 2f) * d
            polyline(cv, c, o.laneY[i], o.laneZ[i], upto)
        }
        line.color = Color.argb(220, 230, 40, 40); line.strokeWidth = 2f * d
        for (i in 0..1) { val upto = fz?.edgeMax?.get(i) ?: 80f; if (upto > 0f) polyline(cv, c, o.edgeY[i], o.edgeZ[i], upto) }
        // xe truoc da co hop YOLO (vien mau o drawObjects): khong ve them tam giac
        if (fz != null && fz.leadId >= 0 && fz.tracks.any { it.id == fz.leadId }) return
        // xe phia truoc: tam giac nho duoi xe
        val lx = sn.leadM
        if (lx != null) {
            var zg = 0f
            for (k in 0 until Op.N - 1) if (Op.X_IDXS[k + 1] >= lx) {
                val t = (lx - Op.X_IDXS[k]) / (Op.X_IDXS[k + 1] - Op.X_IDXS[k])
                val zk = (o.laneZ[1][k] + o.laneZ[2][k]) / 2; val zk1 = (o.laneZ[1][k + 1] + o.laneZ[2][k + 1]) / 2
                zg = zk + (zk1 - zk) * t; break
            }
            if (proj(c, lx, o.leadY - 0.9f, zg, 0) && proj(c, lx, o.leadY + 0.9f, zg, 2)) {
                val cx = (pt[0] + pt[2]) / 2; val yb = (pt[1] + pt[3]) / 2
                val w = max(10f, abs(pt[2] - pt[0]) * 0.45f)
                path.reset(); path.moveTo(cx, yb - w * 0.9f); path.lineTo(cx - w, yb + 2); path.lineTo(cx + w, yb + 2); path.close()
                fill.color = when { sn.level >= 2 -> Color.rgb(240, 60, 60); sn.level == 1 -> Color.rgb(255, 210, 40); else -> Color.rgb(235, 235, 235) }
                cv.drawPath(path, fill)
            }
        }
    }

    /** CORE 2D: vet xe chi ve khi lan YOLO va lan quyet dinh con moi TAI LUC VE (Snap co the dung yen khi AI/cam treo). */
    private fun fusFresh(fz: Fusion.Res): Boolean {
        val now = SystemClock.elapsedRealtime()
        return fz.detAgeAt(now) in 0..700 && now - fz.at <= 700
    }

    /** CORE 2D: vet xe (ByteTrack) theo vai tro: xe truoc (mau muc canh bao), chen ngang (cam), cat ngang (xanh), con lai mo. */
    private fun drawTracks(cv: Canvas, sn: Snap, fz: Fusion.Res) {
        val d = resources.displayMetrics.density
        cv.save()
        cv.clipRect(max(0f, ox), max(0f, oy), min(width.toFloat(), ox + imgW * s), min(height.toFloat(), oy + imgH * s))
        txt.textAlign = Paint.Align.LEFT; txt.textSize = 11f * d
        for (t in fz.tracks) {
            val role = when { t.id == fz.leadId -> Fusion.ROLE_LEAD; fz.cutIn?.id == t.id -> Fusion.ROLE_CUTIN; else -> t.role }
            val (col, w) = when (role) {
                Fusion.ROLE_LEAD -> levelColor(sn.level) to 2.5f
                Fusion.ROLE_CUTIN -> Color.rgb(255, 140, 0) to 2.5f
                Fusion.ROLE_CROSS -> Color.argb(200, 60, 200, 230) to 1.6f
                Fusion.ROLE_ONCOMING -> Color.argb(110, 200, 200, 200) to 1f
                else -> Color.argb(140, 245, 245, 245) to 1.1f
            }
            line.color = col; line.strokeWidth = w * d
            val l = ox + t.x1 * imgW * s; val tp = oy + t.y1 * imgH * s; val r = ox + t.x2 * imgW * s; val b = oy + t.y2 * imgH * s
            cv.drawRoundRect(l, tp, r, b, 3f * d, 3f * d, line)
            val lab = when (role) {
                Fusion.ROLE_LEAD -> sn.leadM?.let { "${it.roundToInt()} m" }
                Fusion.ROLE_CUTIN -> "CHEN ${t.X.roundToInt()} m"
                else -> null
            }
            if (lab != null) { txt.color = col; cv.drawText(lab, l, max(oy + 12f * d, tp - 4f * d), txt) }
        }
        cv.restore()
    }

    /** Fresh YOLO detections only. Associate a lead box to Openpilot geometry, never invent one. */
    private fun drawObjects(cv: Canvas, sn: Snap) {
        sn.fz?.let { fz -> if (fusFresh(fz)) { drawTracks(cv, sn, fz); return } }
        val boxes = sn.wide ?: return
        if (android.os.SystemClock.elapsedRealtime() - sn.wideSeq > 450L) return
        var lead: VehObj? = null
        val model = sn.out
        val cam = sn.cam
        val dist = sn.leadM
        if (sn.cal && model != null && cam != null && dist != null && model.leadProb >= 0.5f) {
            var z = 0f
            for (k in 0 until Op.N - 1) if (Op.X_IDXS[k + 1] >= dist) {
                val f = ((dist - Op.X_IDXS[k]) / (Op.X_IDXS[k + 1] - Op.X_IDXS[k])).coerceIn(0f, 1f)
                z = ((model.laneZ[1][k] + model.laneZ[2][k]) * (1f - f) +
                    (model.laneZ[1][k+1] + model.laneZ[2][k+1]) * f) / 2f
                break
            }
            if (proj(cam, dist, model.leadY, z, 0)) {
                val x = (pt[0] - ox) / (imgW * s)
                val y = (pt[1] - oy) / (imgH * s)
                lead = boxes.filter { it.cls != 0 && it.conf >= 0.35f &&
                    x >= it.x1 && x <= it.x2 &&
                    abs(y - it.y2) <= max(0.015f, (it.y2-it.y1)*0.3f) }
                    .minByOrNull { abs(x - (it.x1+it.x2)/2f) + abs(y-it.y2) }
            }
        }
        cv.save()
        cv.clipRect(max(0f, ox), max(0f, oy), min(width.toFloat(), ox+imgW*s), min(height.toFloat(), oy+imgH*s))
        val d = resources.displayMetrics.density
        for (b in boxes) {
            if (b.conf < 0.35f || b.x2 <= b.x1 || b.y2 <= b.y1) continue
            line.color = if (b === lead) levelColor(sn.level) else Color.argb(145, 245, 245, 245)
            line.strokeWidth = (if (b === lead) 2.5f else 1.2f) * d
            cv.drawRoundRect(ox+b.x1*imgW*s, oy+b.y1*imgH*s, ox+b.x2*imgW*s, oy+b.y2*imgH*s, 3f*d, 3f*d, line)
        }
        cv.restore()
    }

    private fun polyline(cv: Canvas, c: Op.Cam, ys: FloatArray, zs: FloatArray, upto: Float = 80f) {
        path.reset()
        var started = false
        for (k in 0 until Op.N) {
            if (Op.X_IDXS[k] > minOf(80f, upto)) break
            // 24/11: diem qua sat xe ma lech ngang nhieu (goc > ~55 do) -> ong mat ca 70mai chieu bat ra ngang man (vach mep do bi be ngang) -> bo
            if (kotlin.math.atan2(kotlin.math.abs(ys[k]), Op.X_IDXS[k]) > 0.95f) continue
            if (!proj(c, Op.X_IDXS[k], ys[k], zs[k], 0)) continue
            if (!started) { path.moveTo(pt[0], pt[1]); started = true } else path.lineTo(pt[0], pt[1])
        }
        if (started) cv.drawPath(path, line)
    }

    /** Hop den giao thong dang doc. Chi ve khi xe cham: chay nhanh thi hop lan quet truoc da lech khoi den. */
    private fun drawLamps(cv: Canvas, sn: Snap) {
        val lamps = sn.tlLamps ?: return
        if (sn.tl == null || sn.vKmh > 15f) return
        val d = resources.displayMetrics.density; val sw = imgW * s; val sh = imgH * s
        line.strokeWidth = 2f * d
        for (l in lamps) {
            line.color = when (l.col) { 'R' -> Color.rgb(255, 59, 48); 'Y' -> Color.rgb(255, 204, 0); else -> Color.rgb(48, 209, 88) }
            cv.drawRect(ox + l.x1 * sw, oy + l.y1 * sh, ox + l.x2 * sw, oy + l.y2 * sh, line)
        }
    }

    /** Bang so lieu chan doan trong suot o mep trai (de chup man hinh khi chay thu). */
    private fun drawDbg(cv: Canvas, s: String, u: Float) {
        txt.textAlign = Paint.Align.LEFT; txt.textSize = 1.15f * u
        val maxW = width * 0.42f
        val lines = ArrayList<String>()
        for (raw in s.split("\n")) {
            var cur = ""
            for (part in raw.split(" · ")) {
                val t = if (cur.isEmpty()) part else "$cur · $part"
                if (txt.measureText(t) > maxW && cur.isNotEmpty()) { lines += cur; cur = part } else cur = t
            }
            if (cur.isNotEmpty()) lines += cur
        }
        val lh = 1.5f * u
        val x = 2f * u
        val w = lines.maxOf { txt.measureText(it) } + 1.6f * u
        val boxH = lines.size * lh + 0.8f * u
        val y0 = height * 0.86f - boxH   // tren hang trang thai cua MainBar
        fill.color = Color.argb(120, 0, 0, 0)
        cv.drawRoundRect(RectF(x, y0, x + w, y0 + boxH), u, u, fill)
        txt.color = Color.argb(235, 255, 255, 255)
        lines.forEachIndexed { i, l -> cv.drawText(l, x + 0.8f * u, y0 + (i + 1) * lh, txt) }
    }

    private fun drawWarn(cv: Canvas, sn: Snap, u: Float) {
        val t = SystemClock.uptimeMillis()
        if (sn.ldw != '-') {
            val on = (t / 250) % 2 == 0L
            if (on) {
                fill.color = Color.argb(230, 240, 50, 60)
                val w = 2.4f * u
                if (sn.ldw == 'L') cv.drawRect(0f, 0f, w, height.toFloat(), fill) else cv.drawRect(width - w, 0f, width.toFloat(), height.toFloat(), fill)
            }
            postInvalidateDelayed(120)
        }
        if (sn.level == 2) {
            line.color = Color.argb(220, 240, 50, 60); line.strokeWidth = 1.2f * u
            cv.drawRect(0f, 0f, width.toFloat(), height.toFloat(), line)
        }
    }

    private fun pill(cv: Canvas, m: String, cx: Float, cy: Float, u: Float) {
        txt.textSize = 1.5f * u; txt.textAlign = Paint.Align.CENTER; txt.color = Color.WHITE
        val w = txt.measureText(m) + 3f * u
        val r = RectF(cx - w / 2, cy - 1.7f * u, cx + w / 2, cy + 1.7f * u)
        fill.color = Color.argb(190, 12, 16, 22); cv.drawRoundRect(r, 1.7f * u, 1.7f * u, fill)
        cv.drawText(m, cx, cy + 0.55f * u, txt)
    }

    private fun drawCalib(cv: Canvas, u: Float) {
        val x = ox + vpX * imgW * s
        val y = oy + vpY * imgH * s
        line.color = Color.argb(200, 71, 224, 138); line.strokeWidth = 0.25f * u
        cv.drawLine(0f, y, width.toFloat(), y, line)
        cv.drawLine(x, y - 12 * u, x, height.toFloat(), line)
        line.strokeWidth = 0.4f * u; line.color = Color.WHITE
        cv.drawCircle(x, y, 2.2f * u, line)
        cv.drawLine(x - 3.5f * u, y, x + 3.5f * u, y, line); cv.drawLine(x, y - 3.5f * u, x, y + 3.5f * u, line)
        pill(cv, "Xe đi thẳng giữa làn. Kéo dấu + tới chỗ 2 vạch làn gặp nhau ở xa (điểm tụ).", width / 2f, 12.5f * u, u)
        // nut Luu / Huy
        val bw = 12f * u; val bh = 4.4f * u; val by = height - bh - 3f * u
        btnNo.set(width / 2f - bw - u, by, width / 2f - u, by + bh)
        btnOk.set(width / 2f + u, by, width / 2f + u + bw, by + bh)
        fill.color = Color.argb(200, 60, 66, 74); cv.drawRoundRect(btnNo, 2.2f * u, 2.2f * u, fill)
        fill.color = Color.argb(235, 30, 158, 90); cv.drawRoundRect(btnOk, 2.2f * u, 2.2f * u, fill)
        txt.textSize = 1.7f * u; txt.textAlign = Paint.Align.CENTER; txt.color = Color.WHITE
        cv.drawText("Huỷ", btnNo.centerX(), btnNo.centerY() + 0.6f * u, txt)
        cv.drawText("Lưu", btnOk.centerX(), btnOk.centerY() + 0.6f * u, txt)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (calib) {
            if (e.action == MotionEvent.ACTION_UP) {
                if (btnOk.contains(e.x, e.y)) { calib = false; onCalibDone(true); return true }
                if (btnNo.contains(e.x, e.y)) { calib = false; onCalibDone(false); return true }
            }
            if (e.action == MotionEvent.ACTION_DOWN && (btnOk.contains(e.x, e.y) || btnNo.contains(e.x, e.y))) return true
            if (e.action == MotionEvent.ACTION_DOWN || e.action == MotionEvent.ACTION_MOVE) {
                layoutScale()
                vpX = ((e.x - ox) / (imgW * s)).coerceIn(0.15f, 0.85f)
                vpY = ((e.y - oy) / (imgH * s)).coerceIn(0.2f, 0.8f)
                invalidate()
            }
            return true
        }
        return false
    }
}
