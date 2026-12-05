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
    private val surf = CarSurface(ctx, prefs)
    /** Man xe chia doi rieng (khong doi cai dat chia doi cua dien thoai). Mac dinh theo dien thoai. */
    private var split = prefs.splitScreen

    init {
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onCreate(owner: LifecycleOwner) {
                ctx.getCarService(AppManager::class.java).setSurfaceCallback(surf)
                surf.split = split
            }
            override fun onDestroy(owner: LifecycleOwner) {
                try { ctx.getCarService(AppManager::class.java).setSurfaceCallback(null) } catch (_: Throwable) {}
                surf.release()
            }
        })
    }

    override fun onGetTemplate(): Template {
        val splitBtn = Action.Builder().setTitle(if (split) "1 màn" else "Chia đôi").setOnClickListener {
            split = !split; surf.split = split; invalidate()
        }.build()
        val strip = ActionStrip.Builder().addAction(splitBtn).build()
        return NavigationTemplate.Builder().setActionStrip(strip).build()
    }
}

/** Ve layout LANE len Surface cua man xe. */
class CarSurface(private val car: CarContext, private val prefs: Prefs) : SurfaceCallback {
    private var vd: VirtualDisplay? = null
    private var pres: Presentation? = null
    private var overlay: Overlay? = null
    private var map: TileMap? = null
    private var hint: TextView? = null
    private var svc: AdasService? = null
    private var bound = false
    private var w = 0
    private var h = 0
    private var lastSnapAt = 0L

    var split = false
        set(v) { field = v; layoutViews() }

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
        release()
        w = c.width; h = c.height
        val dm = car.getSystemService(DisplayManager::class.java)
        val d = dm.createVirtualDisplay("LANE-car", w, h, c.dpi, s, DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY)
        vd = d
        val p = Presentation(car, d.display)
        val root = FrameLayout(p.context).apply { setBackgroundColor(0xff0b0e13.toInt()) }
        val ov = Overlay(p.context).also { it.overHood = prefs.overHood; it.signScale = SIGN_SCALE[prefs.signSize.coerceIn(0, 3)] }
        val mp = TileMap(p.context).apply { source = prefs.mapSrc; autoDayNight = prefs.mapAuto }
        val ht = TextView(p.context).apply {
            setTextColor(0xffffffff.toInt()); textSize = 22f; setPadding(40, 40, 40, 40)
            text = "Mở app LANE trên điện thoại để bật camera / AI"
        }
        root.addView(ov, FrameLayout.LayoutParams(-1, -1))
        root.addView(mp, FrameLayout.LayoutParams(1, 1))
        root.addView(ht, FrameLayout.LayoutParams(-2, -2).apply { gravity = android.view.Gravity.CENTER })
        p.setContentView(root)
        try { p.show() } catch (e: Throwable) { Log.w(TAG, "presentation", e); release(); return }
        pres = p; overlay = ov; map = mp; hint = ht
        layoutViews()
        CarBus.onSnap = { sn -> onSnap(sn) }
        CarBus.onPreview = { bm -> overlay?.frame = bm }
        CarBus.active = true
        bindService()
    }

    private fun onSnap(sn: Snap) {
        val ov = overlay ?: return
        lastSnapAt = System.currentTimeMillis()
        hint?.visibility = View.GONE
        if (!sn.camLive) ov.frame = null
        ov.snap = sn
        map?.let { if (it.visibility == View.VISIBLE) it.update(sn) }
    }

    /** Vung Android Auto bao la nhin thay (tru thanh menu/nut cua xe). Rong = ca Surface. */
    private val vis = android.graphics.Rect()

    /** Giong MainActivity: 1 man = camera toan man + ban do o goc phai duoi; chia doi = camera trai | ban do phai.
     *  05/12 Kevin: man VinFast chi cho Android Auto phan BEN PHAI, trong do chia TRAI/PHAI 6/4
     *  (camera 60% | ban do 40%), duoi van con thanh menu cua xe -> chi ve trong vung nhin thay (onVisibleAreaChanged). */
    private fun layoutViews() {
        val ov = overlay ?: return; val mp = map ?: return
        if (w <= 0 || h <= 0) return
        // man xe: khung camera la view rieng -> luon ve kieu toan khung (thanh Digital HUD, cam phu kin), khong dung che do chia doi cua Overlay
        ov.split = false
        val r = if (vis.width() > 0 && vis.height() > 0) android.graphics.Rect(vis) else android.graphics.Rect(0, 0, w, h)
        val vw = r.width(); val vh = r.height()
        if (split) {
            val camW = (vw * 0.6f).toInt()
            ov.layoutParams = FrameLayout.LayoutParams(camW, vh); ov.x = r.left.toFloat(); ov.y = r.top.toFloat()
            // Kevin 05/12: thanh trong suot tren cung keo xuong, bien/so to hon. Thanh Digital HUD can ~7,3 x cao thanh theo chieu ngang
            // -> phong toi da 1,45 lan khi khung cao hon rong (780x880 -> ~1,4), khung rong giu 1.
            ov.uScale = (vh.toFloat() / camW * 1.25f).coerceIn(1f, 1.45f)
            // Kevin 05/12: mep duoi thanh trong suot ben camera NGANG mep bang re ben ban do (cung cong thuc drawDigital: y=1,5u, cao=min(9u, 21% cao))
            val u = camW / 100f * ov.uScale
            mp.bannerPx = 1.5f * u + minOf(9f * u, vh * 0.21f) + 0.5f * u
            mp.layoutParams = FrameLayout.LayoutParams(vw - camW, vh); mp.x = (r.left + camW).toFloat(); mp.y = r.top.toFloat()
            mp.visibility = View.VISIBLE
        } else {
            val u = minOf(vw.toFloat(), vh * 1.78f) / 100f   // khung hep: PiP theo chieu cao, khong qua to
            ov.layoutParams = FrameLayout.LayoutParams(vw, vh); ov.x = r.left.toFloat(); ov.y = r.top.toFloat()
            ov.uScale = 1f
            mp.bannerPx = 0f
            val mw = (30 * u).toInt(); val mh = (22f * u).toInt()
            mp.layoutParams = FrameLayout.LayoutParams(mw, mh)
            mp.x = r.right - mw - 1.8f * u; mp.y = r.bottom - mh - 1.8f * u
            mp.visibility = if (prefs.showMap) View.VISIBLE else View.GONE
        }
        ov.requestLayout(); mp.requestLayout()
    }

    private fun bindService() {
        if (bound) return
        // AdasService thuong da chay (mo LANE tren dien thoai). Chua chay: thu bat (Android 14+ co the chan bat camera tu nen).
        try { AdasService.start(car) } catch (e: Throwable) { Log.w(TAG, "start svc", e) }
        bound = try { car.bindService(Intent(car, AdasService::class.java), conn, Context.BIND_AUTO_CREATE) } catch (_: Throwable) { false }
    }

    override fun onVisibleAreaChanged(visibleArea: android.graphics.Rect) { vis.set(visibleArea); layoutViews() }
    override fun onStableAreaChanged(stableArea: android.graphics.Rect) {}
    override fun onSurfaceDestroyed(c: SurfaceContainer) { release() }

    fun release() {
        CarBus.active = false; CarBus.onSnap = null; CarBus.onPreview = null
        try { pres?.dismiss() } catch (_: Throwable) {}
        pres = null; overlay = null; map = null; hint = null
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
