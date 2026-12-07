package com.evcarhud.adas.car

import android.app.Presentation
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.IBinder
import android.util.Log
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.car.app.AppManager
import androidx.car.app.CarAppService
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.validation.HostValidator
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.evcarhud.adas.AdasService
import com.evcarhud.adas.Overlay
import com.evcarhud.adas.Prefs
import com.evcarhud.adas.SIGN_SCALE
import com.evcarhud.adas.Snap
import com.evcarhud.adas.TileMap

/**
 * 05/12 Android Auto: dua NGUYEN layout LANE (camera + lop ve ADAS + ban do PiP / chia doi) len man xe.
 * Dien thoai chi lam remote (doi cam, cai dat... van bam tren dien thoai).
 * Cach lam: app dan duong (NavigationTemplate) -> Android Auto cho 1 Surface -> VirtualDisplay -> Presentation
 * chua Overlay + TileMap RIENG cho man xe (khong lay view cua MainActivity), nghe Snap/anh qua CarBus.
 * Cai ngoai CH Play: Android Auto > Phien ban (cham 10 lan) > menu ⋮ > Cai dat nha phat trien > Nguon khong xac dinh.
 */
class LaneCarService : CarAppService() {
    override fun createHostValidator(): HostValidator =
        // ban thu cai ngoai: cho moi host (Android Auto that + DHU). Ban phat hanh Play: doi sang
        // HostValidator.Builder(this).addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample).build()
        HostValidator.ALLOW_ALL_HOSTS_VALIDATOR

    override fun onCreateSession(): Session = LaneSession()
}

class LaneSession : Session() {
    override fun onCreateScreen(intent: Intent): Screen = LaneCarScreen(carContext)
}

class LaneCarScreen(ctx: CarContext) : Screen(ctx) {
    private val prefs = Prefs(ctx)
    private val surf = CarSurface(ctx, prefs) { invalidate() }

    init {
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onCreate(owner: LifecycleOwner) {
                ctx.getCarService(AppManager::class.java).setSurfaceCallback(surf)
            }
            override fun onDestroy(owner: LifecycleOwner) {
                try { ctx.getCarService(AppManager::class.java).setSurfaceCallback(null) } catch (_: Throwable) {}
                surf.release()
            }
        })
    }

    override fun onGetTemplate(): Template {
        val one = CarLayout.mode(prefs) == "1"
        val splitBtn = Action.Builder().setTitle(if (one) "Chia 6/4" else "1 màn").setOnClickListener {
            CarLayout.toggle(prefs); invalidate()
        }.build()
        val strip = ActionStrip.Builder().addAction(splitBtn).build()
        return NavigationTemplate.Builder().setActionStrip(strip).build()
    }
}

/** 05/12 bo cuc man xe (Kevin chot): 6/4, 4/6 hoac 1 man; moi o chon noi dung cam / map / yt. Dien thoai (RemoteActivity) chinh. */
object CarLayout {
    const val K_MODE = "carLayout"; const val K_A = "carA"; const val K_B = "carB"; const val K_YT = "ytUrl"; const val K_LAST = "carLast"; const val K_YTCMD = "ytCmd"; const val K_BUBBLE = "carBubble"
    private fun sp(p: Prefs) = p.raw
    fun mode(p: Prefs) = sp(p).getString(K_MODE, "64") ?: "64"
    fun slotA(p: Prefs) = sp(p).getString(K_A, "cam") ?: "cam"
    fun slotB(p: Prefs) = sp(p).getString(K_B, "map") ?: "map"
    fun ytUrl(p: Prefs) = sp(p).getString(K_YT, "https://m.youtube.com") ?: "https://m.youtube.com"
    fun set(p: Prefs, k: String, v: String) = sp(p).edit().putString(k, v).apply()
    /** 06/12 bong bong ADAS khi 1 man YouTube (mac dinh bat, tat tren remote). */
    fun bubble(p: Prefs) = sp(p).getBoolean(K_BUBBLE, true)
    /** Nut ◫ / nut tren man xe: chia <-> 1 man (nho kieu chia cu 6/4 hay 4/6). */
    fun toggle(p: Prefs) {
        val m = mode(p)
        if (m == "1") set(p, K_MODE, sp(p).getString(K_LAST, "64") ?: "64") else { set(p, K_LAST, m); set(p, K_MODE, "1") }
    }
}

/** Ve layout LANE len Surface cua man xe. */
class CarSurface(private val car: CarContext, private val prefs: Prefs, private val onModeChanged: () -> Unit) : SurfaceCallback {
    private var vd: VirtualDisplay? = null
    private var pres: Presentation? = null
    private var camPane: FrameLayout? = null
    private var overlay: Overlay? = null
    private var hud: HudBar? = null
    private var map: TileMap? = null
    /** 07/12 (Issue #33): ban do 3D MapLibre duoi o ban do man xe, theo Cai dat > Hien thi > Ban do 3D. */
    private var map3d: com.evcarhud.adas.map3d.Map3DView? = null
    private var web: android.webkit.WebView? = null
    private var root: FrameLayout? = null
    private var hint: TextView? = null
    private var bubble: Bubble? = null
    private var wasDanger = false
    private var svc: AdasService? = null
    private var bound = false
    private var w = 0
    private var h = 0
    /** Vung Android Auto bao la nhin thay (tru thanh menu/nut cua xe). Rong = ca Surface. */
    private val vis = android.graphics.Rect()
    /** 06/12: bo cuc da ve (mode|A|B). Snap ~10 lan/s so lai voi Prefs -> remote doi ma listener bi lo van cap nhat. */
    private var laidKey = ""
    private fun prefKey() = CarLayout.mode(prefs) + "|" + CarLayout.slotA(prefs) + "|" + CarLayout.slotB(prefs)

    private val prefL = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, k ->
        when (k) {
            CarLayout.K_MODE, CarLayout.K_A, CarLayout.K_B, CarLayout.K_BUBBLE -> { layoutViews(); onModeChanged() }
            CarLayout.K_YT -> web?.loadUrl(CarLayout.ytUrl(prefs))
            "map3d" -> setMap3d(prefs.map3d)
            // 06/12 nut tren remote: tai lai / quay lai / trang chu YouTube (gia tri "lenh|thoi diem" de bam lap van bao)
            CarLayout.K_YTCMD -> web?.let { w ->
                fun js(code: String) = w.evaluateJavascript("(function(){var v=document.querySelector('video');if(v){$code}})()", null)
                when (prefs.raw.getString(CarLayout.K_YTCMD, "")?.substringBefore('|')) {
                    // 06/12 Kevin: khong tua/bam duoc tren khung phat -> dieu khien video bang nut tren remote
                    "rew" -> js("v.currentTime=Math.max(0,v.currentTime-10);")
                    "fwd" -> js("v.currentTime=v.currentTime+10;")
                    "play" -> js("if(v.paused)v.play();else v.pause();")
                    "reload" -> { w.stopLoading(); w.reload() }
                    "back" -> if (w.canGoBack()) w.goBack()
                    "home" -> w.loadUrl("https://m.youtube.com")
                }
            }
        }
    }

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(n: ComponentName?, b: IBinder?) {
            val s = (b as AdasService.LocalBinder).service
            svc = s
            s.camInfo()?.let { overlay?.imgW = it.size.width; overlay?.imgH = it.size.height }
            s.uiVisible = s.uiVisible   // goi lai applyRate(): man xe dang mo -> giu/mo lai camera
        }
        override fun onServiceDisconnected(n: ComponentName?) { svc = null }
    }

    override fun onSurfaceAvailable(c: SurfaceContainer) {
        val s = c.surface ?: return
        // 06/12 Kevin: gat xi nhan -> xe hien cam goc mu, Android Auto huy roi tra lai Surface -> truoc day release() tao lai
        // ca man (YouTube tai lai tu dau). Nay giu VirtualDisplay + Presentation + WebView, chi gan Surface moi.
        val old = vd
        if (old != null && pres != null) {
            try {
                if (c.width != w || c.height != h) old.resize(c.width, c.height, c.dpi)
                old.surface = s
                w = c.width; h = c.height
                layoutViews(); CarBus.active = true
                return
            } catch (e: Throwable) { Log.w(TAG, "reattach", e) }
        }
        release()
        w = c.width; h = c.height
        val dm = car.getSystemService(DisplayManager::class.java)
        val d = dm.createVirtualDisplay("LANE-car", w, h, c.dpi, s, DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY)
        vd = d
        val p = Presentation(car, d.display)
        val ctx = p.context
        val rt = FrameLayout(ctx).apply { setBackgroundColor(0xff0b0e13.toInt()) }
        val ov = Overlay(ctx).also { it.overHood = prefs.overHood; it.signScale = SIGN_SCALE[prefs.signSize.coerceIn(0, 3)]; it.bars = false }
        val hb = HudBar(ctx).also { it.onSplit = { CarLayout.toggle(prefs) }; it.onGear = { toast("Chỉnh cài đặt trên điện thoại") } }
        val cp = FrameLayout(ctx).apply { addView(ov, FrameLayout.LayoutParams(-1, -1)); addView(hb, FrameLayout.LayoutParams(-1, -1)) }
        val mp = TileMap(ctx).apply { source = prefs.mapSrc; autoDayNight = prefs.mapAuto; square = true }
        val ht = TextView(ctx).apply {
            setTextColor(0xffffffff.toInt()); textSize = 22f; setPadding(40, 40, 40, 40)
            text = "Mở app LANE trên điện thoại để bật camera / AI"
        }
        rt.addView(cp, FrameLayout.LayoutParams(1, 1))
        rt.addView(mp, FrameLayout.LayoutParams(1, 1))
        rt.addView(ht, FrameLayout.LayoutParams(-2, -2).apply { gravity = android.view.Gravity.CENTER })
        val bb = Bubble(ctx).apply { visibility = View.GONE }
        rt.addView(bb, FrameLayout.LayoutParams(1, 1))
        bubble = bb
        p.setContentView(rt)
        try { p.show() } catch (e: Throwable) { Log.w(TAG, "presentation", e); release(); return }
        pres = p; root = rt; camPane = cp; overlay = ov; hud = hb; map = mp; hint = ht
        setMap3d(prefs.map3d)
        prefs.raw.registerOnSharedPreferenceChangeListener(prefL)
        layoutViews()
        CarBus.onSnap = { sn -> onSnap(sn) }
        CarBus.onPreview = { bm -> overlay?.frame = bm }
        CarBus.active = true
        bindService()
    }

    private fun toast(t: String) = try { androidx.car.app.CarToast.makeText(car, t, androidx.car.app.CarToast.LENGTH_SHORT).show() } catch (_: Throwable) {}

    private fun onSnap(sn: Snap) {
        val ov = overlay ?: return
        hint?.visibility = View.GONE
        if (prefKey() != laidKey) { layoutViews(); onModeChanged() }
        if (!sn.camLive) ov.frame = null
        ov.snap = sn; hud?.snap = sn
        map?.let { if (it.visibility == View.VISIBLE) it.update(sn) }
        bubble?.let { b ->
            if (b.visibility != View.VISIBLE) { wasDanger = false; return@let }
            b.snap = sn
            // canh bao va cham: dung video (Kevin duyet trang thai 4 gia lap bong bong)
            val dg = b.danger
            if (dg && !wasDanger) web?.evaluateJavascript("document.querySelectorAll('video').forEach(function(v){v.pause()})", null)
            wasDanger = dg
        }
    }

    /** YouTube (WebView) chi tao khi co o chon "yt". Tieng phat qua Android Auto nhu nhac. */
    private fun webView(): android.webkit.WebView? {
        web?.let { return it }
        val rt = root ?: return null
        val wv = try { android.webkit.WebView(rt.context) } catch (e: Throwable) { Log.w(TAG, "webview", e); return null }
        wv.settings.javaScriptEnabled = true
        wv.settings.domStorageEnabled = true
        wv.settings.mediaPlaybackRequiresUserGesture = false
        // 06/12 Kevin bam "Mo bang ung dung" tren YouTube -> treo: link intent:// / vnd.youtube: khong mo duoc trong WebView.
        // Chan moi link khong phai http(s), o lai trang hien tai.
        wv.webViewClient = object : android.webkit.WebViewClient() {
            override fun shouldOverrideUrlLoading(v: android.webkit.WebView, r: android.webkit.WebResourceRequest): Boolean {
                val sc = r.url.scheme ?: return true
                return sc != "http" && sc != "https"
            }
        }
        wv.webChromeClient = android.webkit.WebChromeClient()
        wv.setBackgroundColor(0xff000000.toInt())
        rt.addView(wv, FrameLayout.LayoutParams(1, 1))
        wv.loadUrl(CarLayout.ytUrl(prefs))
        web = wv
        return wv
    }

    private fun viewFor(kind: String): View? = when (kind) { "map" -> map; "yt" -> webView(); else -> camPane }

    /** Bo cuc: 6/4 = o A trai 60% | o B phai 40%; 4/6 nguoc lai; 1 = o A ca khung. Chi ve trong vung nhin thay (chua thanh menu xe). */
    private fun layoutViews() {
        val cp = camPane ?: return; val mp = map ?: return; val hb = hud ?: return
        if (w <= 0 || h <= 0) return
        val r = if (vis.width() > 0 && vis.height() > 0) android.graphics.Rect(vis) else android.graphics.Rect(0, 0, w, h)
        val vw = r.width(); val vh = r.height()
        val mode = CarLayout.mode(prefs)
        laidKey = prefKey()
        val a = CarLayout.slotA(prefs); val b = if (mode == "1") "" else CarLayout.slotB(prefs).let { if (it == a) (if (a == "map") "cam" else "map") else it }
        val all = listOfNotNull(cp, mp, web)
        all.forEach { it.visibility = View.GONE }
        val wa = when (mode) { "1" -> vw; "46" -> (vw * 0.4f).toInt(); else -> (vw * 0.6f).toInt() }
        fun place(v: View?, x: Int, ww: Int) {
            v ?: return
            v.layoutParams = FrameLayout.LayoutParams(ww, vh); v.x = (r.left + x).toFloat(); v.y = r.top.toFloat(); v.visibility = View.VISIBLE; v.requestLayout()
        }
        place(viewFor(a), 0, wa)
        if (b.isNotEmpty()) place(viewFor(b), wa, vw - wa)
        // thanh so lieu: the re nho khi 1 man (khong co o ban do)
        hb.navCard = mode == "1" || (a != "map" && b != "map")
        // ban do: bang re ngang mep thanh tren ben camera
        val camW = if (a == "cam") wa else if (b == "cam") vw - wa else 0
        mp.bannerPx = if (camW > 0) hb.topH(camW, vh) else 0f
        mp.footPx = if (camW > 0) hb.botH(camW, vh) else 0f
        if (web != null && a != "yt" && b != "yt") {
            // 06/12 Kevin: doi YouTube sang noi dung khac ma man xe khong doi -> dung han video + an
            web?.evaluateJavascript("document.querySelectorAll('video').forEach(function(v){v.pause()})", null)
            web?.visibility = View.GONE; web?.onPause()
        } else web?.onResume()
        // 06/12 bong bong ADAS: chi khi 1 man YouTube + cong tac bat; phu ca vung nhin thay, ve tren WebView
        bubble?.let { bb ->
            if (mode == "1" && a == "yt" && CarLayout.bubble(prefs)) {
                bb.layoutParams = FrameLayout.LayoutParams(vw, vh); bb.x = r.left.toFloat(); bb.y = r.top.toFloat()
                bb.visibility = View.VISIBLE; bb.bringToFront(); bb.requestLayout()
            } else bb.visibility = View.GONE
        }
        root?.invalidate()
    }

    private fun bindService() {
        if (bound) return
        // AdasService thuong da chay (mo LANE tren dien thoai). Chua chay: thu bat (Android 14+ co the chan bat camera tu nen).
        try { AdasService.start(car) } catch (e: Throwable) { Log.w(TAG, "start svc", e) }
        bound = try { car.bindService(Intent(car, AdasService::class.java), conn, Context.BIND_AUTO_CREATE) } catch (_: Throwable) { false }
    }

    override fun onVisibleAreaChanged(visibleArea: android.graphics.Rect) { vis.set(visibleArea); layoutViews() }
    override fun onStableAreaChanged(stableArea: android.graphics.Rect) {}
    /** Chi go Surface, giu nguyen noi dung (YouTube dang phat) de gan lai khi Android Auto tra Surface. Het phien -> LaneSession.release(). */
    override fun onSurfaceDestroyed(c: SurfaceContainer) { try { vd?.surface = null } catch (_: Throwable) { release() } }

    /** Cham tren man xe (Android Auto gui toa do): nut ◫ ⚙ cua thanh so lieu. */
    override fun onClick(x: Float, y: Float) {
        // bong bong: cham vao bong bong (hoac man do canh bao) -> chuyen o chinh sang camera
        bubble?.let { bb ->
            if (bb.visibility == View.VISIBLE && (bb.danger || bb.pill.contains(x - bb.x, y - bb.y))) { CarLayout.set(prefs, CarLayout.K_A, "cam"); return }
        }
        val wv = web
        if (wv != null && wv.visibility == View.VISIBLE && x >= wv.x && x < wv.x + wv.width && y >= wv.y && y < wv.y + wv.height) {
            tapWeb(wv, x - wv.x, y - wv.y); return
        }
        val cp = camPane ?: return; val hb = hud ?: return
        if (cp.visibility == View.VISIBLE) hb.click(x - cp.x, y - cp.y)
    }

    /** 05/12 Kevin: YouTube mac dinh m.youtube.com, cham/vuot ngay tren man xe (Android Auto chi gui cham + cuon, KHONG co ban phim: go tim tren dien thoai). */
    private fun tapWeb(wv: android.webkit.WebView, x: Float, y: Float) {
        val t = android.os.SystemClock.uptimeMillis()
        val d = android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, x, y, 0)
        val u = android.view.MotionEvent.obtain(t, t + 60, android.view.MotionEvent.ACTION_UP, x, y, 0)
        // 06/12: Chromium bo qua cham khong ro nguon -> danh dau man cam ung (khung phat YouTube moi nhan)
        d.source = android.view.InputDevice.SOURCE_TOUCHSCREEN; u.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
        wv.dispatchTouchEvent(d); wv.dispatchTouchEvent(u); d.recycle(); u.recycle()
    }

    override fun onScroll(distanceX: Float, distanceY: Float) {
        val wv = web ?: return
        if (wv.visibility == View.VISIBLE) wv.scrollBy(distanceX.toInt(), distanceY.toInt())
    }

    /** Ban do 3D ngay DUOI TileMap man xe (cung khung); TileMap chi ve bang re / thanh duoi de len. */
    private fun setMap3d(on: Boolean) {
        val rt = root ?: return; val mp = map ?: return
        val cur = map3d
        if (on && cur == null) {
            val m = try { com.evcarhud.adas.map3d.Map3DView(rt.context) } catch (e: Throwable) { Log.w(TAG, "map3d", e); null } ?: return
            rt.addView(m, rt.indexOfChild(mp), FrameLayout.LayoutParams(1, 1))
            m.follow(mp)
            mp.under = m
            map3d = m
        } else if (!on && cur != null) {
            mp.under = null
            rt.removeView(cur)
            cur.release()
            map3d = null
        }
    }

    fun release() {
        map?.under = null; map3d?.release(); map3d = null
        CarBus.active = false; CarBus.onSnap = null; CarBus.onPreview = null
        try { prefs.raw.unregisterOnSharedPreferenceChangeListener(prefL) } catch (_: Throwable) {}
        try { web?.destroy() } catch (_: Throwable) {}
        web = null
        try { pres?.dismiss() } catch (_: Throwable) {}
        pres = null; root = null; camPane = null; overlay = null; hud = null; map = null; hint = null; bubble = null
        try { vd?.release() } catch (_: Throwable) {}
        vd = null
        svc?.let { it.uiVisible = it.uiVisible }   // man xe tat -> tinh lai co can camera
        if (bound) { try { car.unbindService(conn) } catch (_: Throwable) {}; bound = false }
        svc = null
    }

    companion object {
        private const val TAG = "LaneCar"
    }
}
