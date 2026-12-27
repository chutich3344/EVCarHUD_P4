package com.evcarhud.nav

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Do thi duong o to Viet Nam offline (file vn-graph.bin tao boi tools/offline/build_graph.py).
 * Doc bang mmap, khong nap het vao RAM. Tim duong A* theo thoi gian (hoac quang duong), co mot chieu + cam re,
 * phat sinh buoc re cung ma HLP voi OSRM, va tra duong pho quanh xe cho HUD (thay Overpass).
 */
class OfflineGraph(file: File) {
    private val b: ByteBuffer
    val nV: Int; val nS: Int; private val nShape: Int; private val nNames: Int; private val nRestr: Int; private val nAdj: Int
    private val gLat0: Int; private val gLon0: Int; private val gStep: Int; private val gRows: Int; private val gCols: Int; private val nGrid: Int
    private val oV: Int; private val oFirst: Int; private val oAdj: Int; private val oS: Int; private val oShape: Int
    private val oNameOff: Int; private val oNameBlob: Int; private val oRestr: Int; private val oGFirst: Int; private val oGList: Int

    init {
        RandomAccessFile(file, "r").use { f -> b = f.channel.map(FileChannel.MapMode.READ_ONLY, 0, f.length()) }
        b.order(ByteOrder.LITTLE_ENDIAN)
        require(b.get(0) == 'E'.code.toByte() && b.get(3) == '1'.code.toByte() && b.getInt(4) == 2) { "sai dinh dang do thi" }
        nV = b.getInt(8); nS = b.getInt(12); nShape = b.getInt(16); nNames = b.getInt(20); nRestr = b.getInt(24); nAdj = b.getInt(28)
        gLat0 = b.getInt(36); gLon0 = b.getInt(40); gStep = b.getInt(44); gRows = b.getInt(48); gCols = b.getInt(52); nGrid = b.getInt(56)
        oV = 60; oFirst = oV + 8 * nV; oAdj = oFirst + 4 * (nV + 1); oS = oAdj + 4 * nAdj; oShape = oS + SREC * nS
        oNameOff = oShape + nShape; oNameBlob = oNameOff + 4 * (nNames + 1)
        oRestr = oNameBlob + b.getInt(oNameOff + 4 * nNames); oGFirst = oRestr + 16 * nRestr
        oGList = oGFirst + 4 * (gRows * gCols + 1)
    }

    // ---------------------------------------------------------------- doc ban ghi
    private fun sA(s: Int) = b.getInt(oS + SREC * s)
    private fun sB(s: Int) = b.getInt(oS + SREC * s + 4)
    private fun sOff(s: Int) = b.getInt(oS + SREC * s + 8)
    private fun sCnt(s: Int) = b.getShort(oS + SREC * s + 12).toInt() and 0xFFFF
    private fun sSpeed(s: Int) = b.get(oS + SREC * s + 14).toInt() and 0xFF
    private fun sMax(s: Int) = b.get(oS + SREC * s + 15).toInt() and 0xFF
    private fun sLen(s: Int) = b.getInt(oS + SREC * s + 16) / 10.0
    private fun sNF(s: Int) = b.getInt(oS + SREC * s + 20)
    private fun sName(s: Int) = sNF(s) and 0xFFFFFF
    private fun sFlags(s: Int) = (sNF(s) ushr 24) and 0x0F
    fun sCls(s: Int) = (sNF(s) ushr 28) and 0x03

    /** Hinh dang doan s: [lat0, lon0, lat1, lon1, ...] (giai ma chenh lech int16, co bo nho dem). */
    private val shapeCache = object : LinkedHashMap<Int, DoubleArray>(4096, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<Int, DoubleArray>?) = size > 8192
    }
    private fun pts(s: Int): DoubleArray {
        shapeCache[s]?.let { return it }
        val n = sCnt(s); var p = oShape + sOff(s)
        var la = b.getInt(p); var lo = b.getInt(p + 4); p += 8
        val out = DoubleArray(2 * n)
        out[0] = la / 1e6; out[1] = lo / 1e6
        for (k in 1 until n) { la += b.getShort(p); lo += b.getShort(p + 2); p += 4; out[2 * k] = la / 1e6; out[2 * k + 1] = lo / 1e6 }
        shapeCache[s] = out
        return out
    }
    private fun vLat(v: Int) = b.getInt(oV + 8 * v) / 1e6
    private fun vLon(v: Int) = b.getInt(oV + 8 * v + 4) / 1e6
    private val nameCache = HashMap<Int, String>()
    fun name(i: Int): String {
        if (i <= 0) return ""
        return nameCache.getOrPut(i) {
            val a = b.getInt(oNameOff + 4 * i); val e = b.getInt(oNameOff + 4 * i + 4)
            val by = ByteArray(e - a); for (k in by.indices) by[k] = b.get(oNameBlob + a + k)
            String(by, Charsets.UTF_8)
        }
    }
    private fun segName(s: Int) = name(sName(s))

    /** Toa do diem thu k (0..cnt-1) cua doan s theo chieu dir (0: a->b, 1: b->a). */
    private fun pLat(s: Int, dir: Int, k: Int) = pts(s)[2 * (if (dir == 0) k else sCnt(s) - 1 - k)]
    private fun pLon(s: Int, dir: Int, k: Int) = pts(s)[2 * (if (dir == 0) k else sCnt(s) - 1 - k) + 1]

    private fun cellsAround(lat: Double, lon: Double, r: Double, f: (Int) -> Unit) {
        val dLat = r / 111320.0; val dLon = r / (111320.0 * cos(Math.toRadians(lat)))
        val r0 = ((lat - dLat) * 1e6 - gLat0).toInt() / gStep; val r1 = ((lat + dLat) * 1e6 - gLat0).toInt() / gStep
        val c0 = ((lon - dLon) * 1e6 - gLon0).toInt() / gStep; val c1 = ((lon + dLon) * 1e6 - gLon0).toInt() / gStep
        val seen = HashSet<Int>()
        for (rr in max(0, r0)..min(gRows - 1, r1)) for (cc in max(0, c0)..min(gCols - 1, c1)) {
            val c = rr * gCols + cc
            val a = b.getInt(oGFirst + 4 * c); val e = b.getInt(oGFirst + 4 * c + 4)
            for (i in a until e) { val s = b.getInt(oGList + 4 * i); if (seen.add(s)) f(s) }
        }
    }

    fun covers(lat: Double, lon: Double): Boolean {
        val r = ((lat * 1e6 - gLat0) / gStep).toInt(); val c = ((lon * 1e6 - gLon0) / gStep).toInt()
        return r in 0 until gRows && c in 0 until gCols
    }

    // ---------------------------------------------------------------- bam diem vao duong
    /** Diem bam: doan s, met tu dau a (off), toa do, khoang cach. */
    class Snap(val s: Int, val off: Double, val lat: Double, val lon: Double, val d: Double)

    fun snap(lat: Double, lon: Double, bearing: Double? = null, maxD: Double = 400.0): Snap? {
        var best: Snap? = null; var bestScore = Double.MAX_VALUE
        val e = Enu(lat, lon)
        var r = 150.0
        while (best == null && r <= maxD) {
            cellsAround(lat, lon, r) { s ->
                val n = sCnt(s); val q = pts(s)
                var acc = 0.0
                var px = e.x(q[1]); var py = e.y(q[0])
                for (k in 1 until n) {
                    val qx = e.x(q[2 * k + 1]); val qy = e.y(q[2 * k])
                    val (d, t) = Geo.segProj(0.0, 0.0, px, py, qx, qy)
                    val sl = hypot(qx - px, qy - py)
                    var score = d
                    if (bearing != null && sl > 1) {
                        val sb = Math.toDegrees(atan2(qx - px, qy - py))
                        val ad = Geo.angDiff(sb, bearing)
                        val ow = sFlags(s) and 2 != 0
                        // di nguoc chieu tren duong 2 chieu van duoc (huong b->a), mot chieu thi phat nang
                        val pen = if (ad <= 60) 0.0 else if (!ow && ad >= 120) 0.0 else if (ow && ad >= 120) 60.0 else 15.0
                        score += pen
                    }
                    if (score < bestScore && d <= r) {
                        bestScore = score
                        best = Snap(s, acc + t * sl, e.lat(py + (qy - py) * t), e.lon(px + (qx - px) * t), d)
                    }
                    acc += sl; px = qx; py = qy
                }
            }
            r *= 2.5
        }
        return best?.let { Snap(it.s, it.off * sLen(it.s) / max(1e-6, segGeoLen(it.s)), it.lat, it.lon, it.d) }
    }

    private fun segGeoLen(s: Int): Double {
        var L = 0.0; val q = pts(s)
        for (k in 1 until sCnt(s)) L += Geo.dist(q[2 * k - 2], q[2 * k - 1], q[2 * k], q[2 * k + 1])
        return L
    }

    // ---------------------------------------------------------------- cam re
    private fun allowed(fromSeg: Int, via: Int, toSeg: Int): Boolean {
        if (nRestr == 0 || fromSeg < 0) return true
        var lo = 0; var hi = nRestr - 1
        while (lo < hi) { val m = (lo + hi) ushr 1; if (b.getInt(oRestr + 16 * m) < via) lo = m + 1 else hi = m }
        var i = lo
        var onlyTo = -1
        while (i < nRestr && b.getInt(oRestr + 16 * i) == via) {
            val f = b.getInt(oRestr + 16 * i + 4); val t = b.getInt(oRestr + 16 * i + 8); val only = b.getInt(oRestr + 16 * i + 12)
            if (f == fromSeg) {
                if (only == 0 && t == toSeg) return false
                if (only == 1) { if (t == toSeg) return true; onlyTo = t }
            }
            i++
        }
        return onlyTo < 0
    }

    // ---------------------------------------------------------------- A*
    private var gArr = FloatArray(0); private var prevArr = IntArray(0); private var stamp = IntArray(0); private var gen = 0
    private var closed = IntArray(0)

    private fun segCost(s: Int, len: Double, mode: String): Double {
        if (mode == "short") return len
        var sp = sSpeed(s).toDouble()
        if (mode == "nohw" && sFlags(s) and 4 != 0) sp /= 3
        return len / (sp / 3.6)
    }

    /** Huong (do) roi dinh v theo doan s chieu dir (dir 0 roi a, 1 roi b). */
    private fun outBrg(s: Int, dir: Int): Double {
        val la0 = pLat(s, dir, 0); val lo0 = pLon(s, dir, 0)
        var k = 1
        while (k < sCnt(s) - 1 && Geo.dist(la0, lo0, pLat(s, dir, k), pLon(s, dir, k)) < 8) k++
        return Geo.bearing(la0, lo0, pLat(s, dir, k), pLon(s, dir, k))
    }
    /** Huong di vao dinh cuoi theo doan s chieu dir. */
    private fun inBrg(s: Int, dir: Int): Double {
        val n = sCnt(s)
        val la1 = pLat(s, dir, n - 1); val lo1 = pLon(s, dir, n - 1)
        var k = n - 2
        while (k > 0 && Geo.dist(la1, lo1, pLat(s, dir, k), pLon(s, dir, k)) < 8) k--
        return Geo.bearing(pLat(s, dir, k), pLon(s, dir, k), la1, lo1)
    }

    private fun turnPenalty(inS: Int, inDir: Int, outS: Int, outDir: Int, mode: String): Double {
        if (inS < 0 || mode == "short") return 0.0
        var d = outBrg(outS, outDir) - inBrg(inS, inDir)
        d = ((d + 540) % 360) - 180
        val a = abs(d)
        return when {
            a > 150 -> 40.0
            a < 30 -> 0.0
            d < 0 -> 7.0 + a / 30      // re trai (VN di ben phai) cho lau hon
            else -> 2.0 + a / 60
        }
    }

    /** Mot chang: tra danh sach (seg, dir) tu diem dau den diem cuoi, null neu khong tim thay. */
    private fun leg(a: Snap, z: Snap, mode: String): List<IntArray>? {
        if (gArr.size < nV) { gArr = FloatArray(nV); prevArr = IntArray(nV); stamp = IntArray(nV); closed = IntArray(nV) }
        gen++
        val vmax = if (mode == "short") 1.0 else 110 / 3.6
        val zLat = z.lat; val zLon = z.lon
        fun h(v: Int) = Geo.dist(vLat(v), vLon(v), zLat, zLon) / vmax
        val heap = Heap()
        val aOw = sFlags(a.s) and 2 != 0
        val aL = sLen(a.s)
        // cung doan, cung chieu
        var best = Double.MAX_VALUE; var bestV = -1; var bestDir = -1
        if (a.s == z.s) {
            if (z.off >= a.off) { best = segCost(a.s, z.off - a.off, mode); bestV = -2; bestDir = 0 }
            else if (!aOw) { best = segCost(a.s, a.off - z.off, mode); bestV = -2; bestDir = 1 }
        }
        fun seed(v: Int, c: Double, entry: Int) {
            if (stamp[v] != gen || c < gArr[v]) { stamp[v] = gen; gArr[v] = c.toFloat(); prevArr[v] = entry; heap.push((c + h(v)).toFloat(), v) }
        }
        seed(sB(a.s), segCost(a.s, aL - a.off, mode), -(a.s * 2 + 0) - 10)
        if (!aOw) seed(sA(a.s), segCost(a.s, a.off, mode), -(a.s * 2 + 1) - 10)
        val zOw = sFlags(z.s) and 2 != 0
        val zL = sLen(z.s)
        var pops = 0
        while (heap.size > 0) {
            val f = heap.topKey(); val u = heap.pop()
            if (f >= best) break
            if (closed[u] == gen) continue
            closed[u] = gen
            if (++pops > 3_000_000) break
            val gu = gArr[u].toDouble()
            val pe = prevArr[u]
            val inS = if (pe >= 0) pe shr 1 else (-pe - 10) shr 1
            val inDir = if (pe >= 0) pe and 1 else (-pe - 10) and 1
            // toi dich tu dinh u
            if (u == sA(z.s) && allowed(inS, u, z.s)) {
                val c = gu + segCost(z.s, z.off, mode) + turnPenalty(inS, inDir, z.s, 0, mode)
                if (c < best) { best = c; bestV = u; bestDir = 0 }
            }
            if (u == sB(z.s) && !zOw && allowed(inS, u, z.s)) {
                val c = gu + segCost(z.s, zL - z.off, mode) + turnPenalty(inS, inDir, z.s, 1, mode)
                if (c < best) { best = c; bestV = u; bestDir = 1 }
            }
            val a0 = b.getInt(oFirst + 4 * u); val a1 = b.getInt(oFirst + 4 * u + 4)
            for (i in a0 until a1) {
                val e = b.getInt(oAdj + 4 * i)
                val s = e shr 1; val dir = e and 1
                if (s == inS && dir != inDir && a1 - a0 > 1) continue     // khong quay dau giua duong
                if (!allowed(inS, u, s)) continue
                val v = if (dir == 0) sB(s) else sA(s)
                val c = gu + segCost(s, sLen(s), mode) + turnPenalty(inS, inDir, s, dir, mode)
                if (stamp[v] != gen || c < gArr[v]) {
                    stamp[v] = gen; gArr[v] = c.toFloat(); prevArr[v] = e
                    if (closed[v] != gen) heap.push((c + h(v)).toFloat(), v)
                }
            }
        }
        if (bestV == -1) return null
        val path = ArrayList<IntArray>()
        if (bestV == -2) { path += intArrayOf(a.s, bestDir); return path }
        path += intArrayOf(z.s, bestDir)
        var v = bestV
        while (true) {
            val pe = prevArr[v]
            if (pe < 0) { val e = -pe - 10; path += intArrayOf(e shr 1, e and 1); break }
            val s = pe shr 1; val dir = pe and 1
            path += intArrayOf(s, dir)
            v = if (dir == 0) sA(s) else sB(s)
        }
        path.reverse()
        return path
    }

    /** Tim tuyen qua cac diem. Nem loi neu khong bam duoc diem hoac khong co duong. */
    fun route(wps: List<Wp>, mode: String, bearing: Double? = null): Route {
        val snaps = wps.mapIndexed { i, w ->
            snap(w.lat, w.lon, if (i == 0) bearing else null, 1500.0) ?: throw Exception("Điểm “${w.name}” xa đường ô tô (offline)")
        }
        val lat = ArrayList<Double>(); val lon = ArrayList<Double>()
        val steps = ArrayList<Step>(); val legEnds = ArrayList<Double>()
        var acc = 0.0; var dur = 0.0; var hw = 0.0
        fun addPt(la: Double, lo: Double) {
            if (lat.isNotEmpty()) {
                val d = Geo.dist(lat.last(), lon.last(), la, lo)
                if (d < 0.3) return
                acc += d
            }
            lat += la; lon += lo
        }
        for (li in 0 until snaps.size - 1) {
            val a0 = snaps[li]; val z0 = snaps[li + 1]
            var p = leg(a0, z0, mode) ?: throw Exception("Không có đường offline giữa các điểm")
            // bo mau doan dai 0 m o dau/cuoi (diem bam dung ngay dinh) de khong sinh buoc re gia
            if (p.size > 1) {
                val f = p[0]; if ((if (f[1] == 0) sLen(f[0]) - a0.off else a0.off) < 1.0) p = p.drop(1)
            }
            if (p.size > 1) {
                val l = p.last(); if ((if (l[1] == 0) z0.off else sLen(l[0]) - z0.off) < 1.0) p = p.dropLast(1)
            }
            val a = if (p[0][0] == a0.s) a0 else Snap(p[0][0], if (p[0][1] == 0) 0.0 else sLen(p[0][0]), a0.lat, a0.lon, a0.d)
            val z = if (p.last()[0] == z0.s) z0 else Snap(p.last()[0], if (p.last()[1] == 0) sLen(p.last()[0]) else 0.0, z0.lat, z0.lon, z0.d)
            addPt(a.lat, a.lon)
            for ((pi, sd) in p.withIndex()) {
                val s = sd[0]; val dir = sd[1]
                if (pi > 0) {
                    val st = stepAt(p[pi - 1][0], p[pi - 1][1], s, dir, p, pi)
                    if (st != null) steps += Step(acc, st.first, st.second, st.third)
                }
                val n = sCnt(s)
                // phan cua doan nam trong tuyen (doan dau/cuoi chi mot phan)
                val geo = segGeoLen(s).coerceAtLeast(1e-6); val k = geo / sLen(s).coerceAtLeast(1e-6)
                val from = if (pi == 0) (if (dir == 0) a.off else sLen(s) - a.off) * k else 0.0
                val to = if (pi == p.size - 1) (if (dir == 0) z.off else sLen(s) - z.off) * k else geo
                var g = 0.0
                for (j in 1 until n) {
                    val d = Geo.dist(pLat(s, dir, j - 1), pLon(s, dir, j - 1), pLat(s, dir, j), pLon(s, dir, j))
                    if (g + d > from && g < to) {
                        // diem cuoi doan con (cat theo 'to')
                        if (g + d > to) {
                            val t = (to - g) / d
                            addPt(pLat(s, dir, j - 1) + (pLat(s, dir, j) - pLat(s, dir, j - 1)) * t, pLon(s, dir, j - 1) + (pLon(s, dir, j) - pLon(s, dir, j - 1)) * t)
                        } else addPt(pLat(s, dir, j), pLon(s, dir, j))
                    }
                    g += d
                }
                val part = (to - from).coerceAtLeast(0.0)
                dur += part / (sSpeed(s) / 3.6)
                if (sFlags(s) and 4 != 0 || sCls(s) == 2) hw += part
            }
            addPt(z.lat, z.lon)
            if (li == snaps.size - 2) steps += Step(acc, 17, 0, wps.last().name)
            legEnds += acc
        }
        val pts = DoubleArray(lat.size * 2)
        for (i in lat.indices) { pts[2 * i] = lat[i]; pts[2 * i + 1] = lon[i] }
        // OSRM dem them thoi gian den do/giao lo: cong 10% cho sat thuc te noi do
        return Route(pts, steps, acc, dur * 1.1 + steps.size * 4, legEnds, "Offline").also { it.hwM = hw }
    }

    /** Buoc re tai dinh noi doan (inS,inDir) -> (s,dir): (ma HLP, loi ra vong xuyen, ten duong) hoac null. */
    private fun stepAt(inS: Int, inDir: Int, s: Int, dir: Int, p: List<IntArray>, pi: Int): Triple<Int, Int, String>? {
        val v = if (dir == 0) sA(s) else sB(s)
        val inRb = sFlags(inS) and 1 != 0; val outRb = sFlags(s) and 1 != 0
        val nm = nextName(p, pi)
        if (outRb && !inRb) {
            // dem loi ra: so dinh tren vong xuyen co nhanh ra (khong phai vong xuyen) truoc khi roi vong
            var ex = 0
            var j = pi
            while (j < p.size && sFlags(p[j][0]) and 1 != 0) {
                val w = if (p[j][1] == 0) sB(p[j][0]) else sA(p[j][0])
                if (hasExit(w)) ex++
                j++
            }
            return Triple(11, max(1, ex), nextName(p, j.coerceAtMost(p.size - 1)))
        }
        if (inRb) return null
        // so lua chon di tiep tai dinh (tru quay dau)
        var opts = 0
        val a0 = b.getInt(oFirst + 4 * v); val a1 = b.getInt(oFirst + 4 * v + 4)
        for (i in a0 until a1) { val e = b.getInt(oAdj + 4 * i); if (e shr 1 != inS) opts++ }
        var d = outBrg(s, dir) - inBrg(inS, inDir)
        d = ((d + 540) % 360) - 180
        val a = abs(d)
        val inLink = sFlags(inS) and 8 != 0; val outLink = sFlags(s) and 8 != 0
        val inHw = sCls(inS) == 2 && !inLink
        if (outLink && !inLink && inHw && opts > 1) return Triple(if (d < 0) 15 else 16, 0, nm)
        if (opts <= 1) {
            if (a > 150) return Triple(8, 0, nm)
            // chi co 1 loi di tiep nhung doi ten duong va bẻ goc ro (vd cuoi hem ra duong mot chieu): van bao re
            if (a < 65 || segName(inS) == segName(s)) return null
        }
        if (a < 28) return null
        // cung ten duong, chi lech nhe (tach nhanh / dai phan cach): khong bao
        if (a <= 50 && nm.isNotEmpty() && nm == segName(inS)) return null
        val code = when {
            a > 160 -> 8
            a > 125 -> if (d < 0) 6 else 7
            a > 50 -> if (d < 0) 2 else 3
            else -> if (d < 0) 4 else 5
        }
        return Triple(code, 0, nm)
    }

    private fun hasExit(v: Int): Boolean {
        val a0 = b.getInt(oFirst + 4 * v); val a1 = b.getInt(oFirst + 4 * v + 4)
        for (i in a0 until a1) if (sFlags(b.getInt(oAdj + 4 * i) shr 1) and 1 == 0) return true
        return false
    }

    private fun nextName(p: List<IntArray>, from: Int): String {
        var L = 0.0
        for (j in from until p.size) {
            val n = segName(p[j][0]); if (n.isNotEmpty()) return n
            L += sLen(p[j][0]); if (L > 250) break
        }
        return ""
    }

    // ---------------------------------------------------------------- duong pho quanh xe (cho HUD)
    fun ways(lat: Double, lon: Double, r: Int): List<Way> {
        val segs = ArrayList<Int>()
        cellsAround(lat, lon, r.toDouble()) { s ->
            val q = pts(s)
            for (k in 0 until sCnt(s)) if (Geo.dist(lat, lon, q[2 * k], q[2 * k + 1]) < r) { segs += s; break }
        }
        // gop cac doan noi tiep cung ten + cung loai thanh 1 duong (it goi BLE hon, HUD ve lien mach)
        val key = HashMap<Int, Long>()
        for (s in segs) key[s] = (sName(s).toLong() shl 8) or (sCls(s).toLong() shl 4) or (sFlags(s) and 6).toLong()
        val byV = HashMap<Long, ArrayList<Int>>()                       // (key, dinh) -> doan
        fun kv(k: Long, v: Int) = k * 8_000_003L + v
        for (s in segs) { val k = key[s]!!; if (sName(s) == 0) continue
            byV.getOrPut(kv(k, sA(s))) { ArrayList() } += s; byV.getOrPut(kv(k, sB(s))) { ArrayList() } += s }
        val used = HashSet<Int>()
        val out = ArrayList<Way>()
        for (s0 in segs) {
            if (!used.add(s0)) continue
            val k = key[s0]!!
            val la = ArrayList<Double>(); val lo = ArrayList<Double>()
            val q0 = pts(s0); for (i in 0 until sCnt(s0)) { la += q0[2 * i]; lo += q0[2 * i + 1] }
            if (sName(s0) != 0) {
                // noi tiep ve cuoi (dinh b) roi ve dau (dinh a)
                for (end in 0..1) {
                    var v = if (end == 0) sB(s0) else sA(s0)
                    while (la.size < 400) {
                        val nx = byV[kv(k, v)]?.firstOrNull { it !in used } ?: break
                        used += nx
                        val q = pts(nx); val n = sCnt(nx); val fwd = sA(nx) == v
                        for (i in 1 until n) {
                            val j = if (fwd) i else n - 1 - i
                            if (end == 0) { la += q[2 * j]; lo += q[2 * j + 1] } else { la.add(0, q[2 * j]); lo.add(0, q[2 * j + 1]) }
                        }
                        v = if (fwd) sB(nx) else sA(nx)
                    }
                }
            }
            val fl = sFlags(s0)
            out += Way(sCls(s0), la.toDoubleArray(), lo.toDoubleArray(), sMax(s0), segName(s0), fl and 2 != 0, fl and 4 != 0)
        }
        return out
    }

    /** Ten duong gan diem (dia chi offline khi cham giu ban do). */
    fun streetAt(lat: Double, lon: Double): String? {
        val sn = snap(lat, lon, null, 300.0) ?: return null
        return segName(sn.s).ifEmpty { null }
    }

    // ---------------------------------------------------------------- tim ten duong offline (khi mat mang)
    class Hit(val name: String, val lat: Double, val lon: Double, val d: Double)

    fun searchStreets(q: String, lat: Double?, lon: Double?, limit: Int = 8): List<Hit> {
        val nq = norm(q).trim(); if (nq.length < 2) return emptyList()
        val ids = HashMap<Int, String>()
        val nc = normAll ?: Array(nNames) { if (it == 0) "" else norm(rawName(it)) }.also { normAll = it }
        for (i in 1 until nNames) if (nc[i].contains(nq)) { ids[i] = rawName(i); if (ids.size >= 60) break }
        if (ids.isEmpty()) return emptyList()
        val best = HashMap<Int, Hit>()
        for (s in 0 until nS) {
            val ni = sName(s); if (ni !in ids) continue
            val q = pts(s); val o = sCnt(s) / 2
            val la = q[2 * o]; val lo = q[2 * o + 1]
            val d = if (lat != null && lon != null) Geo.dist(lat, lon, la, lo) else 0.0
            val h = best[ni]; if (h == null || d < h.d) best[ni] = Hit(ids[ni]!!, la, lo, d)
        }
        return best.values.sortedBy { it.d }.take(limit)
    }

    private var normAll: Array<String>? = null
    private fun rawName(i: Int): String {
        val a = b.getInt(oNameOff + 4 * i); val e = b.getInt(oNameOff + 4 * i + 4)
        val by = ByteArray(e - a); for (k in by.indices) by[k] = b.get(oNameBlob + a + k)
        return String(by, Charsets.UTF_8)
    }

    private fun norm(s: String): String {
        val t = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
        return t.replace('đ', 'd')
    }

    private class Heap {
        var k = FloatArray(1024); var v = IntArray(1024); var size = 0
        fun push(key: Float, x: Int) {
            if (size == k.size) { k = k.copyOf(size * 2); v = v.copyOf(size * 2) }
            var i = size++
            while (i > 0) { val p = (i - 1) shr 1; if (k[p] <= key) break; k[i] = k[p]; v[i] = v[p]; i = p }
            k[i] = key; v[i] = x
        }
        fun topKey() = k[0]
        fun pop(): Int {
            val r = v[0]; size--
            if (size > 0) {
                val key = k[size]; val x = v[size]; var i = 0
                while (true) {
                    var c = 2 * i + 1; if (c >= size) break
                    if (c + 1 < size && k[c + 1] < k[c]) c++
                    if (k[c] >= key) break
                    k[i] = k[c]; v[i] = v[c]; i = c
                }
                k[i] = key; v[i] = x
            }
            return r
        }
    }

    companion object { const val SREC = 24 }
}

