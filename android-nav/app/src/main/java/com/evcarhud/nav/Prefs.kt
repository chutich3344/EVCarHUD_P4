package com.evcarhud.nav

import android.content.Context
import org.json.JSONObject

/** Cai dat luu tren may. Trang HTML doc/ghi nguyen khoi qua all()/set(). */
class Prefs(ctx: Context) {
    private val p = ctx.getSharedPreferences("nav", Context.MODE_PRIVATE)
    var hudMac: String get() = p.getString("hudMac", "") ?: ""; set(v) { p.edit().putString("hudMac", v).apply() }
    var hudName: String get() = p.getString("hudName", "") ?: ""; set(v) { p.edit().putString("hudName", v).apply() }
    var routeMode: String get() = p.getString("routeMode", "fast") ?: "fast"; set(v) { p.edit().putString("routeMode", v).apply() }
    val srcWaze get() = p.getBoolean("srcWaze", true)
    val wazeCo get() = p.getBoolean("wazeCo", true)              // bat dau dan: mo Waze dan cung diem den (Waze nen gui bien/canh bao)
    val hudPortrait get() = true  // 23/12: anh Kevin chot HUD LUON DOC (bo cong tac)
    val mapIdle get() = p.getBoolean("mapIdle", false)          // khong dan duong van day ban do len HUD
    val bubble get() = p.getBoolean("bubble", true)
    val voice get() = p.getBoolean("voice", true)                // chi duong bang giong noi
    val simKmh get() = p.getInt("simKmh", 50)
    val gmNav get() = p.getBoolean("gmNav", false)               // 23/12: the re lay tu thong bao Google Maps
    val hudTheme get() = if (p.contains("hudTheme")) p.getInt("hudTheme", 0) else -1   // -1 chua chon: HUD giu che do cua no
    val offMap get() = p.getBoolean("offMap", true)              // co goi offline thi ve ban do tu goi (khong ton mang)
    val routeSrc get() = p.getString("routeSrc", "auto") ?: "auto" // auto: OSRM khi co mang, mat mang dung offline; offline: luon offline

    private val keys = listOf("srcWaze", "srcVml", "srcGofa", "mapIdle", "hudPortrait", "wazeCo", "voice", "bubble", "sound", "simKmh", "gmNav", "navBy", "hudTheme", "camBrand", "camSsid", "camPass", "camRes",
        "camMount", "camLens", "idleView", "routeMode", "offMap", "routeSrc", "hudMac", "hudName", "home", "work", "recent")

    fun all(): JSONObject {
        val o = JSONObject()
        for ((k, v) in p.all) if (k in keys) o.put(k, v)
        return o
    }

    fun set(k: String, v: Any?) {
        if (k !in keys) return
        val e = p.edit()
        when (v) {
            is Boolean -> e.putBoolean(k, v)
            is Int -> e.putInt(k, v)
            is Number -> e.putInt(k, v.toInt())
            null -> e.remove(k)
            else -> e.putString(k, v.toString())
        }
        e.apply()
    }
}
