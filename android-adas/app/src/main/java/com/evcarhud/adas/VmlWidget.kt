package com.evcarhud.adas

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.ImageView
import android.widget.RemoteViews
import android.widget.TextView
import java.io.File
import java.util.zip.CRC32

/**
 * Doc tin VietMap Live (VML) qua widget man hinh chinh cua VML (VMAlertWidgetProvider), khong can mach cau SPP.
 * App LANE lam "launcher thu nho": giu 1 AppWidgetHost, nguoi dung cho phep gan widget 1 lan (ACTION_APPWIDGET_BIND),
 * sau do moi lan VML cap nhat widget thi he thong day RemoteViews sang day -> doc chu trong cac o theo ten id cua VML.
 *
 * Id view (VML 3.4.3, doi chieu tai lieu cong dong morphe-patches, chi lay ten id, code viet moi):
 *   current_speed_textview (toc do GPS), speed_limit_widget_text_view (bien hien tai),
 *   moi o canh bao sap toi: warning_speed_distance_text_view (khoang cach), warning_speed_limit_widget_text_view (bien sap toi),
 *   warning_alert_image (icon canh bao khac: camera, den do...), 2 o: {al,h,u,sq,v}_upcoming_alert_{left,right}.
 * Icon canh bao la anh -> bam CRC 16x16 thanh ma 8 ky tu; ma da biet doi ra ma canh bao HLP (ICON_CODE), ma moi luu PNG de gan nhan sau.
 * Moi ham chay tren luong chinh.
 */
class VmlWidget(private val ctx: Context, private val log: (String) -> Unit, private val onData: (Data?) -> Unit) :
    AppWidgetHost(ctx, HOST_ID) {

    /** 1 o canh bao: m = met toi; lim = bien toc do sap toi (0 = khong phai bien toc do); icon = ma anh; code = ma HLP (0 = chua biet). */
    data class Alert(val m: Int, val lim: Int, val icon: String?, val code: Int)
    data class Data(val speed: Int, val limit: Int, val alerts: List<Alert>, val at: Long)

    @Volatile var status = "chưa gắn widget"; private set
    var latest: Data? = null; private set
    private val main = Handler(Looper.getMainLooper())
    private val prefs = ctx.getSharedPreferences("vml", Context.MODE_PRIVATE)
    private var view: AppWidgetHostView? = null
    private var ids: Ids? = null
    private var listening = false
    private val iconCache = HashMap<Int, String>()   // identityHashCode(bitmap/drawable) -> ma, tranh ve lai moi lan
    private val seenIcons = HashSet<String>()
    private val expire = Runnable { if (latest != null) { latest = null; set("VML im > ${EXPIRE_MS / 1000} s"); onData(null) } }

    val boundId get() = prefs.getInt(KEY, AppWidgetManager.INVALID_APPWIDGET_ID)
    val bound get() = providerInfo(boundId) != null

    fun installed(): String? = try { ctx.packageManager.getPackageInfo(PKG, 0).versionName ?: "?" } catch (_: Exception) { null }

    fun available(): Boolean = try {
        AppWidgetManager.getInstance(ctx).getInstalledProvidersForPackage(PKG, null).any { it.provider == PROVIDER }
    } catch (_: Exception) { false }

    private fun providerInfo(id: Int): AppWidgetProviderInfo? {
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return null
        return try { AppWidgetManager.getInstance(ctx).getAppWidgetInfo(id)?.takeIf { it.provider == PROVIDER } } catch (_: Exception) { null }
    }

    private fun set(s: String) { if (s != status) log("VML $s"); status = s }

    /** Goi tu MainActivity: xin id moi; true = he thong cho gan ngay (khong can hoi). */
    fun allocate(): Pair<Int, Boolean> {
        val id = allocateAppWidgetId()
        val ok = try { AppWidgetManager.getInstance(ctx).bindAppWidgetIdIfAllowed(id, PROVIDER, options()) } catch (_: Exception) { false }
        return id to ok
    }

    /** Sau khi nguoi dung cho phep (hoac gan ngay): luu id, bat dau nghe. false = id khong hop le. */
    fun save(id: Int): Boolean {
        if (providerInfo(id) == null) { discard(id); set("gắn widget thất bại"); return false }
        val old = boundId
        prefs.edit().putInt(KEY, id).apply()
        if (old != id) discard(old)
        start()
        return true
    }

    fun unbind() {
        val id = boundId
        prefs.edit().remove(KEY).apply()
        stop(); discard(id)
        set("đã ngắt widget")
    }

    fun discard(id: Int) {
        if (id != AppWidgetManager.INVALID_APPWIDGET_ID) try { deleteAppWidgetId(id) } catch (_: Exception) {}
    }

    fun start() {
        stop()
        val ver = installed()
        if (ver == null) { set("chưa cài VietMap Live"); return }
        val info = providerInfo(boundId)
        if (info == null) { set(if (available()) "chưa gắn widget · bấm để cho phép" else "VML $ver không có widget cảnh báo"); return }
        try {
            ids = Ids(ctx.packageManager.getResourcesForApplication(PKG))
            if (ids!!.speed == 0 && ids!!.limit == 0) set("VML $ver đổi giao diện widget, chưa đọc được (đã thử với 3.4.3)")
            startListening(); listening = true
            // RemoteViews he thong gui ngay luc tao view la ban cu (khong ro tuoi) -> bo qua lan dau
            skipFirst = true
            view = createView(ctx, boundId, info)
            if (status.startsWith("chưa") || status.startsWith("đã ngắt") || status.startsWith("VML im")) set("đã gắn widget VML $ver · chờ VML cập nhật")
        } catch (e: Exception) { set("lỗi ${e.javaClass.simpleName}"); stop() }
    }

    private var skipFirst = false

    fun stop() {
        main.removeCallbacks(expire)
        view = null; ids = null
        if (listening) { listening = false; try { stopListening() } catch (_: Exception) {} }
        try { clearViews() } catch (_: Exception) {}
        if (latest != null) { latest = null; onData(null) }
    }

    override fun onCreateView(context: Context, appWidgetId: Int, appWidget: AppWidgetProviderInfo?): AppWidgetHostView =
        object : AppWidgetHostView(context) {
            override fun updateAppWidget(remoteViews: RemoteViews?) {
                super.updateAppWidget(remoteViews)
                if (view !== this && view != null) return
                if (skipFirst) { skipFirst = false; return }
                val r = ids ?: return
                try { publish(if (remoteViews == null) null else read(this, r)) }
                catch (e: Exception) { log("VML loi doc ${e.javaClass.simpleName}"); publish(null) }
            }
        }

    override fun onProviderChanged(appWidgetId: Int, appWidget: AppWidgetProviderInfo?) {
        super.onProviderChanged(appWidgetId, appWidget)
        if (appWidgetId == boundId) main.post { start() }   // VML cap nhat ban moi: nap lai id view
    }

    private var lastLog = ""
    private fun publish(d: Data?) {
        main.removeCallbacks(expire)
        if (d != null) {
            main.postDelayed(expire, EXPIRE_MS)
            set("đang nhận · ${d.speed.takeIf { it >= 0 } ?: "-"} km/h · biển ${d.limit.takeIf { it > 0 } ?: "-"}")
            val k = "${d.limit}|" + d.alerts.joinToString(",") { "${it.lim}${it.icon ?: ""}@${it.m / 50}" }
            if (k != lastLog) { lastLog = k; log("VML bien ${d.limit.takeIf { it > 0 } ?: "-"} · " + d.alerts.joinToString(" · ") { a -> "${if (a.lim > 0) "bien ${a.lim}" else "icon ${a.icon} ma ${a.code}"} ${a.m} m" }) }
        }
        if (d == null && latest == null) return
        latest = d
        onData(d)
    }

    // ---------------- doc cay view cua widget ----------------
    private class Ids(private val res: Resources) {
        fun id(n: String): Int = res.getIdentifier(n, "id", PKG)
        val speed = id("current_speed_textview")
        val limit = id("speed_limit_widget_text_view")
        val dist = id("warning_speed_distance_text_view")
        val wLimit = id("warning_speed_limit_widget_text_view")
        val wIcon = id("warning_alert_image")
        val left = SLOT.map { id("${it}_upcoming_alert_left") }
        val right = SLOT.map { id("${it}_upcoming_alert_right") }
    }

    private fun read(root: View, r: Ids): Data? {
        val speed = num(text(root, r.speed), 0, 250)
        val limit = num(text(root, r.limit), 5, 150)
        val alerts = ArrayList<Alert>(2)
        val a = first(root, r.left); val b = first(root, r.right)
        if (a != null) alert(a, r)?.let { alerts += it }
        if (b != null) alert(b, r)?.let { alerts += it }
        if (a == null && b == null) alert(root, r)?.let { alerts += it }
        if (speed < 0 && limit < 0 && alerts.isEmpty()) return null
        return Data(speed, maxOf(limit, 0), alerts.sortedBy { it.m }, SystemClock.elapsedRealtime())
    }

    private fun alert(slot: View, r: Ids): Alert? {
        val m = meters(text(slot, r.dist))
        if (m < 0) return null
        val lim = num(text(slot, r.wLimit), 5, 150)
        if (lim > 0) return Alert(m, lim, null, CODE_LIMIT)
        val img = visible(slot, r.wIcon) as? ImageView ?: return null
        val icon = iconHash(img.drawable) ?: return null
        return Alert(m, 0, icon, ICON_CODE[icon] ?: 0)
    }

    /** Ma anh 8 ky tu: ve 16x16, lam tron mau 3 bit/kenh, CRC32. Cung 1 anh cua VML -> cung ma. Ma moi: luu PNG 64x64 de gan nhan. */
    private fun iconHash(dr: Drawable?): String? {
        dr ?: return null
        val key = System.identityHashCode((dr as? android.graphics.drawable.BitmapDrawable)?.bitmap ?: dr)
        iconCache[key]?.let { return it }
        val w = maxOf(1, dr.intrinsicWidth); val h = maxOf(1, dr.intrinsicHeight)
        val old = dr.copyBounds()
        val small = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        val code: String
        try {
            dr.setBounds(0, 0, 16, 16); dr.draw(Canvas(small))
            val px = IntArray(256); small.getPixels(px, 0, 16, 0, 0, 16, 16)
            val crc = CRC32()
            for (p in px) { val a = (p ushr 24) and 0xff; crc.update(if (a < 64) 0 else ((p shr 5) and 0x070707) or 0x80) }
            code = "%08x".format(crc.value)
            if (code !in seenIcons && seenIcons.size < 60) {
                seenIcons += code
                if (code !in ICON_CODE) {
                    val dir = File(ctx.getExternalFilesDir(null), "vml-icon").apply { mkdirs() }
                    val f = File(dir, "$code.png")
                    if (!f.exists()) {
                        val big = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
                        val s = 64f / maxOf(w, h)
                        val bw = (w * s).toInt().coerceAtLeast(1); val bh = (h * s).toInt().coerceAtLeast(1)
                        dr.setBounds((64 - bw) / 2, (64 - bh) / 2, (64 - bw) / 2 + bw, (64 - bh) / 2 + bh); dr.draw(Canvas(big))
                        try { f.outputStream().use { big.compress(Bitmap.CompressFormat.PNG, 100, it) } } catch (_: Exception) {}
                        big.recycle()
                        log("VML icon moi $code (chua gan nhan, luu ${f.name})")
                    }
                }
            }
        } finally { dr.bounds = old; small.recycle() }
        if (iconCache.size > 40) iconCache.clear()
        iconCache[key] = code
        return code
    }

    companion object {
        const val PKG = "vn.vietmap.live"
        val PROVIDER = ComponentName(PKG, "vn.vietmap.live.homewidget.VMAlertWidgetProvider")
        private const val HOST_ID = 0x564d4c
        private const val KEY = "wid"
        const val EXPIRE_MS = 45_000L
        private val SLOT = listOf("al", "h", "u", "sq", "v")
        /** Ma canh bao HLP (giong Waze Mod): 8 = bien toc do sap toi, 2 = camera toc do, 3 = camera den do. */
        const val CODE_LIMIT = 8
        /** Ma anh icon VML -> ma HLP. Dien sau khi co log "VML icon moi" tu xe that (anh trong Android/data/com.evcarhud.adas/files/vml-icon). */
        val ICON_CODE: Map<String, Int> = mapOf()

        fun options() = Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_HOST_CATEGORY, AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250); putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 250)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 185); putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 185)
        }

        private fun text(root: View, id: Int) = (visible(root, id) as? TextView)?.text?.toString()?.trim() ?: ""

        /** View theo id, chi khi no va moi cha deu dang hien (o an = khong co canh bao). */
        private fun visible(root: View, id: Int): View? {
            if (id == 0) return null
            val v = root.findViewById<View>(id) ?: return null
            var p: View? = v
            while (p != null) { if (p.visibility != View.VISIBLE) return null; if (p === root) break; p = p.parent as? View }
            return v
        }

        private fun first(root: View, ids: List<Int>): View? { for (i in ids) if (i != 0) root.findViewById<View>(i)?.let { return it }; return null }

        fun num(t: String, min: Int, max: Int): Int {
            if (t.isEmpty() || t.length > 3 || !t.all { it.isDigit() }) return -1
            return t.toInt().takeIf { it in min..max } ?: -1
        }

        private val DIST = Regex("""(\d{1,5})(?:[.,](\d{1,3}))?\s*(km|m)?""", RegexOption.IGNORE_CASE)

        /** "350 m" / "1,2 km" / "1.200" (m, dau cham ngan cach nghin) -> met; khong doc duoc = -1. */
        fun meters(t: String): Int {
            val g = DIST.matchEntire(t.replace(' ', ' ').trim())?.groupValues ?: return -1
            val whole = g[1].toInt(); val frac = g[2]
            if (g[3].equals("km", true)) return whole * 1000 + if (frac.isEmpty()) 0 else (frac + "00").take(3).toInt()
            if (frac.isEmpty()) return whole
            return if (frac.length == 3) whole * 1000 + frac.toInt() else -1
        }
    }
}
