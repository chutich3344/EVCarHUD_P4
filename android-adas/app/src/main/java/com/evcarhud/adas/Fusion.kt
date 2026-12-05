package com.evcarhud.adas

import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * CORE 2D (03/12/2026): ket hop YOLO (VehDet, toan khung) + openpilot (vach, duong di, xe truoc).
 * KHONG dung API Android -> chay duoc ca tren JVM (harness benchmark 5 video Record 02-03/12).
 *
 *  - Theo vet kieu ByteTrack: hop diem cao noi truoc, hop diem thap (0,2-0,45) chi de NOI TIEP vet cu, giu vet 1 s.
 *  - Moi vet chieu chan hop xuong mat duong -> X (m, truoc), Y (m, phai), loc alpha-beta ra van toc tuong doi.
 *  - Hanh lang xe minh = duong di openpilot (da lam muot) / tam 2 vach / cong theo toc do quay.
 *  - Xe truoc = vet gan nhat nam trong hanh lang, co tre (khong nhay muc tieu); khop voi xe truoc openpilot thi lay cu ly openpilot.
 *  - Su kien: xe chen ngang (cut-in), xe truoc tach lan (cut-out), phuong tien cat ngang giao lo, xe nguoc chieu.
 *  - Vach / mep duong / duong di: chi ve doan du tin cay (do lech chuan openpilot), an het khi giao lo thieu du lieu.
 */
class Fusion {
    class Box(val cls: Int, val conf: Float, val x1: Float, val y1: Float, val x2: Float, val y2: Float)

    class Trk(val id: Int, var cls: Int) {
        var conf = 0f
        var x1 = 0f; var y1 = 0f; var x2 = 0f; var y2 = 0f
        var dx1 = 0f; var dy1 = 0f; var dx2 = 0f; var dy2 = 0f    // van toc hop (ti le anh / s)
        var hits = 0; var miss = 0; var bornAt = 0L; var seenAt = 0L; var updAt = 0L
        // the gioi (so voi xe minh): X truoc, Y phai
        var wOk = false; var X = 0f; var Y = 0f; var vX = 0f; var vY = 0f; var yl = 0f; var yr = 0f; var wN = 0
        var role = 0                   // ROLE_*
        var inPath = false; var gap = 99f; var side = 0
        var opX = Float.NaN            // cu ly openpilot khi vet nay la xe truoc openpilot
        var cutN = 0                   // so lan lien tiep dat dieu kien chen ngang
        var cutAt = 0L                 // seenAt cua lan YOLO da dem cutN (review Codex 05/12: chi dem lan phat hien MOI)
        var sideAt = 0L                // lan cuoi bi xep cat ngang / nguoc chieu (04/12: khong cho lam xe truoc ngay sau do)
        var oAt = -99999L              // lan cuoi vet nay la xe truoc do bang openpilot (O/F)
        var kOp = 1f; var kAt = -99999L // 04/12: ti le cu ly openpilot / YOLO cua RIENG vet nay (giao lo d1: cung 1 xe lat O 18 m <-> Y 10 m)
        val confirmed get() = hits >= 2
        val isVeh get() = cls != 0
        fun cx() = (x1 + x2) / 2
        /** Cu ly toi duoi xe (can sau): chan hop = cho banh cham dat, nam truoc can sau ~0,8 m (xe con) -> tru di de cung thuoc do openpilot. */
        fun bumper() = X - when (cls) { 5, 7 -> 1.0f; 2 -> 0.8f; 1, 3 -> 0.3f; else -> 0f }
        /** Ban sao dung yen cho giao dien (luong YOLO van sua vet goc). */
        fun snap(): Trk = Trk(id, cls).also { c ->
            c.conf = conf; c.x1 = x1; c.y1 = y1; c.x2 = x2; c.y2 = y2; c.hits = hits; c.wOk = wOk; c.X = X; c.Y = Y; c.vX = vX; c.vY = vY
            c.yl = yl; c.yr = yr; c.wN = wN; c.role = role; c.inPath = inPath; c.gap = gap; c.side = side; c.opX = opX
        }
    }

    /** Ket qua 1 lan quyet dinh (luong AI) - doc tu giao dien. */
    class Res {
        var tracks: List<Trk> = emptyList()
        var leadId = -1
        var leadM: Float? = null
        var leadV: Float? = null       // van toc tuong doi (m/s, am = dang lai gan)
        var leadSrc = '-'              // O openpilot, Y YOLO, F ca hai khop nhau
        var leadCls = -1
        var cutIn: Trk? = null
        var cross = 0                  // so phuong tien cat ngang gan (< 40 m)
        var detAge = -1L               // tuoi lan YOLO dung de quyet dinh (ms), tinh luc decide
        var at = 0L                    // luc decide (elapsedRealtime, cung mien voi khung cam Wi-Fi / VehDet)
        var detAt = 0L                 // moc khung cua lan YOLO moi nhat (elapsedRealtime); UI tinh tuoi LUC VE
        /** Tuoi that luc dung (ve / gui HUD), khong dung detAge da dong bang luc decide. */
        fun detAgeAt(now: Long) = if (detAt > 0) now - detAt else -1L
        // ve: cu ly toi da tin duoc cua 4 vach, 2 mep duong, duong di (0 = an)
        val laneMax = FloatArray(4); val edgeMax = FloatArray(2); var pathMax = 0f
        var junction = false
        val planY = FloatArray(Op.N); val planZ = FloatArray(Op.N); val planX = FloatArray(Op.N); var planOk = false
        var events = ""
    }

    // ---------------- cau hinh ----------------
    var camH = 1.22f
    /** Mep tren taplo / capo (ti le chieu cao anh): hop nam trong vung nay la phan chieu kinh / capo, bo. */
    var hood = 0.92f
    private var nextId = 1
    private val trks = ArrayList<Trk>()
    private var lastDetAt = 0L
    @Volatile var res = Res(); private set

    // thong ke (P2): so vet da tao / mat giua chung (khong ra khoi khung) / doi muc tieu xe truoc
    var nNew = 0; var nLost = 0; var nLeadSw = 0; var nCut = 0; var nCross = 0; var nDet = 0
    var dPitch = 0f; private set      // uoc luong lech cui (so cu ly openpilot) - chi ghi log de hieu chinh 70mai
    /** 03/12: thu tu khop dPitch tren 3 video -> dao dau (+0,04 / -0,05) do can xe / cu ly gan: CHUA ap dung, chi bao cao. */
    var applyPitch = false
    private val dpBuf = FloatArray(41); private var dpN = 0; private var dpI = 0

    // ---------------- duong di lam muot ----------------
    private val sPlanY = FloatArray(Op.N); private val sPlanZ = FloatArray(Op.N); private var sPlanOk = false; private var sPlanAt = 0L

    // ---------------- lua chon xe truoc ----------------
    private var leadId = -1; private var leadSince = 0L; private var candId = -1; private var candN = 0
    private var leadF = Float.NaN; private var leadVf = 0f; private var leadFAt = 0L; private var leadFId = -2
    private var cutId = -1; private var cutUntil = 0L
    private var matchId = -1; private var matchAt = 0L; private var yCandId = -1; private var yCandN = 0
    private var yCandAt = 0L; private var candAt = 0L   // seenAt da dem (review Codex 05/12: chi dem lan YOLO MOI, op 10 Hz dung lai cung 1 quan sat)
    private var jumpN = 0; private var jumpTo = 0f; private var leadSeenAt = 0L; private var leadSrcF = '-'

    /** Cap nhat theo vet voi 1 lan YOLO. tMs: moc chup khung. vEgo m/s, yawRate rad/s (pose openpilot). */
    fun onDets(raw: List<Box>, tMs: Long, cam: Op.Cam?, o: Op.Out?, vEgo: Float, yawRate: Float) {
        nDet++
        // bo nguoi ngoi tren xe may / xe dap (nguoi chong len hop xe 2 banh)
        val two = raw.filter { (it.cls == 3 || it.cls == 1) && it.conf >= 0.3f }
        val dets = raw.filter { b ->
            b.x2 > b.x1 && b.y2 > b.y1 && !(b.cls == 0 && two.any { m -> riding(b, m) }) &&
                // 02/12 19:31: dem, capo / taplo phan chieu bi nhan la "o to" sat dau xe (2-3 m) -> bo hop nam trong vung capo
                b.y1 < hood - 0.1f && !(b.y2 > 0.97f && b.x2 - b.x1 > 0.3f)
        }
        val dt = if (lastDetAt == 0L) 0.25f else ((tMs - lastDetAt) / 1000f).coerceIn(0.03f, 1.5f)
        lastDetAt = tMs
        // du doan
        for (t in trks) { t.x1 += t.dx1 * dt; t.x2 += t.dx2 * dt; t.y1 += t.dy1 * dt; t.y2 += t.dy2 * dt }
        val hi = dets.filter { it.conf >= HI }; val lo = dets.filter { it.conf < HI && it.conf >= LO }
        val used = HashSet<Trk>()
        val usedHi = BooleanArray(hi.size)
        assoc(hi, trks, used, usedHi, 0.2f, tMs, dt, true)
        val usedLo = BooleanArray(lo.size)
        assoc(lo, trks.filter { it !in used }, used, usedLo, 0.3f, tMs, dt, false)
        // vet khong khop
        val it = trks.iterator()
        while (it.hasNext()) {
            val t = it.next()
            if (t in used) continue
            t.miss++
            if (tMs - t.seenAt > KEEP_MS || (!t.confirmed && t.miss >= 2)) {
                if (t.hits >= 3 && t.cx() in 0.15f..0.85f && t.y2 < 0.97f && (t.x2 - t.x1) < 0.4f) nLost++
                it.remove()
            }
        }
        // vet moi
        for ((i, b) in hi.withIndex()) if (!usedHi[i] && b.conf >= NEW) {
            val t = Trk(nextId++, b.cls); t.conf = b.conf; t.x1 = b.x1; t.y1 = b.y1; t.x2 = b.x2; t.y2 = b.y2
            t.hits = 1; t.bornAt = tMs; t.seenAt = tMs; t.updAt = tMs; trks += t; nNew++
        }
        if (cam != null) for (t in trks) world(t, cam, o, dt, yawRate, tMs)
    }

    private fun riding(p: Box, m: Box): Boolean {
        val pcx = (p.x1 + p.x2) / 2
        return pcx > m.x1 && pcx < m.x2 && p.y2 > m.y1 && p.y2 < m.y2 + 0.25f * (m.y2 - m.y1) && p.y1 < m.y1
    }

    private fun assoc(ds: List<Box>, ts: List<Trk>, used: HashSet<Trk>, usedD: BooleanArray, minIou: Float, tMs: Long, dt: Float, hiStage: Boolean) {
        if (ds.isEmpty() || ts.isEmpty()) return
        val pairs = ArrayList<Triple<Float, Int, Trk>>()
        for ((i, d) in ds.withIndex()) for (t in ts) {
            if (t in used) continue
            var s = iou(d, t)
            if (s < minIou) {
                // 4 lan/giay: xe may sat ben chay ngang nhanh -> IoU 0; cho noi theo khoang cach tam neu cung co
                val w = max(d.x2 - d.x1, t.x2 - t.x1); val h = max(d.y2 - d.y1, t.y2 - t.y1)
                val dc = hypot(((d.x1 + d.x2) - (t.x1 + t.x2)) / 2 / w, ((d.y1 + d.y2) - (t.y1 + t.y2)) / 2 / h)
                val ra = ((d.x2 - d.x1) * (d.y2 - d.y1)) / max(1e-6f, (t.x2 - t.x1) * (t.y2 - t.y1))
                s = if (hiStage && dc < 0.7f && ra in 0.5f..2f) 0.15f * (1 - dc / 0.7f) + 0.001f else 0f
                if (s <= 0f) continue
            }
            if (!compat(d.cls, t.cls)) s *= 0.6f
            pairs += Triple(s, i, t)
        }
        pairs.sortByDescending { it.first }
        for ((s, i, t) in pairs) {
            if (usedD[i] || t in used) continue
            usedD[i] = true; used += t
            val d = ds[i]
            val a = if (hiStage) 0.65f else 0.5f
            val n1 = t.x1 + a * (d.x1 - t.x1); val n2 = t.x2 + a * (d.x2 - t.x2)
            val m1 = t.y1 + a * (d.y1 - t.y1); val m2 = t.y2 + a * (d.y2 - t.y2)
            val k = 0.5f
            if (t.hits > 0 && dt > 0) {
                // van toc theo do lech so voi du doan (luc du doan da cong van toc cu)
                t.dx1 += k * (d.x1 - t.x1) / dt; t.dx2 += k * (d.x2 - t.x2) / dt
                t.dy1 += k * (d.y1 - t.y1) / dt; t.dy2 += k * (d.y2 - t.y2) / dt
                val lim = 1.5f
                t.dx1 = t.dx1.coerceIn(-lim, lim); t.dx2 = t.dx2.coerceIn(-lim, lim); t.dy1 = t.dy1.coerceIn(-lim, lim); t.dy2 = t.dy2.coerceIn(-lim, lim)
            }
            t.x1 = n1; t.x2 = n2; t.y1 = m1; t.y2 = m2
            if (d.conf >= HI && d.cls != t.cls && (d.conf > t.conf || !compat(d.cls, t.cls))) t.cls = d.cls
            t.conf = 0.7f * t.conf + 0.3f * d.conf
            t.hits++; t.miss = 0; t.seenAt = tMs
        }
    }

    private fun compat(a: Int, b: Int): Boolean {
        fun g(c: Int) = when (c) { 2, 5, 7 -> 0; 1, 3 -> 1; else -> 2 }
        return g(a) == g(b) || (a == 0 && b == 3) || (a == 3 && b == 0)
    }

    /** Chieu chan hop xuong mat duong; loc alpha-beta X/Y; bu xoay xe minh. */
    private fun world(t: Trk, cam: Op.Cam, o: Op.Out?, dt: Float, yawRate: Float, tMs: Long) {
        if (t.seenAt != tMs && t.wOk) {   // khong thay lan nay: chi du doan
            t.X += t.vX * dt; t.Y += t.vY * dt; return
        }
        val v = min(t.y2, 0.995f) * cam.h
        val pl = ground(cam, t.x1 * cam.w, v, o); val pr = ground(cam, t.x2 * cam.w, v, o)
        val pc = ground(cam, (t.x1 + t.x2) / 2 * cam.w, v, o)
        if (pl == null || pr == null || pc == null || pc[0] < 1f || pc[0] > 160f) { t.wOk = false; return }
        var X = pc[0]; val Y = pc[1]
        // xa: tron them uoc luong theo be ngang thuc (sai cui 1 do o 40 m = sai ~25%)
        val wr = when (t.cls) { 5, 7 -> 2.4f; 2 -> 1.8f; 3 -> 0.8f; 1 -> 0.6f; else -> 0.55f }
        val wm = abs(pr[1] - pl[1])
        if (X > 25f && wm > 0.2f && t.y2 < 0.98f) {
            val xw = X * wr / wm
            val k = ((X - 25f) / 40f).coerceIn(0f, 0.5f)
            X = X * (1 - k) + xw.coerceIn(X * 0.6f, X * 1.6f) * k
        }
        val sc = X / max(1f, pc[0])
        val yl = pl[1] * sc; val yr = pr[1] * sc
        if (!t.wOk || t.wN == 0) { t.X = X; t.Y = Y; t.vX = 0f; t.vY = 0f; t.wN = 1 }
        else {
            val px = t.X + t.vX * dt; val py = t.Y + t.vY * dt
            val rx = X - px; val ry = (Y - py) + t.X * yawRate * dt   // bu xe minh xoay (vat dung yen troi ngang)
            val a = if (t.wN < 3) 0.7f else 0.45f; val b = if (t.wN < 3) 0.3f else 0.12f
            t.X = px + a * rx; t.Y = py + a * ry
            t.vX = (t.vX + b * rx / dt).coerceIn(-40f, 40f); t.vY = (t.vY + b * ry / dt).coerceIn(-15f, 15f)
            t.wN++
        }
        t.yl = yl + (t.Y - Y); t.yr = yr + (t.Y - Y)
        t.wOk = true; t.updAt = tMs
    }

    /** Diem anh (px) -> mat duong (X,Y) theo hinh hoc camera + cao mat duong openpilot. null = tren chan troi. */
    fun ground(cam: Op.Cam, u: Float, v: Float, o: Op.Out?): FloatArray? {
        val du = u - cam.cx; val dv = v - cam.cy
        var rx: Double; var ry: Double; var rz: Double
        if (cam.fisheye) {
            val r = sqrt(du * du + dv * dv) + 1e-9
            val th = r / cam.f
            if (th >= Math.PI / 2 * 0.98) return null
            rx = sin(th) * du / r; ry = sin(th) * dv / r; rz = cos(th)
        } else { rx = du / cam.f; ry = dv / cam.f; rz = 1.0 }
        val m = cam.viewFromCalib   // view = m * calib -> calib = m^T * view
        var cxv = m[0] * rx + m[3] * ry + m[6] * rz
        val cyv = m[1] * rx + m[4] * ry + m[7] * rz
        var czv = m[2] * rx + m[5] * ry + m[8] * rz
        if (applyPitch && dPitch != 0f) {   // cui them dPitch quanh truc y (truc phai)
            val c = cos(dPitch.toDouble()); val s = sin(dPitch.toDouble())
            val nx = c * cxv - s * czv; val nz = s * cxv + c * czv; cxv = nx; czv = nz
        }
        if (czv <= 1e-3 || cxv <= 0) return null
        var zg = camH.toDouble()
        var X = cxv / czv * zg
        if (o != null && X in 3.0..120.0) {
            val zl = (interp(o.laneZ[1], X.toFloat()) + interp(o.laneZ[2], X.toFloat())) / 2
            if (zl.isFinite() && abs(zl - camH) < 0.8f) { zg = zl.toDouble(); X = cxv / czv * zg }
        }
        return floatArrayOf(X.toFloat(), (cyv / czv * zg).toFloat())
    }

    // ---------------- openpilot: lam muot duong di + do tin cay ve ----------------
    fun onOp(o: Op.Out, tMs: Long) {
        val laneStd = o.laneStd; val edgeStd = o.edgeStd
        val r = Res()
        // co tre (hysteresis) de vach khong chop tat khi xac suat dao dong quanh nguong (dem, pho dong)
        for (i in 0..3) {
            val on = laneOn[i]
            val thr = if (i == 1 || i == 2) (if (on) 0.35f else 0.5f) else (if (on) 0.45f else 0.6f)
            r.laneMax[i] = if (o.laneProb[i] < thr) 0f else visMax(laneStd?.get(i), if (on) 0.85f else 0.6f, 80f)
            laneOn[i] = r.laneMax[i] > 0f
        }
        for (i in 0..1) { r.edgeMax[i] = visMax(edgeStd?.get(i), if (edgeOn[i]) 1.1f else 0.9f, 80f); edgeOn[i] = r.edgeMax[i] > 0f }
        val laneBest = max(r.laneMax[1], r.laneMax[2]); val edgeBest = max(r.edgeMax[0], r.edgeMax[1])
        // giao lo / thieu du lieu: ca 2 vach trong yeu + mep duong khong ro gan -> khong tu tao lan
        r.junction = o.laneProb[1] < 0.35f && o.laneProb[2] < 0.35f && edgeBest < 15f
        if (r.junction) { r.laneMax.fill(0f); r.edgeMax.fill(0f) }
        if (o.planOk) {
            val jump = if (sPlanOk && tMs - sPlanAt < 1500) {
                var s = 0f; for (k in 0 until 20) s += abs(o.planY[k] - sPlanY[k]); s / 20
            } else 99f
            if (jump > 1.5f) { System.arraycopy(o.planY, 0, sPlanY, 0, Op.N); System.arraycopy(o.planZ, 0, sPlanZ, 0, Op.N) }
            else for (k in 0 until Op.N) { sPlanY[k] += 0.35f * (o.planY[k] - sPlanY[k]); sPlanZ[k] += 0.35f * (o.planZ[k] - sPlanZ[k]) }
            sPlanOk = true; sPlanAt = tMs
            System.arraycopy(o.planX, 0, r.planX, 0, Op.N)
        } else if (tMs - sPlanAt > 1500) sPlanOk = false
        r.planOk = sPlanOk
        System.arraycopy(sPlanY, 0, r.planY, 0, Op.N); System.arraycopy(sPlanZ, 0, r.planZ, 0, Op.N)
        if (!o.planOk && sPlanOk) for (k in 0 until Op.N) r.planX[k] = res.planX[k]
        val conf = max(laneBest, edgeBest)
        r.pathMax = if (!sPlanOk || r.junction || conf < 12f) 0f else min(80f, max(conf, 20f))
        // chong chop tat: doi trang thai hien/an chi khi trang thai moi giu >= 0,4 s; luc giu thi dung cu ly lan truoc
        val prev = res
        for (i in 0..3) r.laneMax[i] = deb(i, r.laneMax[i], prev.laneMax[i], tMs)
        for (i in 0..1) r.edgeMax[i] = deb(4 + i, r.edgeMax[i], prev.edgeMax[i], tMs)
        r.pathMax = if (sPlanOk) deb(6, r.pathMax, prev.pathMax, tMs) else 0f
        pending = r
    }
    private var pending: Res? = null
    private val laneOn = BooleanArray(4); private val edgeOn = BooleanArray(2)
    private val debOn = BooleanArray(7); private val debAt = LongArray(7)
    private fun deb(i: Int, want: Float, last: Float, tMs: Long): Float {
        val w = want > 0f
        if (w == debOn[i]) { debAt[i] = tMs; return want }
        if (tMs - debAt[i] < 600) return if (debOn[i]) (if (last > 0f) last else 20f) else 0f
        debOn[i] = w; debAt[i] = tMs; return want
    }

    private fun visMax(std: FloatArray?, lim: Float, cap: Float): Float {
        if (std == null) return cap
        var d = 0f
        for (k in 0 until Op.N) { if (Op.X_IDXS[k] > cap) break; if (std[k] > lim) break; d = Op.X_IDXS[k] }
        return if (d < 6f) 0f else d
    }

    /** Hanh lang xe minh tai cu ly x: tam (m). */
    private fun center(x: Float, o: Op.Out?, r: Res, vEgo: Float, yawRate: Float): Float {
        if (r.planOk && r.pathMax > 0f) return interp2(r.planX, r.planY, x)
        if (o != null && o.laneProb[1] > 0.5f && o.laneProb[2] > 0.5f) return (interp(o.laneY[1], x) + interp(o.laneY[2], x)) / 2
        val k = if (vEgo > 2f) yawRate / vEgo else 0f
        return 0.5f * k * x * x
    }

    /**
     * Quyet dinh (sau moi lan openpilot): chon xe truoc, su kien. Tra ve Res moi (giao dien doc qua [res]).
     * o: ket qua openpilot (null = AI nghi). vEgo m/s.
     */
    fun decide(o: Op.Out?, tMs: Long, vEgo: Float, yawRate: Float, detFresh: Boolean): Res {
        val r = pending ?: Res()
        pending = null
        if (o == null) { r.laneMax.fill(0f); r.edgeMax.fill(0f); r.pathMax = 0f }
        r.detAge = if (lastDetAt > 0) tMs - lastDetAt else -1
        r.at = tMs; r.detAt = lastDetAt
        val live = trks.filter { it.confirmed && it.wOk && tMs - it.seenAt < 600 }
        val hw = 0.95f
        var cross = 0
        for (t in live) {
            val c = center(t.X, o, r, vEgo, yawRate)
            val ov = min(t.yr, c + hw) - max(t.yl, c - hw)
            val need = min(0.3f, 0.5f * (t.yr - t.yl))
            t.inPath = ov >= need && t.X in 1.5f..120f
            t.side = if ((t.yl + t.yr) / 2 < c) -1 else 1
            t.gap = if (t.inPath) 0f else if (t.side < 0) (c - hw) - t.yr else t.yl - (c + hw)
            val vAbsX = t.vX + vEgo
            t.role = ROLE_NONE
            val imgV = abs(t.dx1 + t.dx2) / 2                    // tam hop chay ngang tren anh (ti le / s)
            // cat ngang: chi xet vat truoc mat (< 30 m, cach tam hanh lang < 7 m), di ngang nhanh + ben, tam hop chay tren anh cung chieu
            // (03/12 06:54: xe do / xe sau dai phan cach o xa bi bao "cat ngang" do nhieu chieu mat ca goc rong)
            val lat = (t.yl + t.yr) / 2 - c
            if (t.wN >= 5 && abs(t.vY) > 3f && abs(t.vY) > 1.2f * abs(vAbsX) && t.X < 30f && abs(lat) < 7f && imgV > 0.08f &&
                sign(t.dx1 + t.dx2) == sign(t.vY)) { t.role = ROLE_CROSS; cross++; t.sideAt = tMs }
            else if (t.wN >= 3 && vAbsX < -3f && t.isVeh) { t.role = ROLE_ONCOMING; t.sideAt = tMs }
        }
        r.cross = cross
        // ---- xe truoc ----
        val opOk = o != null && o.leadProb > 0.5f && o.leadX > 0f
        val still = vEgo < 1.0f
        // 04/12: xe vua bi xep cat ngang / nguoc chieu (< 1,5 s) khong duoc thanh xe truoc tru khi rat sat (< 6 m)
        //   (06:44:48 giao lo: xe cat ngang 10 m thanh xe truoc -> PHANH gia). Dung yen: bo vat xa > 30 m (khong lien quan).
        fun candOk(it: Trk) = it.inPath && (it.role == ROLE_NONE || it.X < 12f) && (it.isVeh || it.X < 25f) && it.X >= 3f && it.hits >= 3 &&
            (tMs - it.sideAt > 1500 || it.X < 6f) && !(still && it.X > 30f)
        val cands = live.filter { candOk(it) }
        var best = cands.minByOrNull { it.X }
        // khop openpilot: vet gan cu ly + ngang openpilot nhat
        var opT: Trk? = null
        if (opOk) {
            val ox = o!!.leadX; val oy = o.leadY
            opT = live.filter { abs(it.bumper() - ox) < max(4f, 0.25f * ox) && abs((it.yl + it.yr) / 2 - oy) < 1.8f }
                .minByOrNull { abs(it.bumper() - ox) / max(4f, 0.25f * ox) + abs((it.yl + it.yr) / 2 - oy) / 1.8f }
            for (t in live) t.opX = Float.NaN
            opT?.opX = ox
            opT?.let { t -> val b = t.bumper(); if (b > 2f) { val k = (ox / b).coerceIn(0.6f, 2.2f)
                t.kOp = if (tMs - t.kAt > 3000) k else t.kOp + 0.3f * (k - t.kOp); t.kAt = tMs } }
            if (opT != null) updPitch(opT.bumper(), ox)
        }
        // tre chon muc tieu: doi xe truoc khi ung vien moi on dinh 2 lan, hoac gan hon han (chen ngang sat)
        val cur = live.firstOrNull { it.id == leadId }
        // review Codex 05/12: chi giu xe cu khi no van la ung vien hop le (vua thanh cat ngang/nguoc chieu -> bo ngay)
        if (cur != null && candOk(cur) && best != null && best.id != cur.id) {
            if (best.X < cur.X * 0.6f || best.X < cur.X - 8f) {
                if (candId == best.id) { if (best.seenAt != candAt) candN++ } else { candId = best.id; candN = 1 }; candAt = best.seenAt
                if (candN < (if (still) 3 else 2) && best.X > 6f) best = cur
            } else best = cur
        }
        if (cur != null && !cur.inPath && best == null && tMs - cur.seenAt < 400 && cutOutHold(cur, tMs)) best = cur
        val newId = best?.id ?: -1
        if (newId != leadId) {
            if (leadId != -1 && newId != -1) nLeadSw++
            if (cur != null && newId != cur.id && !cur.inPath) r.events += "tach-lan "
            leadId = newId; leadSince = tMs; candId = -1; candN = 0
        }
        // cu ly: uu tien openpilot khi khop; YOLO thay xe gan hon ro rang (xe may chen, openpilot sot) thi theo YOLO
        var dist: Float? = null; var src = '-'; var yProp = false
        if (opT != null) { matchId = opT.id; matchAt = tMs }
        if (best != null) {
            // YOLO da hieu chinh theo ti le openpilot cua chinh vet nay (con moi < 8 s), khong thi YOLO tho
            val bK = if (tMs - best.kAt < 8000) best.bumper() * best.kOp else best.bumper()
            val sticky = best.id == matchId && tMs - matchAt < 1500   // vet nay vua khop openpilot: giu thuoc do openpilot, khong lat F/Y
            if (opOk && (opT?.id == best.id || sticky)) { dist = o!!.leadX; src = 'F' }
            else if (opOk && (bK > o!!.leadX - max(5f, 0.25f * o.leadX) ||
                    // cung hang ngang voi xe truoc openpilot (cung 1 xe, chi lech thuoc do cu ly) -> tin openpilot
                    (abs((best.yl + best.yr) / 2 - o.leadY) < 1.0f && best.bumper() > 0.5f * o.leadX))) { dist = o.leadX; src = 'O' }
            else {
                // YOLO gan hon openpilot (xe may chen sat, openpilot sot): phai thay 2 lan lien tiep moi lay
                yProp = true
                if (yCandId == best.id) { if (best.seenAt != yCandAt) yCandN++ } else { yCandId = best.id; yCandN = 1 }; yCandAt = best.seenAt
                // cung vet vua do bang openpilot (< 2 s) ma YOLO bong ngan lai ~1/2 (giao lo d1 13,6 -> 7,7 m): YOLO hop sai -> can 1 s on dinh
                val need = if (tMs - best.oAt < 2000) 6 else if (still) 3 else 2
                if (yCandN >= need || !opOk) { dist = max(1f, bK); src = 'Y' }
                else if (opOk) { dist = o!!.leadX; src = 'O' }
            }
        } else if (opOk) { dist = o!!.leadX; src = 'O' }
        // review Codex 05/12: chuoi YOLO-gan-hon bi ngat (nhip nay khong de xuat Y) -> dem lai tu dau, khong cong don lan roi rac
        if (!yProp) yCandN = 0
        if (best != null && (src == 'O' || src == 'F')) best.oAt = tMs
        var held = false                 // nhip nay chi GIU cu ly cu (khong co do that moi)
        // openpilot nhay cu ly (38 -> 58 m trong 0,2 s) ma YOLO khong xac nhan: chi nhan khi lap lai 2 lan (0,4 s)
        if (dist != null && !leadF.isNaN() && src == 'O' && tMs - leadFAt < 600 && abs(dist - leadF) > max(6f, 0.35f * leadF)) {
            if (jumpN == 0 || abs(dist - jumpTo) > max(4f, 0.2f * dist)) { jumpN = 1; jumpTo = dist } else jumpN++
            if (jumpN < 2) { dist = leadF; src = leadSrcF; held = true }
        } else if (dist != null && still && !leadF.isNaN() && tMs - leadFAt < 600 && abs(dist - leadF) > max(2f, 0.25f * leadF)) {
            // 04/12 06:55 (cho den, xe may len xuong): dung yen -> moi buoc nhay cu ly > 2 m phai lap lai 3 lan (0,6 s)
            if (jumpN == 0 || abs(dist - jumpTo) > max(1.5f, 0.15f * dist)) { jumpN = 1; jumpTo = dist } else jumpN++
            if (jumpN < 3) { dist = leadF; src = leadSrcF; held = true }
        } else jumpN = 0
        // openpilot mat xe truoc thoang qua (xac suat tut duoi 0,5 1 nhip): giu cu ly 0,6 s; xe xa > 20 m giu 1 s (dem n0: chop 0,6 s)
        val holdMs = if (leadF > 20f) 1000L else 600L
        if (dist == null && !leadF.isNaN() && tMs - leadSeenAt < holdMs) { dist = leadF + leadVf * ((tMs - leadFAt) / 1000f); src = leadSrcF; held = true }
        // loc cu ly: dung yen -> loc manh + vung chet 0,4 m (so khoang cach khong nhay khi cho den)
        val fid = if (src == 'Y') leadId else -9      // openpilot / khop: cung 1 thuoc do cu ly -> khong reset bo loc
        if (dist != null) {
            if (leadF.isNaN() || fid != leadFId || tMs - leadFAt > 1200 || abs(dist - leadF) > max(6f, 0.35f * leadF)) {
                leadF = dist; leadVf = best?.vX ?: 0f
            } else {
                val dt = ((tMs - leadFAt) / 1000f).coerceIn(0.05f, 1f)
                val p = leadF + leadVf * dt; val e = dist - p
                val a = if (still) 0.2f else 0.5f; val b = if (still) 0.03f else 0.12f
                if (!(still && abs(dist - leadF) < 0.4f)) { leadF = p + a * e; leadVf = (leadVf + b * e / dt).coerceIn(-30f, 30f) }
            }
            leadFAt = tMs; leadFId = fid; leadSrcF = src
            // 04/12 (06:58 d3): chi lam moi leadSeenAt khi CO do that; truoc day giu cu ly (src cu = 'Y') cung lam moi -> giu mai 88 m
            if (!held && (src == 'O' && opOk || src == 'F' || src == 'Y')) leadSeenAt = tMs
            if ((src == 'O' || src == 'F') && opOk) leadVf = 0.7f * leadVf + 0.3f * (o!!.leadV - vEgo)
            // xe truoc cung chieu khong the lai gan nhanh hon toc do xe minh + 2 m/s: chan van toc ao tu vet moi / nhay hop
            r.leadM = leadF; r.leadV = max(leadVf, -(vEgo + 2f)); r.leadSrc = src; r.leadId = leadId
            r.leadCls = best?.cls ?: -1
        } else leadF = Float.NaN
        // ---- chen ngang: vet ngoai hanh lang, dang tien vao (van toc ngang huong vao tam) ----
        var cut: Trk? = null
        for (t in live) {
            // xe minh dang re / vong xuyen (quay > 0,12 rad/s): moi vat deu "troi ngang" tren anh -> khong xet chen ngang
            if (vEgo < 2f || abs(yawRate) > 0.12f || t.inPath || t.role == ROLE_CROSS || t.role == ROLE_ONCOMING || !t.isVeh || t.X !in 2f..35f || t.wN < 3) continue
            val vc = -t.side * t.vY                       // > 0 = dang tien vao
            val tte = if (vc > 0.05f) t.gap / vc else 99f
            // phai lap lai 2 lan lien tiep (0,4 s) moi bao -> bot bao nham do nhieu chieu
            // 03/12 07:00: xe lan ben trai cach 15-25 m bi bao nham (nhieu ngang tang theo cu ly) -> chi xet <= 20 m,
            // nguong toc do ngang tang theo cu ly, va tam hop phai chay tren anh ve phia hanh lang
            val pxIn = -t.side * (t.dx1 + t.dx2) / 2 > 0.01f
            if (t.X <= 20f && t.gap < 1.0f && vc > 0.4f + 0.03f * t.X && tte < 1.2f && pxIn) { if (t.seenAt != t.cutAt) { t.cutN++; t.cutAt = t.seenAt }; if (t.cutN >= 2 && (cut == null || t.X < cut.X)) cut = t } else t.cutN = 0
        }
        if (cut != null) { if (cut.id != cutId) { nCut++; r.events += "chen-ngang " }; cutId = cut.id; cutUntil = tMs + 1000 }
        r.cutIn = (cut ?: live.firstOrNull { it.id == cutId && tMs < cutUntil && !it.inPath })?.snap()
        if (cross > 0 && res.cross == 0) nCross++
        val cutNow = r.cutIn
        for (t in live) t.role = when {
            t.id == leadId -> ROLE_LEAD
            cutNow?.id == t.id -> ROLE_CUTIN
            else -> t.role
        }
        r.tracks = trks.filter { it.confirmed && tMs - it.seenAt < 600 }.map { it.snap() }
        res = r
        return r
    }

    private fun cutOutHold(t: Trk, tMs: Long) = t.gap < 0.4f && tMs - leadSince > 300

    /** YOLO dang chay, thay xe khap noi nhung khong co gi quanh cu ly openpilot trong hanh lang -> openpilot co the bao ma. */
    private fun emptyCorridor(live: List<Trk>, ox: Float) = live.none { abs(it.X - ox) < max(8f, 0.4f * ox) } && ox < 30f

    private fun updPitch(xb: Float, xo: Float) {
        if (xo !in 10f..60f || xb !in 4f..90f) return
        val e = (atan(camH / xb) - atan(camH / xo))   // >0: chieu ra gan hon that -> can ngua len (dPitch duong)
        if (abs(e) > 0.08f) return
        dpBuf[dpI] = e; dpI = (dpI + 1) % dpBuf.size; if (dpN < dpBuf.size) dpN++
        if (dpN >= 15 && dpI % 5 == 0) {
            val med = dpBuf.copyOf(dpN).sortedArray()[dpN / 2]
            dPitch = (dPitch + 0.4f * med).coerceIn(-0.05f, 0.05f)
            dpN = 0
        }
    }

    // ---------------- tien ich ----------------
    private fun iou(a: Box, t: Trk): Float {
        val ix = max(0f, min(a.x2, t.x2) - max(a.x1, t.x1)); val iy = max(0f, min(a.y2, t.y2) - max(a.y1, t.y1))
        val i = ix * iy; val u = (a.x2 - a.x1) * (a.y2 - a.y1) + (t.x2 - t.x1) * (t.y2 - t.y1) - i
        return if (u > 0) i / u else 0f
    }

    fun stats(): String = "vet moi $nNew mat $nLost doi-xe-truoc $nLeadSw chen $nCut cat-ngang $nCross yolo $nDet dPitch ${"%.3f".format(dPitch)}"
    fun resetStats() { nNew = 0; nLost = 0; nLeadSw = 0; nCut = 0; nCross = 0; nDet = 0 }

    companion object {
        const val ROLE_NONE = 0; const val ROLE_LEAD = 1; const val ROLE_CUTIN = 2; const val ROLE_CROSS = 3; const val ROLE_ONCOMING = 4
        private const val HI = 0.45f; private const val LO = 0.2f; private const val NEW = 0.5f
        private const val KEEP_MS = 1000L

        fun interp(a: FloatArray, x: Float): Float {
            val xs = Op.X_IDXS
            if (x <= xs[0]) return a[0]
            for (k in 1 until Op.N) if (x <= xs[k]) { val t = (x - xs[k - 1]) / (xs[k] - xs[k - 1]); return a[k - 1] + t * (a[k] - a[k - 1]) }
            return a[Op.N - 1]
        }
        fun interp2(xs: FloatArray, a: FloatArray, x: Float): Float {
            if (x <= xs[0]) return a[0]
            for (k in 1 until xs.size) if (x <= xs[k]) { val d = xs[k] - xs[k - 1]; val t = if (d > 1e-4f) (x - xs[k - 1]) / d else 0f; return a[k - 1] + t * (a[k] - a[k - 1]) }
            return a[a.size - 1]
        }
    }
}

/**
 * Canh bao va cham (FCW) tach khoi AdasService de harness chay giong het tren may tinh.
 * legacy = true: dung y logic V156 (doi chung benchmark). false: CORE 2D (cu ly hop nhat + chong bao gia khi tac duong).
 */
class Fcw(private val legacy: Boolean) {
    private var vrelF = Float.NaN; private var vrelT = 0L
    private var leadXfast = Float.NaN; private var leadXslow = Float.NaN
    private var l3Since = 0L; private var l3Hold = 0L; private var l2n = 0
    private var legalSince = 0L; private var legalLast = 0L
    var ttc: Float? = null; private set
    /** ly do muc canh bao vua tinh (cho goi A1 truong 13): 0 khong, 1 chi thieu khoang cach theo luat, 2 nguy co (TTC/chen ngang/YOLO) */
    var why = 0; private set

    /**
     * leadM: cu ly xe truoc (m) hoac null; leadV: toc do xe truoc tuyet doi (openpilot) hoac NaN;
     * relV: van toc tuong doi da loc (CORE) hoac NaN; poseVx m/s; v km/h; sens 0 som 1 vua 2 muon.
     */
    fun level(leadM: Float?, leadV: Float, relV: Float, poseVx: Float, v: Float, sens: Int, visReliable: Boolean, wall: Long,
              settle: Boolean, cutIn: Boolean = false, yOnly: Boolean = false): Int {
        var level = 0; var tt: Float? = null; var lo = false
        val vms = v / 3.6f
        if (leadM != null && leadM > 0) {
            if (wall - vrelT > 1500 || leadXfast.isNaN()) { leadXfast = leadM; leadXslow = leadM }
            else { leadXfast += 0.5f * (leadM - leadXfast); leadXslow += 0.12f * (leadM - leadXslow) }
            val closingMeas = leadXslow - leadXfast
            val raw = if (!legacy && !relV.isNaN()) relV else { val ego = if (poseVx > 0.5f) poseVx else vms; leadV - ego }
            vrelF = if (wall - vrelT > 1500 || vrelF.isNaN()) raw else vrelF + 0.3f * (raw - vrelF)
            vrelT = wall
            val vrel = vrelF
            if (vrel < -1f) tt = leadM / -vrel
            if (v > 5 && leadM < Op.safeDist(v)) level = 1
            val t2 = when (sens) { 0 -> 3.0f; 2 -> 2.0f; else -> 2.5f }
            val t3 = when (sens) { 0 -> 1.8f; 2 -> 1.2f; else -> 1.5f }
            if (v > 15 && tt != null && tt < t2 && vrel < -2f) level = 2
            if (v > 15 && tt != null && tt < t3 && vrel < -3f && leadM < 2f * Op.safeDist(v)) level = 3
            if (v > 5 && leadM >= Op.safeDist(v)) legalSince = 0L   // review Codex 05/12: do thay du khoang cach -> dem 3 s lai tu dau
            val legalOnly = level == 1; lo = legalOnly && !cutIn   // chi thieu khoang cach toi thieu (Op.safeDist: TT38/1 giay), chua co nguy co TTC
            if (!legacy) {
                // tac duong / bo cham (< 25 km/h): khoang cach ngan la binh thuong -> khong vang lien tuc;
                // chi bao khi that su sat (< 4 m) hoac dang lao toi nhanh
                if (v < 25 && level == 1 && leadM > 4f && !(tt != null && tt < 3f)) level = 0
                if (v < 25 && level >= 2 && !(leadM < 8f && tt != null && tt < 1.6f)) level = minOf(level, 1)
                if (cutIn && level < 1 && v > 10 && leadM < Op.safeDist(v)) level = 1
                // 04/12 (video 06:44 sang): xe truoc CHI tu YOLO (openpilot khong xac nhan) -> cu ly lay tu chan hop, sai lon khi
                // doc/giao lo/pitch lech (xe may 20 m doc thanh 8 m -> PHANH gia). Chi canh bao vang, khong do/PHANH.
                if (yOnly && level >= 2) level = 1
                // 04/12 (Kevin chon A): nhac giu khoang cach theo luat tach khoi canh bao va cham -> chi vang khi thieu lien tuc 3 s
                //   (mat xe truoc < 1 s khong tinh lai). Vang do TTC / chen ngang / ha muc tu do van hien ngay. Muc 1 khong keu (Beeper).
                if (legalOnly && level == 1 && !cutIn) {
                    if (legalSince == 0L || wall - legalLast > 1000) legalSince = wall
                    legalLast = wall
                    if (wall - legalSince < 3000) level = 0
                }
            }
            if (level >= 2 && !visReliable) level = minOf(level, 1)
            if (level >= 3 && closingMeas < 0.5f) level = 2
        } else { vrelF = Float.NaN; leadXfast = Float.NaN; leadXslow = Float.NaN }
        if (level >= 3) { if (l3Since == 0L) l3Since = wall } else l3Since = 0L
        if (level >= 3 && wall - l3Since < 400) level = 2
        if (level >= 3) l3Hold = wall + 2000 else if (wall < l3Hold && leadM != null) level = 3
        // review Codex 05/12: gioi han YOLO-only phai ap SAU buoc giu PHANH 2 s, khong thi xe moi chi co cu ly YOLO bi nang len 3
        if (!legacy && yOnly && level >= 2) { level = 1; l3Hold = 0L; l3Since = 0L }
        if (level == 2) { l2n++; if (l2n < 2) level = 1 } else if (level < 2) l2n = 0
        if (settle) { level = 0; tt = null; vrelF = Float.NaN; l3Since = 0L; l3Hold = 0L; l2n = 0; legalSince = 0L }
        ttc = tt
        why = if (level == 0) 0 else if (level == 1 && lo && (legacy || wall - legalSince >= 3000)) 1 else 2
        return level
    }
}
