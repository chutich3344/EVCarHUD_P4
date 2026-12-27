package com.evcarhud.nav

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.webkit.WebResourceResponse
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream

/**
 * Goi ban do offline Viet Nam (release "ban-do-offline" cua repo EVCarHUD_P4, tao boi workflow offline-data.yml):
 *  - vn-tiles.mbtiles : ban do vector OpenMapTiles (cung schema OpenFreeMap) -> WebView doc qua shouldInterceptRequest
 *  - style-pack.zip   : kieu liberty + sprite + font, giai nen vao thu muc style/
 *  - vn-graph.bin.gz  : do thi tim duong o to (OfflineGraph)
 * Tai 1 lan (noi tiep duoc neu dut), luu trong bo nho rieng cua app (khong can quyen).
 */
object Offline {
    private const val REL = "https://github.com/chutich3344/EVCarHUD_P4/releases/download/ban-do-offline/"
    private const val OFM = "https://tiles.openfreemap.org/"
    private lateinit var dir: File
    @Volatile var graph: OfflineGraph? = null; private set
    private var db: SQLiteDatabase? = null
    @Volatile var busy = false; private set
    @Volatile var pct = 0; private set
    @Volatile var stage = ""; private set
    @Volatile var err = ""; private set
    private var stop = false

    fun init(ctx: Context) {
        if (::dir.isInitialized) return
        dir = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "offline").apply { mkdirs() }
        open()
    }

    private val fTiles get() = File(dir, "vn-tiles.mbtiles")
    private val fGraph get() = File(dir, "vn-graph.bin")
    private val dStyle get() = File(dir, "style")
    private val fMan get() = File(dir, "manifest.json")

    val ready get() = fTiles.exists() && fGraph.exists() && File(dStyle, "style.json").exists() && fMan.exists()
    val ver: String get() = try { JSONObject(fMan.readText()).optString("ver") } catch (_: Exception) { "" }
    fun sizeMb(): Int = ((fTiles.length() + fGraph.length() + dirSize(dStyle)) / 1048576).toInt()
    private fun dirSize(f: File): Long = if (f.isDirectory) f.listFiles()?.sumOf { dirSize(it) } ?: 0 else f.length()

    private fun open() {
        if (!ready) return
        try { graph = OfflineGraph(fGraph) } catch (e: Exception) { err = "đồ thị lỗi: ${e.message}" }
        try { db = SQLiteDatabase.openDatabase(fTiles.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS) } catch (e: Exception) { err = "bản đồ lỗi: ${e.message}" }
    }

    /** 23/12: tram dung nghi (vn-rest.json, nho): tai rieng lan dau neu goi offline da co tu truoc. */
    @Volatile private var rest: List<DoubleArray>? = null
    private var restTry = 0L
    fun restNear(lat: Double, lon: Double, r: Int): List<DoubleArray> {
        if (!::dir.isInitialized) return emptyList()
        val f = File(dir, "vn-rest.json")
        if (rest == null && f.exists()) rest = try { val a = org.json.JSONArray(f.readText()); List(a.length()) { val p = a.getJSONArray(it); doubleArrayOf(p.getDouble(0), p.getDouble(1)) } } catch (_: Exception) { emptyList() }
        if (!f.exists() && ready && System.currentTimeMillis() - restTry > 600000) {
            restTry = System.currentTimeMillis()
            Thread { try { val d = fetch(REL + "vn-rest.json"); File(dir, "vn-rest.json.tmp").writeBytes(d); File(dir, "vn-rest.json.tmp").renameTo(f) } catch (_: Exception) {} }.start()
        }
        val l = rest ?: return emptyList()
        return l.filter { Geo.dist(lat, lon, it[0], it[1]) < r }
    }

    private fun close() { graph = null; try { db?.close() } catch (_: Exception) {}; db = null }

    fun status(): JSONObject = JSONObject().put("ready", ready).put("busy", busy).put("pct", pct).put("stage", stage)
        .put("err", err).put("ver", ver).put("mb", if (ready) sizeMb() else 0)
        .put("tiles", "$tOk ô có · $tMiss ô trống · $tErr lỗi" + if (tLast.isNotEmpty()) " ($tLast)" else "")

    /** Kiem tra goi tren may chu: tra (ban moi, tong MB) hoac loi. */
    fun remote(): Pair<String, Int> {
        val j = JSONObject(fetch(REL + "manifest.json").toString(Charsets.UTF_8))
        val fs = j.getJSONObject("files"); var t = 0L
        for (k in fs.keys()) t += fs.getLong(k)
        return j.optString("ver") to (t / 1048576).toInt()
    }

    fun cancel() { stop = true }

    /** Tai / cap nhat goi (chay tren luong nen). onDone(loi hoac null). */
    fun download(onDone: (String?) -> Unit) {
        if (busy) return
        busy = true; stop = false; err = ""; pct = 0
        Thread {
            var e: String? = null
            try {
                val man = fetch(REL + "manifest.json")
                val m = JSONObject(man.toString(Charsets.UTF_8)); val fs = m.getJSONObject("files")
                val total = fs.optLong("vn-tiles.mbtiles") + fs.optLong("vn-graph.bin.gz") + fs.optLong("style-pack.zip")
                var base = 0L
                fun get(name: String, out: File) {
                    stage = name
                    val size = fs.optLong(name)
                    val part = File(dir, "$name.part")
                    if (out.exists() && out.length() == size && File(dir, "$name.ver").let { it.exists() && it.readText() == m.optString("ver") }) { base += size; return }
                    getTo(REL + name, part, size) { got -> pct = ((base + got) * 100 / total.coerceAtLeast(1)).toInt() }
                    part.renameTo(out); File(dir, "$name.ver").writeText(m.optString("ver")); base += size
                }
                val zip = File(dir, "style-pack.zip"); val gz = File(dir, "vn-graph.bin.gz"); val tiles = File(dir, "vn-tiles.mbtiles.new")
                get("style-pack.zip", zip)
                get("vn-graph.bin.gz", gz)
                get("vn-tiles.mbtiles", tiles)
                stage = "giải nén"
                close()
                // giai nen do thi + kieu, roi thay file cu
                val g2 = File(dir, "vn-graph.bin.new")
                GZIPInputStream(gz.inputStream().buffered(1 shl 16)).use { i -> FileOutputStream(g2).use { o -> i.copyTo(o, 1 shl 16) } }
                val s2 = File(dir, "style.new"); s2.deleteRecursively(); s2.mkdirs()
                ZipInputStream(zip.inputStream().buffered()).use { z ->
                    while (true) {
                        val en = z.nextEntry ?: break
                        val f = File(s2, en.name)
                        if (!f.canonicalPath.startsWith(s2.canonicalPath)) continue
                        if (en.isDirectory) f.mkdirs() else { f.parentFile?.mkdirs(); FileOutputStream(f).use { z.copyTo(it) } }
                    }
                }
                g2.renameTo(fGraph); tiles.renameTo(fTiles)
                dStyle.deleteRecursively(); s2.renameTo(dStyle)
                fMan.writeBytes(man)
                gz.delete(); zip.delete()
                File(dir, "vn-graph.bin.gz.ver").delete(); File(dir, "style-pack.zip.ver").delete()
                pct = 100
                open()
            } catch (x: Exception) { e = if (stop) "Đã dừng tải" else (x.message ?: x.javaClass.simpleName) }
            err = e ?: ""
            busy = false; stage = ""
            onDone(e)
        }.start()
    }

    fun delete() { close(); dir.listFiles()?.forEach { it.deleteRecursively() } }

    private fun fetch(u: String): ByteArray {
        val c = conn(u)
        try { if (c.responseCode !in 200..299) throw Exception("HTTP ${c.responseCode}"); return c.inputStream.use { it.readBytes() } } finally { c.disconnect() }
    }

    private fun conn(u: String, from: Long = 0): HttpURLConnection {
        val c = URL(u).openConnection() as HttpURLConnection
        c.connectTimeout = 15000; c.readTimeout = 30000; c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", "EVCarHUD-Nav")
        if (from > 0) c.setRequestProperty("Range", "bytes=$from-")
        return c
    }

    /** Tai noi tiep vao file .part (Range), thu lai 5 lan khi dut mang. */
    private fun getTo(u: String, part: File, size: Long, prog: (Long) -> Unit) {
        var tries = 0
        while (true) {
            if (stop) throw Exception("stop")
            val have = if (part.exists()) part.length() else 0L
            if (size > 0 && have >= size) return
            try {
                val c = conn(u, have)
                try {
                    val code = c.responseCode
                    if (code !in 200..299) throw Exception("HTTP $code")
                    val append = code == 206
                    FileOutputStream(part, append).use { o ->
                        var got = if (append) have else 0L
                        val buf = ByteArray(1 shl 16)
                        c.inputStream.use { i ->
                            while (true) {
                                if (stop) throw Exception("stop")
                                val n = i.read(buf); if (n < 0) break
                                o.write(buf, 0, n); got += n; prog(got)
                            }
                        }
                    }
                } finally { c.disconnect() }
                if (size <= 0 || part.length() >= size) return
            } catch (x: Exception) {
                if (stop || ++tries > 5) throw x
                Thread.sleep(3000L * tries)
            }
        }
    }

    // ---------------------------------------------------------------- phuc vu ban do cho WebView
    private val cors = mapOf("Access-Control-Allow-Origin" to "*", "Cache-Control" to "no-cache")
    private fun resp(mime: String, data: ByteArray, code: Int = 200) =
        WebResourceResponse(mime, null, code, if (code == 200) "OK" else "No Content", cors, ByteArrayInputStream(data))

    /** Tra du lieu ban do tu goi offline cho cac URL OpenFreeMap; null = de WebView tai tu mang. */
    fun intercept(url: String, usePack: Boolean): WebResourceResponse? {
        if (!usePack || !url.startsWith(OFM) || !ready) return null
        val path = url.removePrefix(OFM).substringBefore('?')
        try {
            when {
                path.startsWith("styles/") -> return resp("application/json", File(dStyle, "style.json").readBytes())
                // o ban do: "__vn/z/x/y.pbf" cua goi, va ca URL o online "planet/<ban>/z/x/y.pbf" (trang da nap kieu online truoc khi co goi)
                path.endsWith(".pbf") && !path.startsWith("fonts/") -> {
                    val p = path.removeSuffix(".pbf").split('/').takeLast(3)
                    val z = p[0].toInt(); val x = p[1].toInt(); val y = p[2].toInt()
                    val t = try { tile(z, x, y) } catch (e: Exception) { tErr++; tLast = e.message ?: e.javaClass.simpleName; null }
                    if (t == null) tMiss++ else tOk++
                    return resp("application/x-protobuf", t ?: ByteArray(0))
                }
                path.startsWith("fonts/") -> {
                    val f = File(dStyle, URLDecoder.decode(path, "UTF-8"))
                    return resp("application/x-protobuf", if (f.exists()) f.readBytes() else ByteArray(0))
                }
                path.startsWith("sprites/") || path.contains("sprite") -> {
                    val f = File(dStyle, "sprites/" + path)
                    if (f.exists()) return resp(if (path.endsWith(".png")) "image/png" else "application/json", f.readBytes())
                    return null
                }
                !path.startsWith("planet") -> return null   // lop anh nen (natural earth...): de tai tu mang
                else -> {
                    // TileJSON nguon vector (vd "planet"): tro ve o tile trong goi
                    val tj = JSONObject().put("tilejson", "3.0.0").put("scheme", "xyz").put("minzoom", 0).put("maxzoom", 14)
                        .put("bounds", org.json.JSONArray(listOf(102.1, 8.3, 109.6, 23.4)))
                        .put("tiles", org.json.JSONArray(listOf(OFM + "__vn/{z}/{x}/{y}.pbf")))
                        .put("attribution", "© OpenStreetMap contributors · OpenMapTiles")
                    return resp("application/json", tj.toString().toByteArray())
                }
            }
        } catch (_: Exception) { return resp("application/x-protobuf", ByteArray(0)) }
    }

    @Volatile var tOk = 0; @Volatile var tMiss = 0; @Volatile var tErr = 0; @Volatile var tLast = ""

    @Synchronized private fun tile(z: Int, x: Int, y: Int): ByteArray? {
        val d = db ?: throw Exception("chưa mở gói bản đồ")
        val ty = (1 shl z) - 1 - y
        d.rawQuery("SELECT tile_data FROM tiles WHERE zoom_level=? AND tile_column=? AND tile_row=?", arrayOf("$z", "$x", "$ty")).use { c ->
            if (!c.moveToFirst()) return null
            val b = c.getBlob(0) ?: return null
            return if (b.size > 2 && b[0] == 0x1f.toByte() && b[1] == 0x8b.toByte()) GZIPInputStream(ByteArrayInputStream(b)).use { it.readBytes() } else b
        }
    }
}
