package com.evcarhud.adas.map3d

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import com.evcarhud.adas.Nav
import java.util.Locale

/**
 * 07/12/2026 (Kevin duyet, Issue #33): ban do 3D MapLibre cua repo chutich3344/evcarhud-3d-map nhung trong o ban do LANE.
 *
 * Cach ghep: view nay nam DUOI TileMap, cung khung (follow()). TileMap van ve bang re / thanh duoi / chip nhu cu,
 * chi bo nen o anh + vach tuyen + mui ten khi [usable] = true. Tuyen van do Route.kt (HERE/OSRM) tinh, goi D1 len HUD
 * giu nguyen -> ban do 3D chi lo VE. Loi tai nen (mat song, may chu loi) -> [usable] = false, TileMap tu ve lai 2D.
 *
 * Trang: assets/map3d/index.html?embed=1 (chep tu repo evcarhud-3d-map, phien ban ghi o assets/map3d/VERSION).
 * Giao tiep: window.LANE.pos/route/pad/theme/view3d (Kotlin -> JS), LaneAndroid.ready/err (JS -> Kotlin).
 */
@SuppressLint("SetJavaScriptEnabled", "ViewConstructor")
class Map3DView(ctx: Context) : WebView(ctx) {
    /** Trang da tai xong nen ban do (MapLibre 'load'). */
    @Volatile var ready = false; private set
    /** Loi tai nen gan day -> TileMap ve 2D. Thu tai lai sau [RETRY_MS]. */
    @Volatile var failed = false; private set
    /** Dung duoc ban do 3D: da san sang va khong loi. */
    val usable get() = ready && !failed && visibility == View.VISIBLE

    /** Goi khi [usable] doi (TileMap invalidate de bat/tat ve nen 2D). */
    var onState: (() -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())
    private var sentRoute: Any? = null
    private var sentDest = ""
    private var sentPad = ""
    private var sentTheme = ""
    private var lastLat = 0.0; private var lastLon = 0.0; private var lastBr = -1f
    private var lastPosAt = 0L

    private inner class Bridge {
        @JavascriptInterface fun ready(@Suppress("UNUSED_PARAMETER") a: String) {
            main.post { ready = true; failed = false; resend(); onState?.invoke() }
        }
        @JavascriptInterface fun err(msg: String) {
            main.post {
                Log.w(TAG, "ban do 3D loi: $msg")
                if (!failed) { failed = true; onState?.invoke() }
                main.removeCallbacks(retry); main.postDelayed(retry, RETRY_MS)
            }
        }
    }

    /** Sau loi: tai lai trang. Nen tai duoc -> ready() -> ve 3D lai. */
    private val retry = Runnable {
        if (!failed) return@Runnable
        ready = false; sentRoute = null; sentDest = ""; sentPad = ""; sentTheme = ""
        loadUrl(URL)
    }

    init {
        setBackgroundColor(Color.rgb(11, 14, 19))
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = true
        settings.mediaPlaybackRequiresUserGesture = true
        isVerticalScrollBarEnabled = false; isHorizontalScrollBarEnabled = false
        isFocusable = false; isFocusableInTouchMode = false
        overScrollMode = View.OVER_SCROLL_NEVER
        webViewClient = object : WebViewClient() {
            // khong cho trang tu mo link khac trong o ban do
            override fun shouldOverrideUrlLoading(v: WebView?, r: WebResourceRequest?) = true
        }
        addJavascriptInterface(Bridge(), "LaneAndroid")
        loadUrl(URL)
    }

    // Cham tay do TileMap (nam tren) nhan; view nay khong nhan cham (khong keo/xoay ban do khi dang lai).
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: android.view.MotionEvent?) = false

    private fun js(s: String) { if (ready) evaluateJavascript(s, null) }

    /** Gui lai moi thu sau khi trang (tai lai) san sang. */
    private fun resend() {
        sentRoute = null; sentDest = ""; sentPad = ""; sentTheme = ""
        syncRoute()
        if (lastBr >= -0.5f && lastPosAt > 0) js(posJs(lastLat, lastLon, lastBr, 0f, -1))
    }

    private fun posJs(lat: Double, lon: Double, br: Float, kmh: Float, turnM: Int) =
        String.format(Locale.US, "window.LANE&&LANE.pos(%.7f,%.7f,%.1f,%.1f,%d)", lat, lon, br, kmh, turnM)

    /**
     * Vi tri xe (TileMap.update goi, da bam vao tuyen neu dang dan duong). Toi da 2 lan/giay: trang tu noi suy
     * (easeTo 1 s) nen GPS 1 Hz van chay deu, khong ton CPU goi JS moi khung hinh.
     */
    fun pos(lat: Double, lon: Double, bearing: Float, kmh: Float) {
        syncRoute()
        val now = SystemClock.uptimeMillis()
        if (lat == lastLat && lon == lastLon && bearing == lastBr) return
        if (now - lastPosAt < 450) return
        lastLat = lat; lastLon = lon; lastBr = bearing; lastPosAt = now
        val turn = if (Nav.active && Nav.route != null) Nav.nextDist() else -1
        js(posJs(lat, lon, bearing, kmh, turn))
    }

    /** Tuyen Route.kt -> trang (chi gui khi doi tuyen / doi dich). */
    fun syncRoute() {
        if (!ready) return
        val r = if (Nav.active) Nav.route else null
        val d = if (Nav.active) Nav.dest else null
        val dk = if (d == null) "" else "${d.lat},${d.lon},${d.kind}"
        if (r === sentRoute && dk == sentDest) return
        sentRoute = r; sentDest = dk
        if (r == null || r.lat.size < 2) {
            js("window.LANE&&LANE.route(null)")
            return
        }
        val sb = StringBuilder(r.lat.size * 26 + 64)
        sb.append("window.LANE&&LANE.route({c:[")
        // bo bot diem qua sat (< ~3 m) cho chuoi JS gon
        var pl = Double.NaN; var po = Double.NaN; var n = 0
        for (i in r.lat.indices) {
            val la = r.lat[i]; val lo = r.lon[i]
            if (i != 0 && i != r.lat.size - 1 && kotlin.math.abs(la - pl) < 3e-5 && kotlin.math.abs(lo - po) < 3e-5) continue
            if (n++ > 0) sb.append(',')
            sb.append('[').append(String.format(Locale.US, "%.6f,%.6f", lo, la)).append(']')
            pl = la; po = lo
        }
        sb.append(']')
        if (d != null) sb.append(String.format(Locale.US, ",d:[%.6f,%.6f],k:'%s'", d.lon, d.lat, if (d.kind == "tramsac") "tramsac" else "dest"))
        sb.append("})")
        js(sb.toString())
    }

    /** Chieu cao bang re (tren) + thanh duoi (px man hinh) TileMap ve de len -> trang dat xe vao vung trong. */
    fun pad(topPx: Float, botPx: Float) {
        val dn = resources.displayMetrics.density.coerceAtLeast(0.5f)
        val k = String.format(Locale.US, "%.0f,%.0f", topPx / dn, botPx / dn)
        if (k == sentPad || !ready) return
        sentPad = k
        js("window.LANE&&LANE.pad($k)")
    }

    /** "dark" | "light" (TileMap tu ngay/dem). */
    fun theme(t: String) {
        if (t == sentTheme || !ready) return
        sentTheme = t
        js("window.LANE&&LANE.theme('$t')")
    }

    // ---------- bam theo khung TileMap (vi tri, kich thuoc, an/hien, bo goc) ----------
    private var target: View? = null
    private var corner = 0f
    private val follower = ViewTreeObserver.OnPreDrawListener { copyFrom(); true }

    /** Dat view nay ngay duoi [t] trong cung parent roi goi ham nay: tu chep khung moi khi [t] doi. */
    fun follow(t: View) {
        try { target?.viewTreeObserver?.removeOnPreDrawListener(follower) } catch (_: Throwable) {}
        target = t
        t.viewTreeObserver.addOnPreDrawListener(follower)
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, corner) }
        }
        copyFrom()
    }

    /** Bo goc theo TileMap (PiP bo tron, o vuong 6/4 = 0). */
    fun corner(px: Float) { if (px != corner) { corner = px; invalidateOutline() } }

    private fun copyFrom() {
        val t = target ?: return
        val vis = t.visibility
        if (visibility != vis) {
            visibility = vis
            if (vis == View.VISIBLE) onResume() else onPause()   // an thi dung ve cho do nong may
            onState?.invoke()
        }
        if (vis != View.VISIBLE) return
        val lp = layoutParams
        if (lp != null && (lp.width != t.width || lp.height != t.height) && t.width > 0) {
            lp.width = t.width; lp.height = t.height; layoutParams = lp
        }
        if (x != t.x) x = t.x
        if (y != t.y) y = t.y
    }

    fun release() {
        try { target?.viewTreeObserver?.removeOnPreDrawListener(follower) } catch (_: Throwable) {}
        target = null
        main.removeCallbacks(retry)
        try { destroy() } catch (_: Throwable) {}
    }

    companion object {
        private const val TAG = "Map3D"
        const val URL = "file:///android_asset/map3d/index.html?embed=1"
        private const val RETRY_MS = 60_000L
    }
}
