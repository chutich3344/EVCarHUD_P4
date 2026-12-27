package com.evcarhud.nav

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.cos
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Loi dan duong (1 the hien cho ca app). Chay tren luong chinh; viec mang (OSRM / Nominatim / Overpass) chay luong phu.
 *  - Lo trinh: diem di + diem dung + diem den -> OSRM (toi da 3 tuyen) -> nguoi dung chon -> dan duong
 *  - Bam tuyen, di sai > 45 m trong 4 giay -> tu tinh lai tuyen (bao "Dang tim lai duong" len HUD)
 *  - Day len HUD P4: goc O, duong pho W (Overpass, ban kinh 1,5 km), tuyen R, vi tri P 5 lan/giay,
 *    D1 re + gio den, E1 canh bao Waze Mod, N1 da den / diem dung / tim lai duong.
 */
object Core {
    lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val ioRoads = Executors.newSingleThreadExecutor()
    lateinit var hud: HudBle
    lateinit var waze: WazeModLink
    lateinit var prefs: Prefs
    lateinit var cam: CamWifi
    var ui: ((String, JSONObject) -> Unit)? = null      // su kien cho trang HTML
    var fg = false                                      // app dang mo tren man hinh
    private var inited = false

    fun init(ctx: Context) {
        if (inited) return
        inited = true
        app = ctx.applicationContext
        prefs = Prefs(app)
        Offline.init(app)
        TripLog.init(app)
        cam = CamWifi(app)
        hud = HudBle(app) { emitState() }
        hud.onReady = { resendMap() }
        waze = WazeModLink(app, { }) { b -> onWaze(b) }
        voice = Voice(app)
        if (prefs.hudMac.isNotEmpty()) hud.start(prefs.hudMac) else main.postDelayed({ hudAuto() }, 1500)
        if (prefs.srcWaze) waze.start()
        main.post(tick)
    }

    // ------------------------------------------------------------ vi tri
    var lat = 0.0; var lon = 0.0; var brg = 0.0; var kmh = 0.0
    var hasFix = false
    private var fixAt = 0L

    /** Vi tri GPS that (bo qua khi dang chay gia lap). */
    fun onGps(la: Double, lo: Double, speedMs: Float, bearing: Float?) {
        if (sim) return
        onFix(la, lo, speedMs * 3.6, bearing?.toDouble())
    }

    private fun onFix(la: Double, lo: Double, k: Double, b: Double?) {
        if (hasFix && b == null && Geo.dist(lat, lon, la, lo) > 3) brg = Geo.bearing(lat, lon, la, lo)
        if (b != null && k > 3) brg = b
        lat = la; lon = lo; kmh = k; hasFix = true; fixAt = SystemClock.elapsedRealtime()
        ensureOrigin()
        if (active) progress()
        roadsMaybe()
    }

    // ------------------------------------------------------------ lap lo trinh (trang 1, 2)
    var wps = ArrayList<Wp>()          // [diem di, dung..., den]
    var routes: List<Route> = emptyList()
    var chosen = 0

    fun search(q: String, cb: (JSONArray?, String?) -> Unit) {
        val la = if (hasFix) lat else null; val lo = if (hasFix) lon else null
        io.execute {
            val r = try { Router.suggest(q, la, lo) to null } catch (e: Exception) { null to (e.message ?: "lỗi mạng") }
            main.post { cb(r.first, r.second) }
        }
    }

    fun reverse(la: Double, lo: Double, cb: (String) -> Unit) { io.execute { val s = Router.reverse(la, lo); main.post { cb(s) } } }

    fun plan(points: List<Wp>, mode: String, cb: (JSONArray?, String?) -> Unit) {
        wps = ArrayList(points)
        prefs.routeMode = mode
        io.execute {
            // 23/12: diem di la vi tri xe dang chay -> bam vao doan duong CUNG CHIEU xe (bot tuyen hinh chu N qua hem / duong 1 chieu)
            val p0 = points.firstOrNull()
            val bg = if (p0 != null && hasFix && kmh >= 5 && Geo.dist(p0.lat, p0.lon, lat, lon) < 60) brg else null
            val r = try { Router.route(points, mode, bg) to null } catch (e: Exception) { emptyList<Route>() to (e.message ?: "lỗi mạng") }
            main.post {
                routes = r.first
                chosen = 0
                routes.firstOrNull()?.let { prefetchRoads(it.pts[0], it.pts[1]) }   // 23/12: tai san duong pho quanh diem xuat phat -> bam Bat dau HUD co ban do ngay
                val a = JSONArray(); routes.forEach { a.put(it.toJson()) }
                cb(if (r.second == null) a else null, r.second)
            }
        }
    }

    // ------------------------------------------------------------ dan duong (trang 3)
    var active = false; private set
    var sim = false; private set
    var route: Route? = null; private set
    private var rEnu: Enu? = null
    private var rx = DoubleArray(0); private var ry = DoubleArray(0)
    private var seg = 0
    var along = 0.0; private set
    private var offN = 0
    private var offRoute = false
    private var rerouting = false
    private var lastReroute = 0L
    private var nextLeg = 0
    private var arrived = false
    private var simAlong = 0.0
    var simKmh = 50; private set                      // toc do chay thu (+/- 10 tren trang dan duong)
    fun simSpeed(d: Int) { simKmh = (simKmh + d).coerceIn(10, 150); emitState() }
    var simMul = 1; private set                       // 23/12: tua nhanh chay thu 1x 2x 4x 8x (xe giai lap chay nhanh gap n lan, toc do hien van la simKmh)
    fun simRate(m: Int) { simMul = m.coerceIn(1, 16); emitState() }
    private var startedAt = 0L

    fun start(simulate: Boolean): Boolean {
        val r = routes.getOrNull(chosen) ?: return false
        sim = simulate
        simKmh = prefs.simKmh
        if (sim) { lat = r.pts[0]; lon = r.pts[1]; if (r.n > 1) brg = Geo.bearing(r.pts[0], r.pts[1], r.pts[2], r.pts[3]); hasFix = true; fixAt = SystemClock.elapsedRealtime(); ensureOrigin() }
        setRoute(r)
        active = true; arrived = false; nextLeg = 0; offN = 0; simAlong = 0.0
        startedAt = SystemClock.elapsedRealtime()
        roadsMaybe()                                    // 23/12: dung bo duong pho tai san / tai ngay (khong cho nhip 15 s)
        sendPos()
        NavService.start(app)
        vStep = null; vStage = 0; vStartSaid = false
        emitState()
        return true
    }

    fun stop() {
        if (!active) return
        if (sim) hasFix = false                       // 23/12: het chay thu: bo vi tri gia (HUD khong treo ban do o diem gia)
        active = false; sim = false; route = null
        hud.text("D1|0")
        hud.text("E1|-")
        hud.bin(byteArrayOf('C'.code.toByte(), 2))
        hudRx = DoubleArray(0); hudRy = DoubleArray(0)
        emitState()
        NavService.refresh(app)
    }

    private fun setRoute(r: Route) {
        route = r
        val e = Enu(r.pts[0], r.pts[1]); rEnu = e
        rx = DoubleArray(r.n) { e.x(r.pts[2 * it + 1]) }; ry = DoubleArray(r.n) { e.y(r.pts[2 * it]) }
        seg = 0; along = 0.0
        hudSeg = 0
        sendRoute(false)                               // 23/12: khong xoa tuyen tren HUD (truoc: C2 xoa -> ban do tat/bat lai); HUD tu thay khi du goi
        ui?.invoke("route", r.toJson())
    }

    /** Bam vi tri len tuyen: tim doan gan nhat quanh doan hien tai. */
    private fun progress() {
        val r = route ?: return
        val e = rEnu ?: return
        val px = e.x(lon); val py = e.y(lat)
        var bd = Double.MAX_VALUE; var bi = seg; var bt = 0.0
        val a = (seg - 3).coerceAtLeast(0); val b = (seg + 80).coerceAtMost(r.n - 2)
        for (i in a..b) {
            val (d, t) = Geo.segProj(px, py, rx[i], ry[i], rx[i + 1], ry[i + 1])
            if (d < bd) { bd = d; bi = i; bt = t }
        }
        if (bd > 80) {                              // lac xa (vd. vua doi tuyen): quet ca tuyen
            for (i in 0 until r.n - 1) {
                val (d, t) = Geo.segProj(px, py, rx[i], ry[i], rx[i + 1], ry[i + 1])
                if (d < bd) { bd = d; bi = i; bt = t }
            }
        }
        seg = bi
        along = r.cum[bi] + (r.cum[bi + 1] - r.cum[bi]) * bt
        offRoute = bd > 45
        if (!sim && offRoute) offN++ else offN = 0
        if (offN >= 4) reroute()
        // diem dung / da den
        val ends = r.legEnds
        if (nextLeg < ends.size - 1 && along >= ends[nextLeg] - 25) {
            val name = wps.getOrNull(nextLeg + 1)?.name ?: ""
            banner('S', "Đã tới điểm dừng · $name")
            nextLeg++
        }
        if (!arrived && (r.dist - along < 25 || (along > r.dist - 60 && Geo.dist(lat, lon, wps.last().lat, wps.last().lon) < 30))) {
            arrived = true
            banner('A', "Đã đến nơi · ${wps.lastOrNull()?.name ?: ""}")
            main.postDelayed({ if (arrived) stop() }, 10000)
        }
    }

    private fun reroute() {
        val now = SystemClock.elapsedRealtime()
        if (rerouting || now - lastReroute < 12000 || wps.size < 2) return
        rerouting = true; lastReroute = now; offN = 0
        banner('R', "Đang tìm lại đường…")
        val rest = ArrayList<Wp>()
        rest += Wp(lat, lon, "Vị trí xe")
        rest.addAll(wps.drop(nextLeg + 1))
        val b = brg
        io.execute {
            val r = try { Router.route(rest, prefs.routeMode, b, preferOffline = true).firstOrNull() } catch (_: Exception) { null }
            main.post {
                rerouting = false
                if (r == null || !active) return@post
                wps = ArrayList(listOf(wps.first()) + rest.drop(1)); nextLeg = 0
                setRoute(r)
            }
        }
    }

    private fun banner(kind: Char, text: String) {
        hud.text("N1|$kind|${clean(text, 60)}")
        if (prefs.voice) voice?.say(when (kind) {
            'A' -> "Bạn đã đến nơi"; 'S' -> "Đã tới điểm dừng"; 'R' -> "Bạn đã đi lệch tuyến. Đang tìm lại đường"; else -> text
        }, true)
        ui?.invoke("banner", JSONObject().put("kind", kind.toString()).put("text", text))
        if (kind == 'A' || kind == 'S') Beep.play(if (kind == 'A') 3 else 2) else Beep.play(1)
    }

    private fun nextStep(): Step? = route?.steps?.firstOrNull { it.at > along + 3 }

    // ------------------------------------------------------------ giong noi
    var voice: Voice? = null
    private var vStep: Step? = null; private var vStage = 0; private var vStartSaid = false
    /** Doc moi buoc re 3 lan: ~500 m (hoac luc bat dau neu gan hon), ~150 m, luc toi. */
    private fun speakTurn() {
        val v = voice ?: return
        val s = nextStep() ?: return
        val d = (s.at - along).toInt()
        if (s !== vStep) { vStep = s; vStage = 0 }
        val name = stepName(s).let { if (it.isEmpty() || it.startsWith("Rẽ") || it.startsWith("Đi")) "" else " vào $it" }
        val what = Voice.turnText(s.turn, s.exit)
        val far = if (kmh > 70) 1000 else 500
        if (!vStartSaid) { vStartSaid = true; v.say("Bắt đầu dẫn đường. Còn ${Voice.distText(remainM().toInt())}"); if (d > far + 100) return }
        when {
            vStage < 1 && d in (far / 2 + 50)..(far + 60) -> { vStage = 1; v.say("Còn ${Voice.distText(d)}, $what$name") }
            vStage < 2 && d in 60..180 -> { vStage = 2; v.say("Phía trước ${Voice.distText(d)}, $what") }
            vStage < 3 && d < 35 && s.turn != 1 -> { vStage = 3; v.say(what.replaceFirstChar { it.uppercase() } + name) }
            vStage == 0 && d < far / 2 + 50 -> vStage = 1             // buoc ke sat (vua re xong): bo moc xa
        }
    }
    private var vAlertAt = 0L
    private fun speakAlert(e1: String) {
        val p = e1.split('|'); val c = p.getOrNull(1)?.toIntOrNull() ?: return; val d = p.getOrNull(2)?.toIntOrNull() ?: -1
        val now = SystemClock.elapsedRealtime(); if (now - vAlertAt < 8000) return
        val t = when (c) { 1 -> "cảnh sát"; 2, 3, in 40..46 -> "camera phạt nguội"; 5 -> "tai nạn"; 6 -> "kẹt xe"; 13 -> "xe dừng bên đường"; else -> return }
        vAlertAt = now
        voice?.say(if (d > 0) "Chú ý, $t phía trước ${Voice.distText(d)}" else "Chú ý, $t")
    }

    private fun remainM() = ((route?.dist ?: 0.0) - along).coerceAtLeast(0.0)
    private fun remainS(): Double { val r = route ?: return 0.0; return if (r.dist > 0) r.dur * remainM() / r.dist else 0.0 }
    private fun eta(): String = SimpleDateFormat("HH:mm", Locale.US).format(Date(System.currentTimeMillis() + (remainS() * 1000).toLong()))

    private fun d1(): String {
        val g = if (prefs.gmNav) GmapsListener.fresh() else null     // 23/12: dan theo Google Maps -> the re lay tu thong bao GMaps
        if (!active) return if (g != null) "D1|${g.turn}|${g.dist}|0|${g.remM.coerceAtLeast(0)}|${g.remMin}|${g.eta}|${clean(g.street, 32)}" else "D1|0"
        if (g != null && !arrived) return "D1|${g.turn}|${g.dist}|0|${remainM().roundToInt()}|${((remainS() + 59) / 60).toInt()}|${g.eta.ifEmpty { eta() }}|${clean(g.street, 32)}"
        if (arrived) return "D1|17|0|0|0|0|${eta()}|${clean(wps.lastOrNull()?.name ?: "", 32)}"
        val s = nextStep()
        val trn = s?.turn ?: 1
        val dist = ((s?.at ?: route!!.dist) - along).roundToInt().coerceAtLeast(0)
        return "D1|$trn|$dist|${s?.exit ?: 0}|${remainM().roundToInt()}|${((remainS() + 59) / 60).toInt()}|${eta()}|${clean(stepName(s), 32)}"
    }

    /** Ten duong sau cho re: OSRM de trong (duong noi khu) -> ten duong OSM gan diem sau cho re 20 m -> chu theo kieu re. */
    private val nameCache = HashMap<Step, String>()
    private fun stepName(s: Step?): String {
        if (s == null) return ""
        if (s.name.isNotEmpty()) return s.name
        nameCache[s]?.let { return it }
        var n = ""
        val r = route; val e = enu
        if (r != null && e != null && ways.isNotEmpty()) {
            val target = s.at + 20
            var i = 0
            while (i < r.n - 2 && r.cum[i + 1] < target) i++
            val f = ((target - r.cum[i]) / (r.cum[i + 1] - r.cum[i]).coerceAtLeast(0.1)).coerceIn(0.0, 1.0)
            val la = r.pts[2 * i] + (r.pts[2 * i + 2] - r.pts[2 * i]) * f
            val lo = r.pts[2 * i + 1] + (r.pts[2 * i + 3] - r.pts[2 * i + 1]) * f
            val px = e.x(lo); val py = e.y(la)
            var bd = 20.0
            for (k in wx.indices) {
                if (ways[k].name.isEmpty()) continue
                val xs = wx[k]; val ys = wy[k]
                for (q in 0 until xs.size - 1) {
                    val d = Geo.segProj(px, py, xs[q], ys[q], xs[q + 1], ys[q + 1]).first
                    if (d < bd) { bd = d; n = ways[k].name }
                }
            }
        }
        if (n.isEmpty()) n = when (s.turn) {
            2, 4, 6 -> "Rẽ trái"; 3, 5, 7 -> "Rẽ phải"; 8 -> "Quay đầu"; 11 -> "Vào vòng xuyến"
            13 -> "Đi nhánh trái"; 14 -> "Đi nhánh phải"; 17 -> "Điểm đến"; else -> "Đi thẳng"
        } else nameCache[s] = n                                  // chi nho khi tim thay (duong pho co the tai sau)
        return n
    }

    private fun clean(s: String, n: Int) = s.replace('|', '/').replace('\n', ' ').trim().take(n)

    // ------------------------------------------------------------ Waze Mod (Data API)
    private var wzLim = 0
    private var wzAt = 0L
    private var wzAlert: String = "E1|-"
    var wzStreet = ""
    private var wzNav = false; private var wzN = 0

    private fun onWaze(b: Bundle?) {
        if (b == null) { wzLim = 0; wzAlert = "E1|-"; emitState(); return }
        wzAt = SystemClock.elapsedRealtime()
        wzLim = b.getInt("speed_limit", 0)
        wzStreet = b.getString("current_street") ?: ""
        wzNav = b.getBoolean("navigating", false); wzN++
        var a = "E1|-"
        @Suppress("DEPRECATION") val al = b.getParcelableArray("alerts")
        val got = ArrayList<Triple<Int, Int, Int>>()                  // 23/12: 2 canh bao gan nhat (HUD hien hang thu 2)
        if (al != null) for (p in al) {
            val x = p as? Bundle ?: continue
            val t = x.getInt("type", 0); if (t <= 0) continue
            val v = if (t == 6) x.getInt("jam_delay_min", 0) else x.getInt("value", 0)
            got += Triple(t, x.getInt("distance_m", -1), v)
        }
        got.sortBy { if (it.second < 0) Int.MAX_VALUE else it.second }
        if (got.isNotEmpty()) {
            val f = got[0]
            a = "E1|${f.first}|${f.second}|W|${f.third}"
            if (got.size > 1) { val g = got[1]; a += "|${g.first}|${g.second}|${g.third}" }
        }
        wzAlert = a
    }

    private fun wazeFresh() = prefs.srcWaze && waze.ok && SystemClock.elapsedRealtime() - wzAt < 6000

    // ------------------------------------------------------------ ban do tren HUD
    private var enu: Enu? = null
    private var ways: List<Way> = emptyList()
    private var wx: List<DoubleArray> = emptyList(); private var wy: List<DoubleArray> = emptyList()
    private var roadsLat = 0.0; private var roadsLon = 0.0; private var roadsAt = 0L
    private var roadsBusy = false
    private var roadsInfo = "chưa tải đường phố"
    private var hudRx = DoubleArray(0); private var hudRy = DoubleArray(0)
    private var hudSeg = 0
    private var osmLim = 0; private var osmEst = false
    private var osmHw = false; private var osmMin = 0; private var hwTag = 0   // hwTag 0 CAO TOC, 1 LOI RA, 2 TRAM DUNG
    private var rests: List<DoubleArray> = emptyList()          // 23/12: dang tren cao toc (OSM motorway) + toc do toi thieu

    private fun le16(b: ByteArray, o: Int, v: Int) { b[o] = v.toByte(); b[o + 1] = (v shr 8).toByte() }
    private fun le32(b: ByteArray, o: Int, v: Int) { for (i in 0..3) b[o + i] = (v shr (8 * i)).toByte() }
    private fun c16(v: Double) = v.roundToInt().coerceIn(-32000, 32000)

    private fun ensureOrigin() {
        val e = enu
        if (e != null && Geo.dist(e.lat0, e.lon0, lat, lon) < 20000) return
        enu = Enu(lat, lon)
        resendMap()
    }

    /** Gui lai toan bo ban do (HUD vua noi lai / doi goc). */
    fun resendMap() {
        val e = enu ?: return
        val o = ByteArray(9); o[0] = 'O'.code.toByte()
        le32(o, 1, (e.lat0 * 1e7).roundToInt()); le32(o, 5, (e.lon0 * 1e7).roundToInt())
        hud.bin(o)
        lastLab = ""
        sendWays()
        if (active) sendRoute()
    }

    private fun roadsMaybe() {
        if (roadsBusy || !hasFix) return
        val now = SystemClock.elapsedRealtime()
        val dd = if (roadsAt == 0L) 1e9 else Geo.dist(roadsLat, roadsLon, lat, lon)
        val moved = dd > 800
        if (!moved || now - roadsAt < 15000 && dd < 3000) return     // nhay xa (bat dau chay thu): tai ngay
        if (!(active || fg || hud.ready)) return
        val pw = preWays
        if (pw != null && Geo.dist(preLat, preLon, lat, lon) < 500) {
            preWays = null; roadsAt = now; roadsLat = preLat; roadsLon = preLon
            roadsInfo = "${pw.size} đoạn đường phố"; ways = pw; rests = preRest; sendWays(dd > 1500); return
        }
        roadsBusy = true; roadsAt = now
        val la = lat; val lo = lon
        ioRoads.execute {
            var e: String? = null
            val w = try { Router.ways(la, lo, 1500) } catch (x: Exception) { e = x.message ?: x.javaClass.simpleName; null }
            val rs = Router.lastRest
            main.post {
                roadsBusy = false
                if (w == null) { roadsInfo = "lỗi tải đường phố ($e)"; roadsAt = SystemClock.elapsedRealtime() - 5000; return@post }
                roadsInfo = "${w.size} đoạn đường phố"
                roadsLat = la; roadsLon = lo
                ways = w; rests = rs
                sendWays(Geo.dist(la, lo, lastWaysLat, lastWaysLon) > 1500)
            }
        }
    }

    private var preRest: List<DoubleArray> = emptyList()
    private var preWays: List<Way>? = null; private var preLat = 0.0; private var preLon = 0.0
    private fun prefetchRoads(la: Double, lo: Double) {
        if (hasFix && Geo.dist(la, lo, lat, lon) < 500) return
        if (preWays != null && Geo.dist(la, lo, preLat, preLon) < 300) return
        ioRoads.execute {
            val w = try { Router.ways(la, lo, 1500) } catch (_: Exception) { null }
            val rs = Router.lastRest
            if (w != null) main.post { preWays = w; preRest = rs; preLat = la; preLon = lo }
        }
    }
    private var lastWaysLat = 0.0; private var lastWaysLon = 0.0

    /** jump: vung moi xa vung cu -> xoa va ve dan (C 1|4); con lai nhan ngam roi doi 1 lan (C 4 ... C 8), ban do khong chap chon. */
    private fun sendWays(jump: Boolean = false) {
        val e = enu ?: return
        if (ways.isEmpty()) return
        lastWaysLat = lat; lastWaysLon = lon
        val cx = e.x(lon); val cy = e.y(lat)
        val xs = ways.map { w -> DoubleArray(w.lon.size) { e.x(w.lon[it]) } }
        val ys = ways.mapIndexed { i, w -> DoubleArray(w.lat.size) { e.y(ways[i].lat[it]) } }
        wx = xs; wy = ys
        // gan xe truoc, duong lon truoc
        val order = ways.indices.sortedBy { i -> var m = Double.MAX_VALUE; for (k in xs[i].indices) m = minOf(m, hypot(xs[i][k] - cx, ys[i][k] - cy)); m - ways[i].cls * 300 }
        hud.dropWays()
        hud.bin(byteArrayOf('C'.code.toByte(), (if (jump) 5 else 4).toByte()))
        var pkt = ByteArray(HudBle.MAX); var n = 2; var seq = 0
        pkt[0] = 'W'.code.toByte()
        var total = 0; var cnt = 0
        fun flush() { if (n > 2) { pkt[1] = (seq++).toByte(); hud.bin(pkt.copyOf(n)) }; pkt = ByteArray(HudBle.MAX); pkt[0] = 'W'.code.toByte(); n = 2 }
        for (i in order) {
            val keep = Geo.simplify(xs[i], ys[i], 3.0)
            var k0 = 0
            while (k0 < keep.size - 1) {
                val k1 = minOf(keep.size, k0 + 50)
                val c = k1 - k0
                if (total + c > 12000 || cnt >= 2000) { flush(); hud.bin(byteArrayOf('C'.code.toByte(), 8)); return }
                if (n + 2 + 4 * c > HudBle.MAX) flush()
                pkt[n] = ways[i].cls.toByte(); pkt[n + 1] = c.toByte(); n += 2
                for (k in k0 until k1) { le16(pkt, n, c16(xs[i][keep[k]])); le16(pkt, n + 2, c16(ys[i][keep[k]])); n += 4 }
                total += c; cnt++
                k0 = k1 - 1
            }
        }
        flush()
        hud.bin(byteArrayOf('C'.code.toByte(), 8))
    }

    /** 23/12: goi 'S' ten pho chinh phia truoc xe (HUD ve chu len ban do). Gui khi doi, toi da 8 ten. */
    private var lastLab = ""
    private fun sendLabels() {
        val e = enu ?: return
        val xs = wx; val ys = wy
        if (xs.size != ways.size) return
        val cx = e.x(lon); val cy = e.y(lat)
        val hr = Math.toRadians(hdgOut()); val sh = sin(hr); val chh = cos(hr)
        val best = HashMap<String, Triple<Double, Double, Double>>()      // ten -> (diem, x, y)
        for (i in ways.indices) {
            val w = ways[i]
            if (w.name.isEmpty() || w.cls < 1 && xs[i].size < 6) continue
            for (k in xs[i].indices) {
                val dx = xs[i][k] - cx; val dy = ys[i][k] - cy
                val fw = dx * sh + dy * chh; val lt = dx * chh - dy * sh
                if (fw < -30 || fw > 450 || abs(lt) > 220) continue
                val d = hypot(dx, dy)
                if (d < 45) continue
                val sc = d - w.cls * 60
                val o = best[w.name]
                if (o == null || sc < o.first) best[w.name] = Triple(sc, xs[i][k], ys[i][k])
            }
        }
        val pick = best.entries.sortedBy { it.value.first }.take(8)
        val sig = pick.joinToString(";") { "${it.key}@${(it.value.second / 25).roundToInt()},${(it.value.third / 25).roundToInt()}" }
        if (sig == lastLab) return
        lastLab = sig
        val out = java.io.ByteArrayOutputStream()
        out.write('S'.code); out.write(pick.size)
        for ((nm, v) in pick) {
            var bs = nm.toByteArray(Charsets.UTF_8)
            if (bs.size > 31) { var c = 31; while (c > 0 && (bs[c].toInt() and 0xC0) == 0x80) c--; bs = bs.copyOf(c) }
            val h = ByteArray(5); le16(h, 0, c16(v.second)); le16(h, 2, c16(v.third)); h[4] = bs.size.toByte()
            out.write(h); out.write(bs)
            if (out.size() > HudBle.MAX - 40) break
        }
        hud.bin(out.toByteArray())
    }

    private fun sendRoute(clear: Boolean = true) {
        val e = enu ?: return
        val r = route ?: return
        val xs = DoubleArray(r.n) { e.x(r.pts[2 * it + 1]) }; val ys = DoubleArray(r.n) { e.y(r.pts[2 * it]) }
        var tol = 3.0                                  // 23/12: 2 m -> 3 m, toi da 1500 diem (~26 goi) cho HUD nhan nhanh; vach van bam duong
        var keep = Geo.simplify(xs, ys, tol)
        while (keep.size > 1500) { tol *= 1.4; keep = Geo.simplify(xs, ys, tol) }
        hudRx = DoubleArray(keep.size) { xs[keep[it]] }; hudRy = DoubleArray(keep.size) { ys[keep[it]] }
        if (clear) { hudSeg = 0; hud.bin(byteArrayOf('C'.code.toByte(), 2)) }
        val tot = keep.size
        var i0 = 0
        while (i0 < tot) {
            val c = minOf(59, tot - i0)
            val b = ByteArray(5 + 4 * c); b[0] = 'R'.code.toByte()
            le16(b, 1, i0); le16(b, 3, tot)
            for (k in 0 until c) { le16(b, 5 + 4 * k, c16(hudRx[i0 + k])); le16(b, 7 + 4 * k, c16(hudRy[i0 + k])) }
            hud.bin(b)
            i0 += c
        }
    }

    private fun limitNow(): Int {
        if (wazeFresh() && wzLim > 0) return wzLim
        return osmLim
    }
    /** Bien dang dung la so uoc tinh theo luat (OSM khong ghi maxspeed). */
    private fun limitEst() = !(wazeFresh() && wzLim > 0) && osmEst && osmLim > 0

    /** Huong gui HUD/ban do: dung yen thi GPS khong co huong -> lay huong doan tuyen phia truoc. */
    private fun hdgOut(): Double {
        if (kmh >= 5 || !active || hudRx.size < 2) return brg
        val i = hudSeg.coerceIn(0, hudRx.size - 2)
        var j = i + 1
        while (j < hudRx.size - 1 && Math.hypot(hudRx[j] - hudRx[i], hudRy[j] - hudRy[i]) < 8) j++
        return (atan2(hudRx[j] - hudRx[i], hudRy[j] - hudRy[i]) * 180 / PI + 360) % 360
    }

    /** Toc do toi da tu OSM: duong gan nhat trong 25 m co the maxspeed. */
    private fun osmLimit() {
        val e = enu ?: return
        val px = e.x(lon); val py = e.y(lat)
        var bd = 25.0; var lim = 0; var near = -1
        for (i in wx.indices) {
            val xs = wx[i]; val ys = wy[i]
            for (k in 0 until xs.size - 1) {
                val d = Geo.segProj(px, py, xs[k], ys[k], xs[k + 1], ys[k + 1]).first
                if (d < bd) {
                    // cung huong voi xe moi tinh (duong song song gan nhau)
                    val h = (atan2(xs[k + 1] - xs[k], ys[k + 1] - ys[k]) * 180 / PI + 360) % 360
                    val ad = Geo.angDiff(h, brg)
                    if (kmh < 5 || ad < 35 || ad > 145) { bd = d; lim = ways[i].maxspeed; near = i }
                }
            }
        }
        osmEst = false
        osmHw = near >= 0 && ways[near].fast
        osmMin = if (osmHw) ways[near].minspeed.takeIf { it > 0 } ?: 60 else 0     // cao toc VN: toi thieu 60 neu OSM khong ghi
        hwTag = 0
        if (osmHw) {
            val ns = nextStep()
            if (active && ns != null && ns.ramp && ns.at - along < 1500) hwTag = 1
            else {
                val hr = Math.toRadians(brg); val sh = sin(hr); val chh = cos(hr)
                for (r in rests) {
                    val dx = e.x(r[1]) - px; val dy = e.y(r[0]) - py
                    val fw = dx * sh + dy * chh
                    if (fw in 0.0..2000.0 && abs(dx * chh - dy * sh) < 400) { hwTag = 2; break }
                }
            }
        }
        if (lim == 0 && near >= 0 && !ways[near].fast) {      // OSM khong ghi: theo luat VN (khu dan cu) 50, duong doi 60
            val w = ways[near]
            lim = if (w.oneway && w.cls >= 1) 60 else 50
            osmEst = true
        }
        osmLim = lim
    }

    private fun sendPos() {
        val e = enu ?: return
        var x = e.x(lon); var y = e.y(lat)
        var idx = 0xFFFF
        if (active && hudRx.size > 1) {
            var bd = Double.MAX_VALUE; var bi = hudSeg; var bt = 0.0
            val a = (hudSeg - 2).coerceAtLeast(0); val b = (hudSeg + 60).coerceAtMost(hudRx.size - 2)
            for (i in a..b) { val (d, t) = Geo.segProj(x, y, hudRx[i], hudRy[i], hudRx[i + 1], hudRy[i + 1]); if (d < bd) { bd = d; bi = i; bt = t } }
            if (bd > 60) for (i in 0 until hudRx.size - 1) { val (d, t) = Geo.segProj(x, y, hudRx[i], hudRy[i], hudRx[i + 1], hudRy[i + 1]); if (d < bd) { bd = d; bi = i; bt = t } }
            hudSeg = bi; idx = bi
            if (bd < 45) {                                   // dang tren tuyen (cung nguong lech tuyen cua app): ve xe dung giua vach xanh
                x = hudRx[bi] + (hudRx[bi + 1] - hudRx[bi]) * bt
                y = hudRy[bi] + (hudRy[bi + 1] - hudRy[bi]) * bt
            }
        }
        val p = ByteArray(19); p[0] = 'P'.code.toByte()
        p[17] = osmMin.coerceIn(0, 255).toByte(); p[18] = ((if (osmHw) 1 else 0) or (hwTag shl 1)).toByte()   // 23/12: byte17 toc do toi thieu, byte18 bit0 cao toc (fw cu chi doc 17 byte)
        le32(p, 1, (x * 100).roundToInt()); le32(p, 5, (y * 100).roundToInt())
        le16(p, 9, ((hdgOut() % 360) * 100).roundToInt()); le16(p, 11, (kmh * 10).roundToInt().coerceIn(0, 65000))
        le16(p, 13, idx); p[15] = limitNow().coerceIn(0, 255).toByte(); p[16] = ((if (active) 1 else 0) or (if (prefs.mapIdle) 2 else 0) or (if (prefs.hudPortrait) 4 else 0) or (if (limitEst()) 8 else 0) or (if (prefs.hudTheme >= 0) (prefs.hudTheme + 1) shl 4 else 0)).toByte()   // bit4-5: 1 tu dong 2 ngay 3 dem   // bit1: ban do ca khi khong dan, bit2: HUD doc
        hud.pos(p)
    }

    // ------------------------------------------------------------ nhip 5 lan/giay
    private var tk = 0
    private var lastD1 = ""; private var lastE1 = ""; private var d1At = 0L
    private val tick: Runnable = object : Runnable {
        override fun run() {
            main.postDelayed(this, 200)
            tk++
            if (active && tk % 100 == 0 && hud.backlog < 20) sendRoute(false)   // 23/12: gui lai tuyen 20 s/lan: HUD tu sua neu lo mat goi
            if (sim && active) simStep(0.2 * simMul)
            val fresh = hasFix && SystemClock.elapsedRealtime() - fixAt < 5000
            if (fresh && (active || prefs.mapIdle || prefs.hudPortrait || tk % 5 == 0)) sendPos()   // khong dan: 1 lan/giay de HUD hien o "NAV" + biet huong doc
            if (tk % 15 == 0 && hasFix) sendLabels()       // 23/12: ten pho len HUD 3 s/lan (chi gui khi doi)
            if (tk % 5 == 0 && TripLog.on) tripLine()
            if (tk % 5 == 0) {
                osmLimit()
                val now = SystemClock.elapsedRealtime()
                val d = d1()
                if (d != lastD1 || (d != "D1|0" && now - d1At > 3000)) { hud.text(d); lastD1 = d; d1At = now }
                if (active && !arrived && prefs.voice) speakTurn()
                val e1 = if (wazeFresh()) wzAlert else "E1|-"
                if (e1 != lastE1 && e1 != "E1|-" && prefs.voice) speakAlert(e1)
                if (e1 != lastE1 || (e1 != "E1|-" && tk % 15 == 0)) { hud.text(e1); lastE1 = e1 }
                emitState()
            }
            if (laneLeft > 0) laneStep()
        }
    }

    // ------------------------------------------------------------ chay gia lap doc tuyen
    private fun simStep(dt: Double) {
        val r = route ?: return
        val ns = nextStep()
        val toTurn = (ns?.at ?: r.dist) - simAlong
        val target = (if (toTurn < 60) 25.0 else if (toTurn < 150) 38.0 else simKmh.toDouble()).coerceAtMost(simKmh.toDouble())
        val k = kmh + (target - kmh).coerceIn(-12 * dt * 3.6, 6 * dt * 3.6)
        simAlong = (simAlong + k / 3.6 * dt).coerceAtMost(r.dist)
        var i = 0
        while (i < r.n - 2 && r.cum[i + 1] < simAlong) i++
        val t = if (r.cum[i + 1] > r.cum[i]) (simAlong - r.cum[i]) / (r.cum[i + 1] - r.cum[i]) else 0.0
        val la = r.pts[2 * i] + (r.pts[2 * i + 2] - r.pts[2 * i]) * t
        val lo = r.pts[2 * i + 1] + (r.pts[2 * i + 3] - r.pts[2 * i + 1]) * t
        val b = Geo.bearing(r.pts[2 * i], r.pts[2 * i + 1], r.pts[2 * i + 2], r.pts[2 * i + 3])
        onFix(la, lo, k, b)
    }

    // ------------------------------------------------------------ thu man lan tren HUD (gia lap goi L2)
    private var laneLeft = 0
    private var laneView = 'T'
    private var laneT = 0.0
    fun laneDemo(view: Char) { laneView = view; laneLeft = 5 * 30; laneT = 0.0 }
    private fun laneStep() {
        laneLeft--; laneT += 0.2
        val lane = if ((laneT / 8).toInt() % 2 == 0) 3 else 2
        val lead = (32 + 8 * kotlin.math.sin(laneT / 3)).roundToInt()
        hud.text("L2|5|$lane|${70 + (laneT.toInt() % 20)}|$lead|$laneView|${72 + (laneT.toInt() % 12)}|80|60|1|Thử màn làn từ camera")
    }

    /** Chua chon HUD: tu quet, lay HUD manh song nhat (hoac may Waze/GOFA dang noi). */
    private var autoBusy = false
    fun hudAuto() {
        if (autoBusy || hud.ready) return
        autoBusy = true
        try {
            hud.scan { l ->
                autoBusy = false
                val f = l.firstOrNull { it.name.startsWith("EVHUD") } ?: l.firstOrNull() ?: return@scan
                prefs.hudMac = f.mac; prefs.hudName = f.name.removeSuffix(" (đang nối)")
                hud.start(f.mac)
                emitState()
            }
        } catch (_: Exception) { autoBusy = false }
    }

    /** 23/12: 1 dong log/giay khi bat "Ghi log chuyen di". */
    private fun tripLine() {
        val o = JSONObject()
        o.put("fix", hasFix).put("lat", lat).put("lon", lon).put("kmh", kmh.roundToInt()).put("brg", brg.roundToInt())
            .put("fixAge", if (fixAt > 0) SystemClock.elapsedRealtime() - fixAt else -1).put("sim", sim)
            .put("lim", limitNow()).put("limEst", limitEst()).put("osmLim", osmLim).put("wzLim", if (wazeFresh()) wzLim else 0)
            .put("hw", osmHw).put("hwTag", hwTag).put("minLim", osmMin)
            .put("nav", active).put("along", along.roundToInt()).put("seg", seg).put("off", offRoute).put("rer", rerouting)
            .put("d1", lastD1).put("e1", lastE1).put("gmNav", prefs.gmNav)
            .put("gm", GmapsListener.fresh()?.let { "${it.turn}|${it.dist}|${it.street}" } ?: "")
            .put("hud", hud.ready).put("backlog", hud.backlog).put("ways", ways.size).put("roads", roadsInfo)
            .put("hudSeg", hudSeg).put("wz", if (prefs.srcWaze) waze.ok else false)
        TripLog.line(o)
    }

    // ------------------------------------------------------------ trang thai cho giao dien
    fun stateJson(): JSONObject {
        val o = JSONObject()
        o.put("fix", hasFix).put("lat", lat).put("lon", lon).put("brg", hdgOut()).put("kmh", kmh.roundToInt()).put("lim", limitNow()).put("limEst", limitEst()).put("hw", osmHw).put("minLim", osmMin).put("hwTag", hwTag)
        o.put("hud", hud.state).put("hudName", prefs.hudName).put("hudOk", hud.ready).put("hudMap", hud.hasMap).put("backlog", hud.backlog)
        o.put("waze", if (prefs.srcWaze) waze.status else "tắt").put("wazeOk", prefs.srcWaze && waze.ok)
        val age = if (wzAt > 0) ((SystemClock.elapsedRealtime() - wzAt) / 1000).toInt() else -1
        o.put("wzDiag", if (age < 0) "chưa nhận gói nào" else "gói #$wzN · ${age}s trước · biển ${if (wzLim > 0) wzLim else "không có"} · ${if (wzAlert != "E1|-") "có cảnh báo" else "không cảnh báo"} · Waze ${if (wzNav) "đang dẫn" else "không dẫn"}")
        o.put("gm", GmapsListener.fresh()?.let { "${it.dist} m ${it.street}" } ?: "").put("active", active).put("sim", sim).put("simKmh", simKmh).put("simMul", simMul).put("arrived", arrived).put("off", offRoute).put("rerouting", rerouting)
        if (active) {
            val s = nextStep()
            o.put("turn", s?.turn ?: 1).put("dist", ((s?.at ?: route!!.dist) - along).roundToInt()).put("street", stepName(s))
                .put("remainM", remainM().roundToInt()).put("remainMin", ((remainS() + 59) / 60).toInt()).put("eta", eta())
                .put("along", along).put("total", route!!.dist).put("nextLeg", nextLeg)
            if (wazeFresh() && wzAlert != "E1|-") {
                o.put("alert", wzAlert)
                val f = wzAlert.split('|')
                o.put("alertName", Alerts.name(f.getOrNull(1)?.toIntOrNull() ?: 0, f.getOrNull(4)?.toIntOrNull() ?: 0))
            }
        }
        o.put("wstreet", wzStreet).put("roads", roadsInfo)
        return o
    }

    private fun emitState() { ui?.invoke("state", stateJson()) }
}
