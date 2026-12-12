package com.evcarhud.adas

import android.content.Context
import kotlin.math.cos
import kotlin.math.roundToInt

/**
 * 12/12/2026 (#38, anh Kevin: "xu ly chuyen mau den neu khong dem so"): HOC CHU KY DEN DO THEO VI TRI.
 * Giao lo khong co bang dem giay: lan nao app thay tron ven 1 pha do (bat dau do -> xanh) tai cung giao lo + cung huong
 * thi nho thoi gian do. Lan sau dung den do o do -> uoc con ~N giay (hien chu "~", khong gui HUD, khong keu).
 * Luu SharedPreferences "tlcycle": khoa = o luoi ~30 m + huong 45 do; gia tri = trung binh truot (ms) + so lan.
 */
class TlCycle(ctx: Context, private val log: (String) -> Unit = {}) {
    private val sp = ctx.getSharedPreferences("tlcycle", Context.MODE_PRIVATE)
    private var redKey: String? = null
    private var redStart = 0L          // luc den do THAT bat dau (da tru tre cam)

    private fun key(lat: Double, lon: Double, brg: Float): String {
        val gy = (lat / 0.00027).roundToInt()                                   // ~30 m
        val gx = (lon * cos(Math.toRadians(lat)) / 0.00027).roundToInt()
        val h = (((brg % 360f) + 360f) % 360f / 45f).roundToInt() % 8
        return "$gy:$gx:$h"
    }

    /** Goi khi mau den doi (sau bo loc). [lat] la tre cam (ms) de suy luc doi mau that. */
    fun onChange(from: Char?, to: Char?, now: Long, lat: Double, lon: Double, brg: Float, kmh: Float, latMs: Long, gpsOk: Boolean) {
        if (!gpsOk) { redKey = null; return }
        val t = now - latMs
        if (to == 'R' && (from == 'G' || from == 'Y')) {          // chi tinh khi THAY luc bat dau do (khong phai vua toi da do san)
            redKey = key(lat, lon, brg); redStart = t
        } else if (from == 'R' && to == 'G') {
            val k = redKey
            val kn = key(lat, lon, brg)
            if (k != null && (k == kn || near(k, kn))) {
                val d = t - redStart
                if (d in 8_000L..240_000L) {
                    val old = sp.getLong("$k.ms", 0L); val n = sp.getInt("$k.n", 0)
                    val ms = if (n == 0) d else (old * 0.6 + d * 0.4).toLong()
                    sp.edit().putLong("$k.ms", ms).putInt("$k.n", minOf(n + 1, 99)).apply()
                    log("DENCHUKY hoc do ${d / 1000}s -> ${ms / 1000}s (n=${n + 1}) o $k")
                }
            }
            redKey = null
        } else if (to != 'R') redKey = null
    }

    /** O luoi canh nhau (xe nhich vai met qua bien o luoi) van tinh la cung giao lo. */
    private fun near(a: String, b: String): Boolean {
        val pa = a.split(':'); val pb = b.split(':')
        if (pa.size != 3 || pb.size != 3 || pa[2] != pb[2]) return false
        return kotlin.math.abs(pa[0].toInt() - pb[0].toInt()) <= 1 && kotlin.math.abs(pa[1].toInt() - pb[1].toInt()) <= 1
    }

    /** Uoc giay do con lai tai cho dang dung (null = chua hoc / khong thay luc bat dau do). */
    fun estimate(now: Long, lat: Double, lon: Double, brg: Float, latMs: Long): Int? {
        val k = redKey ?: return null
        val ms = sp.getLong("$k.ms", 0L).takeIf { it > 0 } ?: run {
            // tim o canh nhau
            val p = k.split(':'); var v = 0L
            for (dy in -1..1) for (dx in -1..1) { val kk = "${p[0].toInt() + dy}:${p[1].toInt() + dx}:${p[2]}"; v = maxOf(v, sp.getLong("$kk.ms", 0L)) }
            v.takeIf { it > 0 }
        } ?: return null
        val left = ((ms - (now - latMs - redStart)) / 1000L).toInt()
        // 12/12: <= 0 (toi -3) = da toi moc chu ky -> noi goi bao "SAP XANH"
        return if (left in -3..240) left else null
    }
}
