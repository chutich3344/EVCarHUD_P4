package com.evcarhud.nav

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sqrt

/** He toa do phang ENU (met) quanh 1 goc: x = dong, y = bac. Du chinh xac trong ban kinh ~30 km. */
class Enu(val lat0: Double, val lon0: Double) {
    private val kx = cos(lat0 * PI / 180) * 111320.0
    private val ky = 110574.0
    fun x(lon: Double) = (lon - lon0) * kx
    fun y(lat: Double) = (lat - lat0) * ky
    fun lon(x: Double) = lon0 + x / kx
    fun lat(y: Double) = lat0 + y / ky
}

object Geo {
    fun dist(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val kx = cos((lat1 + lat2) / 2 * PI / 180) * 111320.0
        return hypot((lon2 - lon1) * kx, (lat2 - lat1) * 110574.0)
    }

    fun bearing(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val kx = cos((lat1 + lat2) / 2 * PI / 180)
        val b = atan2((lon2 - lon1) * kx, lat2 - lat1) * 180 / PI
        return (b + 360) % 360
    }

    fun angDiff(a: Double, b: Double): Double { val d = abs(a - b) % 360; return if (d > 180) 360 - d else d }

    /** Giai polyline (do chinh xac 1e5 hoac 1e6) -> [lat0, lon0, lat1, lon1, ...] */
    fun polyline(s: String, f: Double): DoubleArray {
        val out = ArrayList<Double>()
        var i = 0; var lat = 0L; var lon = 0L
        while (i < s.length) {
            for (k in 0..1) {
                var r = 0L; var sh = 0; var b: Int
                do { b = s[i++].code - 63; r = r or ((b and 0x1f).toLong() shl sh); sh += 5 } while (b >= 0x20)
                val d = if (r and 1L != 0L) (r shr 1).inv() else r shr 1
                if (k == 0) lat += d else lon += d
            }
            out += lat / f; out += lon / f
        }
        return out.toDoubleArray()
    }

    /** Diem chieu gan nhat tren doan AB (toa do phang): tra ve (khoang cach, t 0..1). */
    fun segProj(px: Double, py: Double, ax: Double, ay: Double, bx: Double, by: Double): Pair<Double, Double> {
        val dx = bx - ax; val dy = by - ay
        val l2 = dx * dx + dy * dy
        val t = if (l2 < 1e-9) 0.0 else (((px - ax) * dx + (py - ay) * dy) / l2).coerceIn(0.0, 1.0)
        return hypot(px - (ax + t * dx), py - (ay + t * dy)) to t
    }

    /** Douglas-Peucker tren mang x,y phang: tra chi so diem giu lai. */
    fun simplify(xs: DoubleArray, ys: DoubleArray, tol: Double): IntArray {
        val n = xs.size
        if (n <= 2) return IntArray(n) { it }
        val keep = BooleanArray(n); keep[0] = true; keep[n - 1] = true
        val st = ArrayDeque<Pair<Int, Int>>(); st.add(0 to n - 1)
        while (st.isNotEmpty()) {
            val (a, b) = st.removeLast()
            var md = -1.0; var mi = -1
            for (i in a + 1 until b) {
                val d = segProj(xs[i], ys[i], xs[a], ys[a], xs[b], ys[b]).first
                if (d > md) { md = d; mi = i }
            }
            if (md > tol && mi > 0) { keep[mi] = true; st.add(a to mi); st.add(mi to b) }
        }
        return (0 until n).filter { keep[it] }.toIntArray()
    }

    fun len(xs: DoubleArray, ys: DoubleArray): Double { var s = 0.0; for (i in 1 until xs.size) s += hypot(xs[i] - xs[i - 1], ys[i] - ys[i - 1]); return s }
    @Suppress("unused") fun sq(v: Double) = sqrt(v)
}
