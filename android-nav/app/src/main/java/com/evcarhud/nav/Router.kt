package com.evcarhud.nav

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Diem tren lo trinh (diem di, diem dung, diem den). */
data class Wp(val lat: Double, val lon: Double, val name: String)

/** Buoc re: o met thu `at` tinh tu dau tuyen, ma re HLP (dung chung voi D1 / mui ten HUD). */
data class Step(val at: Double, val turn: Int, val exit: Int, val name: String, val ramp: Boolean = false)

/** Tuyen: diem [lat,lon,...], quang duong cong don, buoc re, moc het tung chang (diem dung). */
class Route(val pts: DoubleArray, val steps: List<Step>, val dist: Double, val dur: Double, val legEnds: List<Double>, val label: String) {
    val n get() = pts.size / 2
    var hwM = 0.0                                     // met tren cao toc (de chon "tranh cao toc")
    val cum: DoubleArray = DoubleArray(n).also { c ->
        for (i in 1 until n) c[i] = c[i - 1] + Geo.dist(pts[2 * i - 2], pts[2 * i - 1], pts[2 * i], pts[2 * i + 1])
    }
    fun toJson(): JSONObject {
        val c = JSONArray()
        for (i in 0 until n) c.put(JSONArray().put(pts[2 * i + 1]).put(pts[2 * i]))
        return JSONObject().put("coords", c).put("dist", dist).put("dur", dur).put("label", label)
            .put("steps", JSONArray().apply { steps.forEach { put(JSONObject().put("at", it.at).put("turn", it.turn).put("name", it.name)) } })
    }
}

/** Duong pho quanh xe tu OpenStreetMap (Overpass): loai 0 nho / 1 lon / 2 cao toc-quoc lo, toc do toi da neu co. */
class Way(val cls: Int, val lat: DoubleArray, val lon: DoubleArray, val maxspeed: Int, val name: String, val oneway: Boolean = false, val fast: Boolean = false, val minspeed: Int = 0)

object Router {
    private const val UA = "EVCarHUD-Nav/0.1 (android)"
    private const val OSRM = "https://router.project-osrm.org"

    private fun get(u: String, body: String? = null): String {
        val c = URL(u).openConnection() as HttpURLConnection
        c.connectTimeout = 10000; c.readTimeout = 25000
        c.setRequestProperty("User-Agent", UA)
        c.setRequestProperty("Accept-Language", "vi")
        if (body != null) {
            c.requestMethod = "POST"; c.doOutput = true
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            c.outputStream.use { it.write(body.toByteArray()) }
        }
        try {
            if (c.responseCode !in 200..299) throw Exception("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }

    /**
     * Goi y khi dang go (Photon cua Komoot, du lieu OSM, cho phep tim theo tien to): uu tien quanh xe, khung Viet Nam.
     * Loi thi dung Nominatim.
     */
    fun suggest(q: String, lat: Double?, lon: Double?): JSONArray {
        try {
            val bias = if (lat != null && lon != null) "&lat=$lat&lon=$lon&location_bias_scale=0.4" else ""
            val u = "https://photon.komoot.io/api/?limit=8&bbox=102.1,8.3,109.6,23.4&q=" + URLEncoder.encode(q, "UTF-8") + bias
            val fs = JSONObject(get(u)).optJSONArray("features") ?: JSONArray()
            val out = JSONArray()
            for (i in 0 until fs.length()) {
                val f = fs.getJSONObject(i)
                val pr = f.optJSONObject("properties") ?: continue
                val c = f.optJSONObject("geometry")?.optJSONArray("coordinates") ?: continue
                val name = pr.optString("name").ifEmpty { listOf(pr.optString("housenumber"), pr.optString("street")).filter { it.isNotEmpty() }.joinToString(" ") }
                if (name.isEmpty()) continue
                val addr = listOf(pr.optString("street"), pr.optString("district"), pr.optString("city"), pr.optString("state"))
                    .filter { it.isNotEmpty() && it != name }.distinct().joinToString(", ")
                val la = c.optDouble(1); val lo = c.optDouble(0)
                val d = if (lat != null && lon != null) Geo.dist(lat, lon, la, lo) else -1.0
                out.put(JSONObject().put("name", name).put("addr", addr).put("lat", la).put("lon", lo).put("km", d / 1000))
            }
            if (out.length() > 0) return out
        } catch (_: Exception) {}
        return try { search(q, lat, lon) } catch (e: Exception) { offlineSearch(q, lat, lon) ?: throw e }
    }

    /** Mat mang: tim ten duong trong goi offline. */
    private fun offlineSearch(q: String, lat: Double?, lon: Double?): JSONArray? {
        val g = Offline.graph ?: return null
        val out = JSONArray()
        for (h in g.searchStreets(q, lat, lon)) out.put(JSONObject().put("name", h.name).put("addr", "Đường (bản đồ offline)")
            .put("lat", h.lat).put("lon", h.lon).put("km", if (lat != null) h.d / 1000 else -1.0))
        return out
    }

    /** Tim dia diem (Nominatim, uu tien quanh vi tri xe, gioi han Viet Nam). */
    fun search(q: String, lat: Double?, lon: Double?): JSONArray {
        val vb = if (lat != null && lon != null) "&viewbox=${lon - 0.5},${lat + 0.5},${lon + 0.5},${lat - 0.5}" else ""
        val u = "https://nominatim.openstreetmap.org/search?format=jsonv2&limit=8&countrycodes=vn&q=" +
            URLEncoder.encode(q, "UTF-8") + vb
        val a = JSONArray(get(u))
        val out = JSONArray()
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            val full = o.optString("display_name")
            out.put(JSONObject().put("name", o.optString("name").ifEmpty { full.substringBefore(",") })
                .put("addr", full).put("lat", o.optDouble("lat")).put("lon", o.optDouble("lon")))
        }
        return out
    }

    /** Ten dia chi tai 1 diem (cham giu tren ban do). */
    fun reverse(lat: Double, lon: Double): String = try {
        val o = JSONObject(get("https://nominatim.openstreetmap.org/reverse?format=jsonv2&zoom=17&lat=$lat&lon=$lon"))
        o.optString("name").ifEmpty { o.optString("display_name").split(",").take(2).joinToString(",") }
    } catch (_: Exception) { Offline.graph?.streetAt(lat, lon) ?: String.format(java.util.Locale.US, "%.5f, %.5f", lat, lon) }

    /**
     * Tinh tuyen qua cac diem (OSRM). mode: fast (nhanh nhat) / short (ngan nhat) / nohw (tranh cao toc: OSRM cong cong
     * khong co tuy chon nay -> chon tuyen thay the it duong cao toc nhat). Tra ve toi da 3 tuyen, tuyen dau la de xuat.
     */
    /**
     * Chon nguon tim duong: (1) "offline" hoac dang tinh lai (preferOffline) -> do thi offline truoc;
     * (2) OSRM (OSM, can mang); loi mang -> offline. Tuyen offline co nhan "Offline". 23/12: bo HERE theo yeu cau anh Kevin.
     */
    fun route(wps: List<Wp>, mode: String, bearing: Double? = null, preferOffline: Boolean = false): List<Route> {
        val g = Offline.graph?.takeIf { gr -> wps.all { gr.covers(it.lat, it.lon) } }
        val p = Core.prefs
        if (g != null && (preferOffline || p.routeSrc == "offline")) {
            try { return listOf(g.route(wps, mode, bearing)) } catch (_: Exception) {}
        }
        var err: Exception? = null
        if (p.routeSrc != "offline") {
            try { return osrm(wps, mode, bearing) } catch (e: Exception) { if (err == null) err = e }
        }
        if (g != null) return listOf(g.route(wps, mode, bearing))
        throw err ?: Exception("Chưa có gói bản đồ offline")
    }

    private fun osrm(wps: List<Wp>, mode: String, bearing: Double?): List<Route> {
        val co = wps.joinToString(";") { String.format(java.util.Locale.US, "%.6f,%.6f", it.lon, it.lat) }   // may tieng Viet viet "106,7" -> OSRM bao HTTP 400
        val bearings = if (bearing != null) "&bearings=${bearing.toInt()},60" + (1 until wps.size).joinToString("") { ";" } else ""
        val alt = if (wps.size == 2) "&alternatives=3" else ""
        val j = JSONObject(get("$OSRM/route/v1/driving/$co?overview=full&geometries=polyline6&steps=true$alt$bearings"))
        if (j.optString("code") != "Ok") throw Exception(j.optString("message", j.optString("code", "lỗi tìm tuyến")))
        val rs = j.getJSONArray("routes")
        val out = ArrayList<Route>()
        for (ri in 0 until rs.length()) {
            val rt = rs.getJSONObject(ri)
            val pts = Geo.polyline(rt.getString("geometry"), 1e6)
            val steps = ArrayList<Step>()
            val legEnds = ArrayList<Double>()
            var acc = 0.0
            var hw = 0.0
            val legs = rt.getJSONArray("legs")
            for (li in 0 until legs.length()) {
                val ss = legs.getJSONObject(li).getJSONArray("steps")
                for (i in 0 until ss.length()) {
                    val s = ss.getJSONObject(i)
                    val m = s.getJSONObject("maneuver")
                    val type = m.optString("type"); val mod = m.optString("modifier")
                    val trn = osrmTurn(type, mod)
                    val name = s.optString("name").ifEmpty { s.optString("ref") }
                    if (s.optString("ref").let { it.startsWith("CT") || it.startsWith("AH") }) hw += s.optDouble("distance", 0.0)
                    if (trn > 0 && !(type == "arrive" && li < legs.length() - 1))
                        steps += Step(acc, trn, if (type.startsWith("roundabout") || type == "rotary") m.optInt("exit", 0) else 0, name, type == "off ramp")
                    acc += s.optDouble("distance", 0.0)
                }
                legEnds += acc
            }
            val label = when {
                ri == 0 -> "Đề xuất"
                else -> "Tuyến ${ri + 1}"
            }
            out += Route(pts, steps, rt.optDouble("distance"), rt.optDouble("duration"), legEnds, label).also { it.hwM = hw }
        }
        when (mode) {
            "short" -> out.sortBy { it.dist }
            "nohw" -> out.sortBy { it.hwM }
        }
        return out
    }


    private fun osrmTurn(type: String, mod: String): Int {
        when (type) {
            "depart", "new name", "notification" -> return 0
            "arrive" -> return 17
            "roundabout", "rotary", "roundabout turn", "exit roundabout", "exit rotary" -> return if (type.startsWith("exit")) 0 else 11
            "continue" -> if (mod == "straight" || mod.isEmpty()) return 0
            "fork" -> return if (mod.contains("left")) 13 else if (mod.contains("right")) 14 else 1
            "on ramp", "off ramp" -> return if (mod.contains("left")) 15 else if (mod.contains("right")) 16 else 1
            "merge" -> return if (mod.contains("left")) 4 else if (mod.contains("right")) 5 else 1
        }
        return when (mod) {
            "uturn" -> 8
            "sharp left" -> 6
            "left" -> 2
            "slight left" -> 4
            "straight" -> 1
            "slight right" -> 5
            "right" -> 3
            "sharp right" -> 7
            else -> 0
        }
    }

    /** Duong pho trong ban kinh r met quanh (lat, lon) tu Overpass, gom ca toc do toi da. */
    @Volatile var lastRest: List<DoubleArray> = emptyList()      // tram dung nghi lan tai duong pho gan nhat (online)
    fun ways(lat: Double, lon: Double, r: Int): List<Way> {
        lastRest = emptyList()
        Offline.graph?.takeIf { it.covers(lat, lon) }?.let { lastRest = Offline.restNear(lat, lon, r + 2000); return it.ways(lat, lon, r) }
        val q = "[out:json][timeout:20];way(around:$r,$lat,$lon)[highway~\"^(motorway|trunk|primary|secondary|tertiary|unclassified|residential|living_street|service|motorway_link|trunk_link|primary_link|secondary_link|tertiary_link)$\"];out tags geom;nwr(around:${r + 1500},$lat,$lon)[highway~\"^(services|rest_area)$\"];out tags center;"
        // may chu chinh hay bao 429/504 luc dong: thu lan luot cac may chu Overpass khac
        var j: JSONObject? = null
        var err: Exception? = null
        for (h in listOf("https://overpass-api.de/api/interpreter", "https://overpass.private.coffee/api/interpreter",
                "https://maps.mail.ru/osm/tools/overpass/api/interpreter", "https://overpass.kumi.systems/api/interpreter")) {
            try { j = JSONObject(get(h, "data=" + URLEncoder.encode(q, "UTF-8"))); break } catch (e: Exception) { err = e }
        }
        if (j == null) throw err ?: Exception("Overpass")
        val els = j.optJSONArray("elements") ?: return emptyList()
        val out = ArrayList<Way>()
        val rest = ArrayList<DoubleArray>()
        for (i in 0 until els.length()) {
            val e = els.getJSONObject(i)
            val g = e.optJSONArray("geometry") ?: continue
            val t = e.optJSONObject("tags") ?: JSONObject()
            val hw = t.optString("highway")
            if (hw == "services" || hw == "rest_area") {                  // 23/12: tram dung nghi tren cao toc
                val c = e.optJSONObject("center")
                val la = c?.optDouble("lat") ?: e.optDouble("lat", Double.NaN); val lo = c?.optDouble("lon") ?: e.optDouble("lon", Double.NaN)
                if (!la.isNaN() && !lo.isNaN()) rest += doubleArrayOf(la, lo)
                continue
            }
            if (hw == "service" && t.optString("service").isNotEmpty()) continue    // bai xe, loi di rieng
            val cls = when {
                hw.startsWith("motorway") || hw.startsWith("trunk") -> 2
                hw.startsWith("primary") || hw.startsWith("secondary") -> 1
                else -> 0
            }
            val la = DoubleArray(g.length()); val lo = DoubleArray(g.length())
            for (k in 0 until g.length()) { val p = g.getJSONObject(k); la[k] = p.optDouble("lat"); lo[k] = p.optDouble("lon") }
            val ms = t.optString("maxspeed").takeWhile { it.isDigit() }.toIntOrNull() ?: 0
            out += Way(cls, la, lo, ms, t.optString("name").ifEmpty { t.optString("ref") }, t.optString("oneway") == "yes", hw.startsWith("motorway"),
                t.optString("minspeed").takeWhile { it.isDigit() }.toIntOrNull() ?: 0)
        }
        lastRest = rest
        return out
    }
}
