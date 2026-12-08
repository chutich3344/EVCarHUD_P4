package com.evcarhud.adas

import android.os.Bundle
import android.os.SystemClock

/**
 * Dan duong dang chay trong Waze Mod (doc qua WazeMod Data API): huong re (ma HLP), khoang cach, ten duong ke tiep, con lai, gio den.
 * Waze khong gui hinh tuyen -> ban do PiP ve 1 doan xanh theo duong OSM dang di toi diem re (stubLat/stubLon) + mui ten re o cuoi (PA3).
 */
object WazeNav {
    @Volatile var turn = 0; private set
    @Volatile var distM = -1; private set
    @Volatile var exit = 0; private set
    @Volatile var street = ""; private set
    @Volatile var remainM = -1; private set
    @Volatile var etaMin = -1; private set
    @Volatile var etaClock = ""; private set
    @Volatile var stubLat: DoubleArray? = null; private set
    @Volatile var stubLon: DoubleArray? = null; private set
    @Volatile private var at = 0L
    val listeners = ArrayList<() -> Unit>()
    /** 05/12: nguon dan duong nguoi dung chon (Prefs.navSrc): auto / lane / waze / gmaps. */
    @Volatile var pick = "auto"
    /** Du lieu dang hien lay tu dau: "waze" (Waze Mod Data API) hoac "gmaps" (thong bao Google Maps). */
    @Volatile var src = "waze"; private set

    /** Dang dan duong va du lieu con moi (Waze im > 10 s thi coi nhu thoi). */
    val active get() = turn > 0 && distM >= 0 && SystemClock.elapsedRealtime() - at < 10_000

    fun update(b: Bundle?, ahead: (Int) -> Pair<DoubleArray, DoubleArray>?) {
        if (pick == "lane" || pick == "gmaps") { if (src == "waze" && turn != 0) clear(); return }
        if (src == "gmaps" && active) return          // auto: Google Maps dang dan thi khong de Waze ghi de
        src = "waze"
        val was = active
        val nav = b != null && (b.get("navigating") as? Boolean ?: (b.getInt("turn", 0) > 0))
        if (b == null || !nav) {
            turn = 0; distM = -1; stubLat = null; stubLon = null
            if (was) changed(); return
        }
        turn = b.getInt("turn", 0)
        distM = b.getInt("turn_distance_m", -1)
        exit = b.getInt("roundabout_exit", 0)
        street = b.get("next_street")?.toString() ?: ""
        remainM = b.getInt("remaining_m", -1)
        etaMin = b.getInt("eta_minutes", -1)
        etaClock = b.get("eta_clock")?.toString() ?: ""
        at = SystemClock.elapsedRealtime()
        // doan xanh toi diem re, toi da 1,5 km (xa hon thi ngoai khung ban do)
        val st = if (distM > 0) ahead(minOf(distM, 1500)) else null
        stubLat = st?.first; stubLon = st?.second
        changed()
    }

    /** 05/12: dan duong doc tu thong bao Google Maps (car/GmapsNotif.kt). turn = ma HLP nhu Waze. */
    fun fromMaps(t: Int, ex: Int, dist: Int, st: String, remain: Int, eta: Int, clock: String, ahead: ((Int) -> Pair<DoubleArray, DoubleArray>?)?) {
        if (pick == "lane" || pick == "waze") return
        src = "gmaps"
        turn = t; distM = dist; exit = ex; street = st; remainM = remain; etaMin = eta; etaClock = clock
        at = SystemClock.elapsedRealtime()
        val stb = if (dist > 0) ahead?.invoke(minOf(dist, 1500)) else null
        stubLat = stb?.first; stubLon = stb?.second
        changed()
    }

    /** Het dan duong (Google Maps go thong bao / doi nguon). */
    fun clear(only: String? = null) {
        if (only != null && src != only) return
        val was = active
        turn = 0; distM = -1; stubLat = null; stubLon = null
        if (was) changed()
    }

    private fun changed() { listeners.toList().forEach { it() } }
}
