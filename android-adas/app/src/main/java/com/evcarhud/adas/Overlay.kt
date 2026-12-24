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
 * Lop ve tren camera (kieu C, camera toan man):
 *  - duong di openpilot (xanh / vang khi gan hon khoang cach an toan / do khi TTC < 2,5 s), vach lan, mep duong,
 *    tam giac nho duoi xe phia truoc (khong ghi so tren xe)
 *  - hang tren cung: o XE TRUOC, o LECH LAN | toc do giua | chip HUD, LAN, nut cai dat ben phai
 *  - lan lan: vach do doc chop o mep bi lan; nguy hiem: vien do; PHANH: phu do toan man
 *  - che do hieu chinh: keo dau + ve diem tu
 */
/** Cai dat "Co so khoang cach + bien": Nho / Vua / To / Rat to. */
val SIGN_SCALE = floatArrayOf(1f, 1.25f, 1.5f, 1.8f)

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
    var onGear: () -> Unit = {}
    var onCalibDone: (Boolean) -> Unit = {}
    /** Bam nut chia doi man (camera | ban do) tren hang chip. */
    var onSplit: () -> Unit = {}
    /** Cham vao cua so camera (dang la o PiP tren man 3D): doi cho camera <-> canh 3D. null = tat. */
    var onTap: (() -> Unit)? = null
    private var tapX = 0f; private var tapY = 0f
    /** Trang thai chia doi hien tai (de to mau nut). */
    var split = false
        set(v) { field = v; invalidate() }
    /** 05/12: false = khong ve thanh so lieu/chip/cot bien cu (thanh moi HudBar ve de len). Mac dinh true nhu cu. */
    var bars = true
        set(v) { field = v; invalidate() }
    /** 23/11: camera dang la cua so nho (PiP) tren man 3D toan man -> chi ve hinh + vach, KHONG ve so/chip/nut
     *  (truoc day ve ca cum HUD theo co PiP nen teo, bam khong duoc). Nut Cai dat do MainActivity ve rieng co to. */
    var pip = false
        set(v) { field = v; invalidate() }

    /** 24/12: hinh gui sang box (box/BoxFeed): khong ve bao vuot toc do / camera phat nguoi, bong bong tren box da co. */
    var forBox = false

    // hieu chinh
    var showBatteryTemp = true
        set(v) { field=v; invalidate() }
    var calib = false
    /** Co so khoang cach + bien (Cai dat > Hien thi): 1,0 / 1,25 / 1,5 / 1,8. */
    var signScale = 1.25f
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
    private var kindTxt: String? = null
    /** Vung bi o noi che (ban do goc) de cot bien khong ve de len; MainActivity gan. */
    var avoid: () -> RectF? = { null }
    /** Bao vi tri xe truoc (chuan hoa theo anh) cho bo nhan loai xe. */
    var onLead: (Float, Float, Float) -> Unit = { _, _, _ -> }
    private var kindAt = 0L
    private val path = Path()
    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val pt = FloatArray(4)
    private val gearRect = RectF()
    private val gearHit = RectF()   // vung cham rong hon nut ve, de bam trung khi lai
    private val splitRect = RectF()
    private val splitHit = RectF()
    private val btnOk = RectF()
    private val btnNo = RectF()

    private var s = 1f
    private var ox = 0f
    private var oy = 0f

    private fun layoutScale() {
        // 23/11: chia doi man -> camera VUA KHUNG (khong cat, khong meo), nam giua nua trai; toan man van phu kin
        s = if (split && !calib && bars) minOf(width / imgW.toFloat(), height / imgH.toFloat()) else max(width / imgW.toFloat(), height / imgH.toFloat())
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
        // chia doi: don vi theo ca man (80%) de chu + nut khong teo con nua (truoc day u = nua man / 100)
        val u = if (split) width * 2 / 100f * 0.8f else width / 100f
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
        if (sn != null && !calib && !pip && sn.camLive) drawObjects(cv, sn)
        if (sn != null && !calib && sn.level >= 3) {
            fill.color = Color.argb(150, 220, 30, 40); cv.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fill)
            txt.textSize = 14 * u; txt.textAlign = Paint.Align.CENTER; txt.color = Color.WHITE
            cv.drawText("PHANH!", width / 2f, height / 2f + 5 * u, txt)
        }
        if (pip && !calib) { drawPip(cv, sn); return }
        if (bars || calib) {
            if (!split && !calib) drawDigital(cv,sn,u) else drawTop(cv, sn, u)
            if (split && sn != null && !calib && sn.tl != null) drawTLight(cv, sn, u)
        } else { gearRect.setEmpty(); gearHit.setEmpty(); splitRect.setEmpty(); splitHit.setEmpty() }
        if (sn != null && !calib && !forBox) drawSigns(cv, sn, u)   // cot bien vua qua / camera phat nguoi: giu ca khi dung thanh moi
        sn?.dbg?.let { drawDbg(cv, it, u) }
        if (sn != null && !calib) drawWarn(cv, sn, u)
        if (calib) drawCalib(cv, u)   // thong bao (msg) da ve o giua-tren trong drawTop, bo pill trung o duoi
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
        fz?.leadCls?.let { k -> if (k >= 0) { kindTxt = SignDet.kind(if ((k == 5 || k == 7)) k else if (k == 0) 3 else k); kindAt = SystemClock.elapsedRealtime() } }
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
                matchKind(sn, cx, yb, abs(pt[2] - pt[0]))
                if (imgW > 0 && s > 0) onLead((cx - ox) / (imgW * s), (yb - oy) / (imgH * s), abs(pt[2] - pt[0]) / (imgW * s))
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
        var lead: SignDet.Obj? = null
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

    private fun box(cv: Canvas, x: Float, y: Float, u: Float, value: String, label: String, valColor: Int): Float {
        txt.textAlign = Paint.Align.CENTER
        txt.textSize = 2.2f * u
        val vw = txt.measureText(value)
        txt.textSize = 0.9f * u
        val lw = txt.measureText(label)
        val w = max(7f * u, max(vw, lw) + 1.8f * u)
        val h = 4.6f * u
        val r = RectF(x, y, x + w, y + h)
        fill.color = Color.argb(107, 18, 24, 32); cv.drawRoundRect(r, u, u, fill)
        line.color = Color.argb(72, 255, 255, 255); line.strokeWidth = 0.12f * u; cv.drawRoundRect(r, u, u, line)
        txt.color = valColor; txt.textSize = 2.2f * u
        cv.drawText(value, x + w / 2, y + 2.65f * u, txt)
        txt.color = Color.argb(217, 255, 255, 255); txt.textSize = 0.9f * u
        cv.drawText(label, x + w / 2, y + 3.95f * u, txt)
        return w
    }

    private fun chip(cv: Canvas, xRight: Float, y: Float, u: Float, label: String, dot: Int?, bg: Int): Float {
        txt.textSize = 1.25f * u; txt.textAlign = Paint.Align.LEFT
        val tw = txt.measureText(label)
        val w = tw + (if (dot != null) 2.6f else 1.6f) * u
        val r = RectF(xRight - w, y, xRight, y + 2.6f * u)
        fill.color = bg; cv.drawRoundRect(r, 1.3f * u, 1.3f * u, fill)
        var tx = r.left + 0.8f * u
        if (dot != null) { fill.color = dot; cv.drawCircle(tx + 0.4f * u, r.centerY(), 0.45f * u, fill); tx += 1.1f * u }
        txt.color = Color.WHITE
        cv.drawText(label, tx, r.centerY() + 0.45f * u, txt)
        return w
    }

    /** Loai xe truoc: hop YOLOX co day gan diem xe truoc (openpilot) nhat; giu 2 s cho khoi nhay. */
    private fun matchKind(sn: Snap, cx: Float, yb: Float, laneW: Float) {
        val now = SystemClock.elapsedRealtime()
        var best: SignDet.Obj? = null; var bd = Float.MAX_VALUE
        for (o in sn.objs ?: emptyList()) {
            val x1 = ox + o.x1 * imgW * s; val x2 = ox + o.x2 * imgW * s; val y2 = oy + o.y2 * imgH * s; val bh = (o.y2 - o.y1) * imgH * s
            val m = max(0.15f * (x2 - x1), 0.2f * laneW)
            if (cx < x1 - m || cx > x2 + m || abs(y2 - yb) > max(0.35f * bh, 0.25f * laneW + 6f)) continue
            val d = abs((x1 + x2) / 2 - cx) + abs(y2 - yb) + (if (o.cls == 0) 10_000f else 0f)   // uu tien xe hon nguoi (nguoi ngoi tren xe may)
            if (d < bd) { bd = d; best = o }
        }
        val b = best ?: return
        // kiem tra kich thuoc that: laneW = 1,8 m o khoang cach xe truoc -> xe buyt/tai phai cao >= 2,3 m
        val hM = (b.y2 - b.y1) * imgH * s / max(1f, laneW / 1.8f)
        // nguoi lam xe truoc (openpilot chi bat vat dang di tren lan) = nguoi ngoi xe may
        val cls = if ((b.cls == 5 || b.cls == 7) && hM < 2.3f) 2 else if (b.cls == 0) 3 else b.cls
        kindTxt = SignDet.kind(cls); kindAt = now
    }

    private fun drawDigital(cv: Canvas, sn: Snap?, u: Float) {
        val w=width.toFloat(); val H=height.toFloat()
        if(w<=0f || H<=0f) return
        val top=H*0.14f
        val foot=H*0.14f
        val bottom=H-foot
        val green=Color.rgb(56,233,128)
        val red=Color.rgb(255,65,72)
        val yellow=Color.rgb(255,204,63)
        // Continuous translucent gradient: preserve real camera pixels underneath.
        fill.shader=android.graphics.LinearGradient(0f,0f,0f,top*1.35f,
            intArrayOf(Color.argb(215,12,18,25),Color.argb(155,12,18,25),Color.TRANSPARENT),
            floatArrayOf(0f,0.72f,1f),android.graphics.Shader.TileMode.CLAMP)
        cv.drawRect(0f,0f,w,top*1.35f,fill); fill.shader=null
        fill.shader=android.graphics.LinearGradient(0f,bottom-foot*0.35f,0f,H,
            intArrayOf(Color.TRANSPARENT,Color.argb(158,12,18,25),Color.argb(205,12,18,25)),
            floatArrayOf(0f,0.35f,1f),android.graphics.Shader.TileMode.CLAMP)
        cv.drawRect(0f,bottom-foot*0.35f,w,H,fill); fill.shader=null
        fun label(t:String,x:Float,y:Float,size:Float,c:Int,maxW:Float,align:Paint.Align=Paint.Align.CENTER) {
            txt.typeface=fBold; txt.textSize=size; txt.textAlign=align; txt.color=c
            txt.setShadowLayer(maxOf(1f,size*0.06f),0f,1f,Color.BLACK)
            txt.textScaleX=minOf(1f,maxW/maxOf(1f,txt.measureText(t)))
            cv.drawText(t,x,y,txt); txt.textScaleX=1f; txt.clearShadowLayer()
        }
        fun sep(x:Float,y:Float,h:Float) {
            line.color=Color.argb(95,220,230,238); line.strokeWidth=maxOf(1f,w/900f)
            cv.drawLine(x,y,x,y+h,line)
        }
        val right=w*0.985f
        val cell=w*0.136f
        val speedX=right-cell/2
        val navX=speedX-cell
        val signX=navX-cell
        val leadX=signX-cell
        val base=top*0.60f
        val brandX=w*0.035f
        label("EVCarHUD LANE",brandX,top*0.54f,top*0.27f,Color.WHITE,w*0.34f,Paint.Align.LEFT)
        label(if(sn?.hudOk==true)"HUD ●" else "HUD ○",brandX,top*0.84f,top*0.15f,if(sn?.hudOk==true)green else Color.LTGRAY,w*0.32f,Paint.Align.LEFT)
        val lead=sn?.leadM?.takeIf { sn.camLive && it.isFinite() }
        label(lead?.let { "${it.roundToInt()} m" } ?: "--",leadX,base,top*0.36f,Color.WHITE,cell*0.9f)
        label("XE TRƯỚC",leadX,top*0.86f,top*0.15f,Color.LTGRAY,cell*0.9f)
        for(x in listOf(leadX+cell/2,signX+cell/2,navX+cell/2)) sep(x,top*0.18f,top*0.68f)
        val d=minOf(top*0.58f,cell*0.76f)
        val sg=sn?.sign?.takeIf { sn.camLive }
        if(sg!=null) {
            val v=sg.value
            if(sg.cls==SignDet.SPEED && v!=null) drawSpeed(cv,v,signX,top*0.41f,d)
            else {
                val b=icon(sg.cls) ?: sg.crop
                val k=minOf(d/b.width,d/b.height)
                val bw=b.width*k; val bh=b.height*k
                cv.drawBitmap(b,null,RectF(signX-bw/2,top*0.41f-bh/2,signX+bw/2,top*0.41f+bh/2),bmpPaint)
            }
        } else label("--",signX,base,top*0.35f,Color.LTGRAY,cell*0.9f)
        label("AI",signX,top*0.90f,top*0.17f,green,cell*0.9f)
        val nav=sn?.navDisplayLimit
        if(nav!=null) drawSpeed(cv,nav,navX,top*0.41f,d)
        else label("--",navX,base,top*0.35f,Color.LTGRAY,cell*0.9f)
        label(sn?.navDisplaySource ?: "MAP",navX,top*0.90f,top*0.15f,Color.LTGRAY,cell*0.9f)
        label(sn?.vKmh?.roundToInt()?.toString() ?: "--",speedX,top*0.64f,top*0.52f,Color.WHITE,cell*0.9f)
        label("km/h",speedX,top*0.89f,top*0.16f,Color.LTGRAY,cell*0.9f)
        val b=sn?.batt?.takeIf { it.isFinite() && it>0f }
        val tc=when { b==null -> Color.LTGRAY; b>=47f || (sn?.thermal ?: 0)>=3 -> red; b>=43f || (sn?.thermal ?: 0)>=2 -> Color.rgb(255,175,65); b>=40f || (sn?.thermal ?: 0)>=1 -> yellow; else -> Color.WHITE }
        val src=when { sn?.camTag?.startsWith("70Mai")==true -> "70Mai"; sn?.camTag?.startsWith("Sinjet")==true -> "Khác"; sn?.camTag?.startsWith("Phone")==true -> "Phone"; else -> "--" }
        val tempEnd=w*0.22f
        if(showBatteryTemp) {
            label(b?.let { "${it.roundToInt()}°C" } ?: "--",brandX,bottom+foot*0.49f,foot*0.34f,tc,tempEnd-brandX*1.5f,Paint.Align.LEFT)
            label("NHIỆT ĐỘ PIN",brandX,bottom+foot*0.79f,foot*0.15f,Color.LTGRAY,tempEnd-brandX*1.5f,Paint.Align.LEFT)
        }
        sep(tempEnd,bottom+foot*0.18f,foot*0.64f)
        label(src,w*0.31f,bottom+foot*0.62f,foot*0.36f,Color.WHITE,w*0.16f)
        sep(w*0.40f,bottom+foot*0.18f,foot*0.64f)
        val col=sn?.tl?.takeIf { sn.camLive }
        val arrows=if(sn?.camLive==true) sn.tlGo.filter { it in "LUR" }.toList().distinct().take(3) else emptyList()
        val cc=when(col){ 'R'->red; 'Y'->yellow; 'G'->green; else->Color.LTGRAY }
        val lampX=w*0.435f
        for((i,k) in "RYG".withIndex()) {
            fill.color=if(k==col)cc else Color.rgb(63,65,69)
            cv.drawCircle(lampX,bottom+foot*(0.24f+i*0.25f),minOf(foot*0.085f,w*0.012f),fill)
        }
        val num=(sn?.tlSec?.toString() ?: sn?.tlEst?.let { "~$it" })?.takeIf { col!=null }   // 12/12 ~N = uoc theo chu ky da hoc
        val status=sn?.tlSoon?.takeIf { col!=null }?.let { if(it=='G') "SẮP XANH" else "SẮP ĐỎ" } ?: when(col){ 'R'->"ĐÈN ĐỎ"; 'Y'->"ĐÈN VÀNG"; 'G'->"ĐÈN XANH"; else->"ĐÈN GT" }
        val tx=w*0.47f
        val tw=w*0.20f
        if(num!=null) {
            label(num,tx,bottom+foot*0.54f,foot*0.48f,cc,tw,Paint.Align.LEFT)
            label(status,tx,bottom+foot*0.82f,foot*0.15f,cc,tw,Paint.Align.LEFT)
        } else label(if(col==null)"—" else status,tx,bottom+foot*0.58f,foot*0.25f,cc,tw,Paint.Align.LEFT)
        if(arrows.isNotEmpty()) label(arrows.joinToString(" ") { when(it){'L'->"←";'R'->"→";else->"↑"} },w*0.70f,bottom+foot*0.61f,foot*0.30f,green,w*0.11f)
        val gw=minOf(foot*0.62f,w*0.077f)
        val gy=bottom+(foot-gw)/2
        gearRect.set(right-gw,gy,right,gy+gw)
        splitRect.set(gearRect.left-w*0.02f-gw,gy,gearRect.left-w*0.02f,gy+gw)
        gearHit.set(gearRect.left-u,gearRect.top-u,gearRect.right+u,gearRect.bottom+u)
        splitHit.set(splitRect.left-u,splitRect.top-u,splitRect.right+u,splitRect.bottom+u)
        for(r in listOf(gearRect,splitRect)) {
            line.color=Color.argb(155,225,235,245); line.strokeWidth=maxOf(1f,w/800f)
            cv.drawRoundRect(r,gw*0.12f,gw*0.12f,line)
        }
        label("⚙",gearRect.centerX(),gearRect.centerY()+gw*0.19f,gw*0.65f,Color.WHITE,gw*0.9f)
        label("◫",splitRect.centerX(),splitRect.centerY()+gw*0.19f,gw*0.65f,Color.WHITE,gw*0.9f)
        val msg=sn?.msg.orEmpty()
        if(msg.isNotBlank()) label(msg,w/2,top*1.22f,top*0.14f,Color.WHITE,w*0.9f)
        if(sn!=null && sn.camLive && sn.level>=2 && sn.ttc!=null) label("TTC %.1f s".format(sn.ttc),w/2,top*1.43f,top*0.19f,red,w*0.6f)
        txt.textAlign=Paint.Align.LEFT
    }

    private fun drawTop(cv: Canvas, sn: Snap?, u0: Float) {
        val top = 2.2f * u0
        val u = u0 * signScale   // ca khoi trai (so, bien, chu) phong theo cai dat
        // goc trai kieu clip demo: so lon = khoang cach xe truoc, duoi la toc do/lech lan va dong trang thai
        val x = 2f * u0
        val lead = sn?.leadM
        val red = Color.rgb(255, 84, 104); val yel = Color.rgb(255, 210, 63)
        val leadCol = when { sn == null || lead == null -> Color.WHITE; sn.level >= 2 -> red; sn.level == 1 -> yel; else -> Color.rgb(71, 224, 138) }
        txt.textAlign = Paint.Align.LEFT
        txt.setShadowLayer(0.8f * u, 0f, 0.2f * u, Color.argb(170, 0, 0, 0))
        txt.color = leadCol; txt.textSize = 6.6f * u; txt.typeface = fBold
        val numT = if (lead != null && !calib) "%02d".format(lead.roundToInt()) else "--"
        cv.drawText(numT, x, top + 5.6f * u, txt)
        // bien toc do (19/11, nguoi dung chot): canh ngang so khoang cach, cao bang chu so, chu nguon ben canh cung co chu dong duoi
        val numB = Rect(); txt.getTextBounds("0", 0, 1, numB)
        val numTop = top + 5.6f * u + numB.top; val numH = -numB.top.toFloat()
        val lim = sn?.limit
        if (sn != null && lim != null && !calib) {
            val sx = x + maxOf(txt.measureText(numT), txt.measureText("00")) + 1.2f * u
            txt.clearShadowLayer()   // so trong bien = den thuan nhu bien that, bo bong/mo
            drawSpeed(cv, lim, sx + numH / 2, numTop + numH / 2, numH)
            txt.setShadowLayer(0.8f * u, 0f, 0.2f * u, Color.argb(170, 0, 0, 0))   // tra lai bong cho chu ben canh
            txt.typeface = fSemi; txt.textSize = 1.5f * u; txt.textAlign = Paint.Align.LEFT
            val cx = sx + numH + 0.8f * u
            val why = sn.limitWhy
            val (l1, l2) = when { sn.over -> "VƯỢT" to "TỐC ĐỘ"; why != null -> "giới hạn" to "tốc độ"; sn.limitSrc != null -> "tối đa" to "· ${sn.limitSrc}"; else -> "tốc độ" to "tối đa" }
            txt.color = if (sn.over) red else Color.WHITE
            cv.drawText(l1, cx, numTop + numH * 0.42f, txt)
            txt.color = if (sn.over) red else if (sn.limitSrc != null || why != null) Color.rgb(150, 200, 255) else Color.WHITE
            cv.drawText(l2, cx, numTop + numH * 0.42f + 1.9f * u, txt)
        }
        txt.typeface = fSemi; txt.textSize = 1.5f * u; txt.color = Color.WHITE
        val kind = if (lead != null && SystemClock.elapsedRealtime() - kindAt < 4000) kindTxt else null
        val sub = when {
            lead == null || calib -> "m · chưa thấy xe trước"   // thong bao xe do/may nong da dua xuong duoi dong trang thai AI
            sn.level >= 1 -> "m · ${kind ?: "tối thiểu"} ${if (kind != null) "· tối thiểu " else ""}${Op.safeDist(sn.vKmh).roundToInt()} m" + (sn.ttc?.let { " · %.1f s".format(it) } ?: "")
            else -> "m · ${kind ?: "xe trước"}"
        }
        cv.drawText(sub, x, top + 7.6f * u, txt)
        val off = sn?.offCm
        val offTxt = when { off == null || calib -> "lệch làn --"; abs(off) < 5 -> "giữa làn"; off > 0 -> "lệch trái $off cm"; else -> "lệch phải ${-off} cm" }
        txt.color = if (sn != null && sn.ldw != '-') red else Color.rgb(120, 200, 255)
        cv.drawText("${sn?.vKmh?.roundToInt() ?: 0} km/h · $offTxt", x, top + 9.6f * u, txt)
        // 23/11 toi: icon camera + nguon (70Mai / Sinjet / Phone) + kieu ket noi; xanh = dang co hinh, cam = dang noi
        val tag = sn?.camTag ?: ""
        if (tag.isNotEmpty()) {
            val live = sn?.camLive == true
            val col = if (live) Color.rgb(71, 224, 138) else Color.rgb(255, 176, 64)
            val cy = top + 11.15f * u; val iw = 1.7f * u; val ih = 1.15f * u
            fill.color = col
            cv.drawRoundRect(RectF(x, cy - ih / 2, x + iw, cy + ih / 2), 0.25f * u, 0.25f * u, fill)
            cv.drawRect(x + iw * 0.3f, cy - ih / 2 - 0.25f * u, x + iw * 0.62f, cy - ih / 2 + 0.05f * u, fill)
            fill.color = Color.argb(230, 15, 20, 28); cv.drawCircle(x + iw / 2, cy, ih * 0.3f, fill)
            txt.color = col
            cv.drawText(if (live) tag else "$tag · đang nối", x + iw + 0.6f * u, top + 11.6f * u, txt)
        }
        txt.clearShadowLayer()
        // 2 dong log (trang thai AI + thong bao) dua len GIUA-TREN, can giua man, ngang hang bien/chip.
        // Nam gon giua bien (trai) va cum chip (phai); dai qua thi nen chu (textScaleX) cho vua, khong de len.
        val cx0 = width / 2f
        val maxW = width * 0.5f
        val st = sn?.stat ?: ""   // dong test AI; AdasService chi dat khi bat "Hien so lieu" (Ky thuat)
        var yCur = top + 0.7f * u
        if (st.isNotEmpty()) {
            txt.typeface = fSemi; txt.textSize = 1.25f * u; txt.textScaleX = 1f; txt.textAlign = Paint.Align.CENTER
            // Dai hon khe giua -> XUONG 2 DONG (cat o " · " gan giua), de doc, KHONG nen chu cho bo hep.
            val lines = if (txt.measureText(st) <= maxW) listOf(st) else {
                val parts = st.split(" · ")
                if (parts.size < 2) listOf(st) else {
                    val mid = st.length / 2; var best = 1; var bestD = Int.MAX_VALUE; var acc = 0
                    for (i in 0 until parts.size - 1) { acc += parts[i].length + 3; val d = abs(acc - mid); if (d < bestD) { bestD = d; best = i + 1 } }
                    listOf(parts.subList(0, best).joinToString(" · "), parts.subList(best, parts.size).joinToString(" · "))
                }
            }
            var wmax = 0f; for (ln in lines) wmax = maxOf(wmax, txt.measureText(ln))
            if (wmax > maxW) { txt.textScaleX = maxW / wmax; wmax = maxW }
            val lh = 1.75f * u; val boxH = lines.size * lh + 0.5f * u
            fill.color = Color.argb(140, 0, 0, 0)
            cv.drawRoundRect(RectF(cx0 - wmax / 2 - 0.8f * u, yCur, cx0 + wmax / 2 + 0.8f * u, yCur + boxH), 0.8f * u, 0.8f * u, fill)
            txt.color = Color.argb(238, 255, 255, 255)
            for ((i, ln) in lines.withIndex()) cv.drawText(ln, cx0, yCur + 1.35f * u + i * lh, txt)
            txt.textScaleX = 1f; yCur += boxH + 0.3f * u
        }
        // dong thong bao trang thai (xe do / may nong / dang hieu chinh...) nam duoi dong test (hoac len tren khi tat test)
        val msg = sn?.msg ?: ""
        if (msg.isNotEmpty()) {
            txt.typeface = fBold; txt.textSize = 1.3f * u; txt.textScaleX = 1f; txt.textAlign = Paint.Align.CENTER
            val tw = txt.measureText(msg); if (tw > maxW) txt.textScaleX = maxW / tw
            val mw = minOf(tw, maxW) + 1.6f * u
            fill.color = Color.argb(170, 150, 24, 24)
            cv.drawRoundRect(RectF(cx0 - mw / 2, yCur, cx0 + mw / 2, yCur + 1.9f * u), 0.9f * u, 0.9f * u, fill)
            txt.color = Color.argb(245, 255, 226, 160)
            cv.drawText(msg, cx0, yCur + 1.45f * u, txt); txt.textScaleX = 1f; txt.typeface = fSemi
        }
        txt.textAlign = Paint.Align.LEFT

        // chip ben phai: [cai dat] [LAN] [HUD]  — nut Cai dat to, vung cham rong de bam khi lai
        var xr = width - 2f * u0
        val gw = 4.6f * u0      // 23/11: nut to hon ~30% (bam khi lai)
        val gh = 4.0f * u0
        gearRect.set(xr - gw, top, xr, top + gh)
        gearHit.set(gearRect.left - 1.4f * u0, gearRect.top - 1.4f * u0, gearRect.right + 1.4f * u0, gearRect.bottom + 1.4f * u0)
        fill.color = Color.argb(190, 20, 27, 37); cv.drawRoundRect(gearRect, 1.2f * u0, 1.2f * u0, fill)
        txt.textAlign = Paint.Align.CENTER; txt.color = Color.WHITE; txt.textSize = 2.1f * u0
        txt.textSize = 2.7f * u0
        cv.drawText("⚙", gearRect.centerX(), gearRect.centerY() + 0.92f * u0, txt)
        xr -= gw + 0.6f * u0
        val bothLanes = sn?.out?.let { it.laneProb[1] > 0.5f && it.laneProb[2] > 0.5f } ?: false
        val lanBg = when { sn != null && sn.ldw != '-' -> Color.argb(220, 220, 50, 60); bothLanes -> Color.argb(200, 30, 158, 90); else -> Color.argb(140, 90, 96, 104) }
        xr -= chip(cv, xr, top + 0.7f * u0, u0, "LANE", null, lanBg) + 0.6f * u0
        val hudOk = sn?.hudOk == true
        xr -= chip(cv, xr, top + 0.7f * u0, u0, "HUD", if (hudOk) Color.rgb(71, 224, 138) else Color.rgb(150, 150, 150), Color.argb(140, 18, 24, 32)) + 0.6f * u0
        // nut chia doi man (camera | ban do): o vuong, dang bat thi to mau xanh
        splitRect.set(xr - gw, top, xr, top + gh)
        splitHit.set(splitRect.left - 1.4f * u0, splitRect.top - 1.4f * u0, splitRect.right + 1.4f * u0, splitRect.bottom + 1.4f * u0)
        fill.color = if (split) Color.argb(220, 30, 158, 90) else Color.argb(190, 20, 27, 37)
        cv.drawRoundRect(splitRect, 1.2f * u0, 1.2f * u0, fill)
        txt.textAlign = Paint.Align.CENTER; txt.color = Color.WHITE; txt.textSize = 2.7f * u0
        cv.drawText("◫", splitRect.centerX(), splitRect.centerY() + 0.92f * u0, txt)
        txt.textAlign = Paint.Align.LEFT
    }

    /** Hinh bien mau (assets/bien/<lop>.png, ve tu SVG MIT @road-signs/vn); 17 = khung bien toc do trong. */
    private val icons = HashMap<Int, Bitmap?>()
    private fun icon(cls: Int): Bitmap? = icons.getOrPut(cls) {
        try { context.assets.open("bien/$cls.png").use { android.graphics.BitmapFactory.decodeStream(it) } } catch (_: Exception) { null }
    }

    /** Ve bien toc do: khung mau + so (chu dam, hep nhu bien that). */
    private fun drawSpeed(cv: Canvas, v: Int, cx: Float, cy: Float, d: Float) {
        val b = icon(SignDet.SPEED)
        if (b != null) cv.drawBitmap(b, null, RectF(cx - d / 2, cy - d / 2, cx + d / 2, cy + d / 2), bmpPaint)
        else { fill.color = Color.WHITE; cv.drawCircle(cx, cy, d / 2, fill)
            line.color = Color.rgb(240, 10, 10); line.strokeWidth = d * 0.14f; cv.drawCircle(cx, cy, d * 0.43f, line) }
        val t = "$v"
        txt.textAlign = Paint.Align.CENTER; txt.color = Color.BLACK; txt.textSize = d * 0.52f; txt.typeface = fBold
        txt.textScaleX = 1f; val w = txt.measureText(t); val maxW = d * (if (t.length >= 3) 0.6f else 0.5f)
        if (w > maxW) txt.textScaleX = maxW / w
        cv.drawText(t, cx, cy + d * 0.185f, txt); txt.textScaleX = 1f; txt.typeface = fSemi
    }

    /** Cot bien ben phai (kieu PiP VietMap): bien toc do / bien vua qua (hinh mau) + bien phu (anh that). */
    /** Den giao thong: khung den + bang dem tren anh (lan quet moi) va the giua-tren: 3 bong, ten den, so giay lon cung mau. */
    private fun drawTLight(cv: Canvas, sn: Snap, u: Float) {
        val col = sn.tl ?: return
        val c = when (col) { 'R' -> Color.rgb(255, 59, 48); 'Y' -> Color.rgb(255, 204, 0); else -> Color.rgb(48, 209, 88) }
        val lamps = sn.tlLamps
        if (lamps != null && (frame != null || glFrame)) {
            val sw = imgW * s; val sh = imgH * s
            line.style = Paint.Style.STROKE
            for (l in lamps) {
                line.strokeWidth = 0.35f * u
                line.color = when (l.col) { 'R' -> Color.rgb(255, 59, 48); 'Y' -> Color.rgb(255, 204, 0); else -> Color.rgb(48, 209, 88) }
                cv.drawRect(ox + l.x1 * sw, oy + l.y1 * sh, ox + l.x2 * sw, oy + l.y2 * sh, line)
                if (l.sec != null && l.cx2 > l.cx1) { line.color = Color.WHITE; line.strokeWidth = 0.25f * u; cv.drawRect(ox + l.cx1 * sw - 0.3f * u, oy + l.cy1 * sh - 0.3f * u, ox + l.cx2 * sw + 0.3f * u, oy + l.cy2 * sh + 0.3f * u, line) }
            }
        }
        // the giua-tren, duoi 2 dong log
        val sec = sn.tlSec
        // 24/11: den tron do/vang nhung co MUI TEN XANH -> bao huong duoc di (mau xanh), so dem van la cua den tron
        val go = if (col != 'G') sn.tlGo else ""
        val goTxt = when {
            go.isEmpty() -> null
            'U' in go -> "ĐƯỢC ĐI THẲNG" + (if ('L' in go) " · RẼ TRÁI" else "") + (if ('R' in go) " · RẼ PHẢI" else "")
            'L' in go && 'R' in go -> "ĐƯỢC RẼ TRÁI · PHẢI"
            'L' in go -> "ĐƯỢC RẼ TRÁI"
            else -> "ĐƯỢC RẼ PHẢI"
        }
        val green = Color.rgb(48, 209, 88)
        val w = if (goTxt != null) 27f * u else 21f * u; val hgt = 7f * u; val x0 = width / 2f - w / 2; val y0 = 6.8f * u
        fill.color = Color.argb(215, 10, 12, 16); cv.drawRoundRect(x0, y0, x0 + w, y0 + hgt, 1.5f * u, 1.5f * u, fill)
        for ((i, k) in "RYG".withIndex()) {
            fill.color = if (k == col) c else if (k == 'G' && goTxt != null) green else Color.rgb(55, 58, 64)
            val cy = y0 + 1.45f * u + i * 2.05f * u
            if (k == 'G' && goTxt != null) {   // bong xanh ve hinh mui ten huong duoc di
                val d = if ('U' in go) 'U' else go[0]
                val r0 = 0.9f * u; val cx = x0 + 2.4f * u
                val p = android.graphics.Path()
                when (d) {
                    'U' -> { p.moveTo(cx, cy - r0); p.lineTo(cx + r0, cy); p.lineTo(cx + 0.35f * r0, cy); p.lineTo(cx + 0.35f * r0, cy + r0); p.lineTo(cx - 0.35f * r0, cy + r0); p.lineTo(cx - 0.35f * r0, cy); p.lineTo(cx - r0, cy) }
                    'L' -> { p.moveTo(cx - r0, cy); p.lineTo(cx, cy - r0); p.lineTo(cx, cy - 0.35f * r0); p.lineTo(cx + r0, cy - 0.35f * r0); p.lineTo(cx + r0, cy + 0.35f * r0); p.lineTo(cx, cy + 0.35f * r0); p.lineTo(cx, cy + r0) }
                    else -> { p.moveTo(cx + r0, cy); p.lineTo(cx, cy - r0); p.lineTo(cx, cy - 0.35f * r0); p.lineTo(cx - r0, cy - 0.35f * r0); p.lineTo(cx - r0, cy + 0.35f * r0); p.lineTo(cx, cy + 0.35f * r0); p.lineTo(cx, cy + r0) }
                }
                p.close(); cv.drawPath(p, fill)
            } else cv.drawCircle(x0 + 2.4f * u, cy, 0.85f * u, fill)
        }
        txt.clearShadowLayer(); txt.textAlign = Paint.Align.LEFT
        txt.typeface = fBold; txt.textSize = 1.7f * u; txt.color = if (goTxt != null) green else c
        cv.drawText(goTxt ?: when (col) { 'R' -> "ĐÈN ĐỎ"; 'Y' -> "ĐÈN VÀNG"; else -> "ĐÈN XANH" }, x0 + 4.6f * u, y0 + 2.7f * u, txt)
        txt.typeface = fSemi; txt.textSize = 1.3f * u; txt.color = Color.rgb(200, 200, 205)
        val l2 = if (goTxt != null) "đèn tròn ${if (col == 'R') "đỏ" else "vàng"}${if (sec != null) " · còn" else ""}" else if (sec != null) "còn" else "chưa thấy số đếm"
        cv.drawText(l2, x0 + 4.6f * u, y0 + 5.0f * u, txt)
        if (sec != null) {
            txt.typeface = fBold; txt.textSize = 5.2f * u; txt.color = c; txt.textAlign = Paint.Align.RIGHT
            cv.drawText("$sec", x0 + w - 1.4f * u, y0 + 5.6f * u, txt)
            txt.textAlign = Paint.Align.LEFT
        }
    }

    private fun drawSigns(cv: Canvas, sn: Snap, u: Float) {
        // cot doc ben phai, to hon ban dau (11u ngang); thieu cho (ban do goc che) thi thu nho dan, toi thieu bo the camera roi the bien
        val x1 = width - 2f * u; val top = if(split) 5.6f*u else 2.5f*u+minOf(9f*u,height*0.21f)
        val lim: Int? = null   // bien toc do da dua len goc trai (drawTop)
        val sg0: SignDet.Hit? = null // primary sign now in digital row
        val av = avoid()
        val bottom = if (av != null && av.left < x1 && av.right > x1 - 11f * u * signScale && av.top > top) av.top - 0.6f * u else height - 2f * u
        fun need(sg: SignDet.Hit?, cam: Boolean): Float = (if (lim != null) 7.5f else 0f) +
            (if (sg != null) 7.8f + (if (sg.aux != null) 2.8f else 0f) + 0.5f else 0f) + (if (cam) 3.6f else 0f)
        var sg = sg0; var cam = sn.camType != null
        var q = minOf(1.4f * u * signScale, (bottom - top) / maxOf(1f, need(sg, cam)))
        if (q < 0.85f * u && cam) { cam = false; q = minOf(1.4f * u * signScale, (bottom - top) / maxOf(1f, need(sg, cam))) }
        if (q < 0.85f * u && sg != null) { sg = null; q = minOf(1.4f * u * signScale, (bottom - top) / maxOf(1f, need(sg, cam))) }
        if (q < 0.7f * u) return
        val cw = 8f * q; val x0 = x1 - cw
        var y = top
        if (lim != null) {
            val h = 7f * q
            fill.color = Color.argb(170, 10, 14, 22); cv.drawRoundRect(RectF(x0, y, x1, y + h), 1.2f * q, 1.2f * q, fill)
            val cx = (x0 + x1) / 2
            drawSpeed(cv, lim, cx, y + 3.3f * q, 5.6f * q)
            txt.textAlign = Paint.Align.CENTER; txt.textSize = 1.05f * q; txt.color = if (sn.over) Color.rgb(255, 84, 104) else Color.WHITE
            val why = sn.limitWhy
            if (why != null && !sn.over) { txt.textSize = 0.85f * q; txt.color = Color.rgb(170, 205, 255) }
            val cap = if (sn.over) "VƯỢT TỐC ĐỘ" else if (why != null) "giới hạn tốc độ" else if (sn.limitSrc != null) "tối đa · ${sn.limitSrc}" else "tốc độ tối đa"
            cv.drawText(cap, cx, y + h - 0.45f * q, txt)
            y += h + 0.5f * q
        }
        if (sg != null) y = drawSignCard(cv, sg, x0, x1, y, q) + 0.5f * q
        if (cam) drawCam(cv, sn, x0, x1, y, q)
    }

    /** The camera (tu HUD: Waze/GOFA): cham cam + ten + met con lai. */
    private fun drawCam(cv: Canvas, sn: Snap, x0: Float, x1: Float, y: Float, u: Float) {
        val t = sn.camType ?: return
        val h = 3.6f * u
        txt.setShadowLayer(0.6f * u, 0f, 0.15f * u, Color.argb(200, 0, 0, 0))
        val r = 1.2f * u; val cx = x0 + 0.7f * u + r; val cy = y + h / 2
        fill.color = Color.rgb(255, 138, 61); cv.drawCircle(cx, cy, r, fill)
        txt.textAlign = Paint.Align.CENTER; txt.color = Color.rgb(20, 20, 20); txt.textSize = 0.65f * u; txt.typeface = fBold
        cv.drawText("CAM", cx, cy + 0.23f * u, txt); txt.typeface = fSemi
        txt.textAlign = Paint.Align.LEFT; txt.color = Color.WHITE; txt.textSize = 0.8f * u
        val tx = cx + r + 0.5f * u
        cv.drawText(CamDb.name(t).removePrefix("CAM ").removePrefix("camera "), tx, y + 1.45f * u, txt)   // da co cham CAM: bo chu CAM cho gon
        txt.color = Color.rgb(255, 138, 61); txt.textSize = 1.2f * u; txt.typeface = fBold
        cv.drawText(sn.camM?.let { "$it m" } ?: "phía trước", tx, y + 2.95f * u, txt); txt.typeface = fSemi
        txt.clearShadowLayer()
    }

    /** The bien vua qua (hinh mau) + bien phu; tra ve day the. */
    private fun drawSignCard(cv: Canvas, sg: SignDet.Hit, x0: Float, x1: Float, y: Float, u: Float): Float {
        val cw = x1 - x0
        val img = 5.4f * u
        val auxH = sg.aux?.let { minOf(2.6f * u, (cw - 1f * u) * it.height / it.width) } ?: 0f
        val h = img + auxH + 2.4f * u   // nen trong suot (19/11): chi bong cho chu
        val cx = (x0 + x1) / 2
        val ic = if (sg.cls == SignDet.SPEED) null else icon(sg.cls)
        val bh: Float
        if (sg.cls == SignDet.SPEED && sg.value != null) { drawSpeed(cv, sg.value, cx, y + 0.5f * u + img / 2, img); bh = img }
        else { val b = ic ?: sg.crop; val k = minOf(img / b.height, (cw - 1f * u) / b.width)
            val bw = b.width * k; bh = b.height * k
            cv.drawBitmap(b, null, RectF(cx - bw / 2, y + 0.5f * u, cx + bw / 2, y + 0.5f * u + bh), bmpPaint) }
        var yy = y + 0.5f * u + bh + 0.3f * u
        sg.aux?.let { a -> val ak = minOf(auxH / a.height, (cw - 1f * u) / a.width); val aw = a.width * ak; val ah = a.height * ak
            cv.drawBitmap(a, null, RectF(cx - aw / 2, yy, cx + aw / 2, yy + ah), bmpPaint); yy += ah + 0.2f * u }
        txt.textAlign = Paint.Align.CENTER; txt.color = Color.rgb(255, 210, 63); txt.textSize = 0.95f * u
        txt.setShadowLayer(0.6f * u, 0f, 0.15f * u, Color.argb(220, 0, 0, 0))
        val name = SignDet.NAME[sg.cls]
        cv.drawText(if (txt.measureText(name) > cw - 0.6f * u) name.take(16) + "…" else name, cx, minOf(yy + 1.2f * u, y + h - 0.4f * u), txt)
        txt.clearShadowLayer()
        return y + h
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
        // DUOI HUD cho de nhin (user 22/11): neo day man, le trai, cach day 1u.
        val y0 = height - boxH - 1f * u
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
        // thong bao trang thai (msg) da ve o giua-tren trong drawTop -> bo pill trung o day.
        if (sn.over && !forBox) pill(cv, "Vượt tốc độ ${sn.limit} km/h", width / 2f, height - 4f * u, u)
    }

    /** PiP tren man 3D: vien canh bao + 1 dong trang thai ngan (vd loi camera) vua khung; con lai man 3D da hien. */
    private fun drawPip(cv: Canvas, sn: Snap?) {
        val u = width / 100f * 2.4f
        if (sn != null) {
            if (sn.level >= 2) { line.color = Color.argb(230, 240, 50, 60); line.strokeWidth = 0.5f * u; cv.drawRect(0f, 0f, width.toFloat(), height.toFloat(), line) }
            if (sn.ldw != '-') { fill.color = Color.argb(220, 240, 50, 60); val w = 0.6f * u
                if (sn.ldw == 'L') cv.drawRect(0f, 0f, w, height.toFloat(), fill) else cv.drawRect(width - w, 0f, width.toFloat(), height.toFloat(), fill) }
        }
        val msg = sn?.msg ?: ""
        if (msg.isNotEmpty()) {
            txt.typeface = fBold; txt.textSize = 1.0f * u; txt.textAlign = Paint.Align.CENTER; txt.textScaleX = 1f
            val maxW = width - 1.2f * u; val tw = txt.measureText(msg); if (tw > maxW) txt.textScaleX = maxW / tw
            val mw = minOf(tw, maxW) + 0.8f * u; val y0 = height - 1.9f * u
            fill.color = Color.argb(190, 150, 24, 24)
            cv.drawRoundRect(RectF(width / 2f - mw / 2, y0, width / 2f + mw / 2, y0 + 1.5f * u), 0.6f * u, 0.6f * u, fill)
            txt.color = Color.argb(245, 255, 226, 160); cv.drawText(msg, width / 2f, y0 + 1.12f * u, txt)
            txt.textScaleX = 1f; txt.typeface = fSemi; txt.textAlign = Paint.Align.LEFT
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
        if (pip) {   // PiP: ca khung = 1 nut doi cho camera <-> 3D
            if (e.action == MotionEvent.ACTION_DOWN) { tapX = e.x; tapY = e.y; return onTap != null }
            val t = onTap
            if (e.action == MotionEvent.ACTION_UP && t != null && Math.hypot((e.x - tapX).toDouble(), (e.y - tapY).toDouble()) < 24 * resources.displayMetrics.density) t()
            return true
        }
        if (e.action == MotionEvent.ACTION_DOWN) { tapX = e.x; tapY = e.y; return gearHit.contains(e.x, e.y) || splitHit.contains(e.x, e.y) || onTap != null }
        if (e.action == MotionEvent.ACTION_UP) {
            if (gearHit.contains(e.x, e.y)) { onGear(); return true }
            if (splitHit.contains(e.x, e.y)) { onSplit(); return true }
            val t = onTap
            if (t != null && Math.hypot((e.x - tapX).toDouble(), (e.y - tapY).toDouble()) < 24 * resources.displayMetrics.density) { t(); return true }
        }
        return false
    }
}
