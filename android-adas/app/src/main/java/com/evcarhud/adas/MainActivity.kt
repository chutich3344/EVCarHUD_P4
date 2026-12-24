package com.evcarhud.adas

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.graphics.RectF
import android.os.Bundle
import android.os.IBinder
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import com.evcarhud.adas.SettingsView.Item.Action as A
import com.evcarhud.adas.SettingsView.Item.Header as H
import com.evcarhud.adas.SettingsView.Item.Seg as S
import com.evcarhud.adas.SettingsView.Item.Toggle as T

/**
 * Man hinh chinh kieu C: camera toan man + lop ve + o nhiet va ban do keo duoc.
 * Thoat ra (vd. mo Waze/GOFA) thi dich vu van chay nen, chi bo ve camera cho mat may.
 */
class MainActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var root: FrameLayout
    private lateinit var overlay: Overlay
    /** 05/12 thanh so lieu moi (Kevin chot, chung voi man xe Android Auto). */
    private lateinit var hud: com.evcarhud.adas.car.HudBar
    /** 05/12 Android Auto: theo doi noi xe de hoi "Dung man hinh xe / tren dien thoai". */
    private var carConn: androidx.car.app.connection.CarConnection? = null
    /** 06/12: co hoi theo ca app (khong theo tung MainActivity) — Kevin phai bam 2 lan vi Activity bi tao lai luc noi xe -> 2 popup. */
    private var carAsked: Boolean
        get() = com.evcarhud.adas.car.RemoteActivity.asked
        set(v) { com.evcarhud.adas.car.RemoteActivity.asked = v }
    private val carObs = androidx.lifecycle.Observer<Int> { t ->
        if (t == androidx.car.app.connection.CarConnection.CONNECTION_TYPE_PROJECTION) { if (!carAsked) { carAsked = true; com.evcarhud.adas.car.RemoteActivity.ask(this) } }
        else if (t == androidx.car.app.connection.CarConnection.CONNECTION_TYPE_NOT_CONNECTED) carAsked = false
    }
    private lateinit var temp: TempPip
    private lateinit var map: TileMap
    /** 07/12 (Issue #33): ban do 3D MapLibre nam duoi o ban do (Cai dat > Hien thi > Ban do 3D). */
    private var map3d: com.evcarhud.adas.map3d.Map3DView? = null
    private var svc: AdasService? = null
    private var scene: Scene3D? = null          // man canh 3D (tao khi bat lan dau)
    private lateinit var btn3d: android.widget.TextView
    /** Nut Cai dat co to tren man 3D toan man (camera dang o PiP khong con ve nut). */
    private lateinit var btnGear: android.widget.TextView
    private var started = false
    /** 12/12 (#38): ve hinh camera bang GPU (null = cach cu, Bitmap trong Overlay). */
    private var camGl: CamGL? = null
    private fun syncGl(live: Boolean) {
        val g = camGl ?: return
        overlay.imgDst(g.dst)
        val vis = if (live && overlay.visibility == View.VISIBLE) View.VISIBLE else View.INVISIBLE
        if (g.visibility != vis) { g.visibility = vis; if (!live) g.clearFrame() }
        val wifi = prefs.camSrc != "phone"
        g.colorBoost = wifi && prefs.camColor; g.sharpen = wifi && prefs.camSharpen
    }

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(n: ComponentName?, b: IBinder?) {
            val s = (b as AdasService.LocalBinder).service
            svc = s
            s.camInfo()?.let { overlay.imgW = it.size.width; overlay.imgH = it.size.height }
            s.onSnap = { sn -> if (!sn.camLive) overlay.frame = null; syncGl(sn.camLive); overlay.snap = sn; hud.snap = sn; hud.visibility = if (setView != null || overlay.pip || overlay.calib || overlay.visibility != View.VISIBLE) View.GONE else View.VISIBLE; temp.snap = sn; if (map.visibility == View.VISIBLE) map.update(sn); scene?.update(sn) }
            s.onPreview = { bm -> if (camGl == null) overlay.frame = bm; scene?.camFrame(bm) }
            s.glSink = camGl?.let { g -> { im: YuvFrame -> g.flip = s.camFlip(); g.push(im) } }
            s.uiVisible = started
            s.scene3d = scene?.visibility == View.VISIBLE
        }
        override fun onServiceDisconnected(n: ComponentName?) { svc = null }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        prefs = Prefs(this)
        prefs.scene3d = 0
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // hien phien ban moi lan mo app de biet da cai dung ban (nguoi dung hoi 20/11)
        android.widget.Toast.makeText(this, "App LANE ${appVer()}", android.widget.Toast.LENGTH_LONG).show()
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        root = FrameLayout(this).apply { setBackgroundColor(0xff0b0e13.toInt()) }
        overlay = Overlay(this).also { it.overHood = prefs.overHood; it.signScale = SIGN_SCALE[prefs.signSize.coerceIn(0, 3)]; it.showBatteryTemp=prefs.showTemp }
        temp = TempPip(this)
        map = TileMap(this).apply { source = prefs.mapSrc; autoDayNight = prefs.mapAuto }
        // 12/12 (#38): hinh camera ve bang GPU nam DUOI overlay (overlay chi ve HUD/vach/xe de len)
        if (prefs.gpuPreview) camGl = try { CamGL(this).also { g -> g.colorBoost = prefs.camColor; g.sharpen = prefs.camSharpen; root.addView(g, FrameLayout.LayoutParams(-1, -1)) } } catch (e: Throwable) { null }
        overlay.glFrame = camGl != null
        root.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        // 05/12: thanh so lieu moi ve de len camera; Overlay khong ve thanh cu. Theo dung khung camera (toan man / nua trai khi chia doi).
        overlay.bars = false
        hud = com.evcarhud.adas.car.HudBar(this)
        root.addView(hud, FrameLayout.LayoutParams(-1, -1))
        overlay.addOnLayoutChangeListener { v, l, t, r, b, _, _, _, _ ->
            camGl?.let { g ->
                if (g.layoutParams.width != r - l || g.layoutParams.height != b - t) g.layoutParams = FrameLayout.LayoutParams(r - l, b - t)
                g.x = v.x; g.y = v.y; overlay.imgDst(g.dst)
            }
            val lp = hud.layoutParams
            if (lp.width != r - l || lp.height != b - t || hud.x != v.x || hud.y != v.y) {
                hud.layoutParams = FrameLayout.LayoutParams(r - l, b - t); hud.x = v.x; hud.y = v.y
            }
        }
        root.addView(temp, FrameLayout.LayoutParams(1, 1))
        root.addView(map, FrameLayout.LayoutParams(1, 1))
        setMap3d(prefs.map3d)
        btn3d = android.widget.TextView(this).apply {
            text = "3D"; textSize = 15f; setTextColor(android.graphics.Color.WHITE); gravity = android.view.Gravity.CENTER
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = 999f; setColor(0xcc141b25.toInt()); setStroke(3, 0x66ffffff) }
            visibility = View.GONE
        }
        root.addView(btn3d, FrameLayout.LayoutParams(1, 1))
        btnGear = android.widget.TextView(this).apply {
            text = "⚙"; setTextColor(android.graphics.Color.WHITE); gravity = android.view.Gravity.CENTER
            background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = 24f; setColor(0xcc141b25.toInt()); setStroke(3, 0x55ffffff) }
            setOnClickListener { settings() }
            visibility = View.GONE
        }
        root.addView(btnGear, FrameLayout.LayoutParams(1, 1))
        setContentView(root)
        root.addOnLayoutChangeListener { _, l, t, r, btm, ol, ot, orr, ob ->
            if (r - l != orr - ol || btm - t != ob - ot) sizePips(r - l)
        }
        overlay.onGear = { settings() }
        hud.onGear = { settings() }
        hud.onSplit = { overlay.onSplit() }
        try { carConn = androidx.car.app.connection.CarConnection(this).also { it.type.observeForever(carObs) } } catch (_: Throwable) {}
        overlay.split = prefs.splitScreen
        overlay.onSplit = { prefs.splitScreen = !prefs.splitScreen; overlay.split = prefs.splitScreen; sizePips(root.width); toast(if (prefs.splitScreen) "Chia đôi màn: trái camera, phải bản đồ" else "Toàn màn camera") }
        overlay.onLead = { x, y, w -> svc?.leadHint(x, y, w) }
        overlay.avoid = {
            val sv = scene
            if (map.visibility == View.VISIBLE && map.width > 1) RectF(map.x, map.y, map.x + map.width, map.y + map.height)
            else if (swap3d && sv != null && sv.visibility == View.VISIBLE && sv.width > 1) RectF(sv.x, sv.y, sv.x + sv.width, sv.y + sv.height)   // khung 3D nho khi doi cho: cot bien tranh ra
            else null
        }
        overlay.onCalibDone = { ok ->
            if (ok) svc?.setManualVp(overlay.vpX, overlay.vpY)
            showPips()
        }
        askPerms()
        handleNav(intent)
        if (b == null && prefs.camSrc != "phone" && CameraWifi.get(this,prefs.camSrc)==null && CameraWifi.hidden(this,prefs.camSrc)) root.post { if (!isFinishing) showStartupCheck() }
    }

    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        setIntent(i)
        handleNav(i)
    }

    /** Diem dich tu app EVCarHUD Charge / link chia se HERE WeGo, Google Maps -> dan duong tren ban do PiP. */
    private fun handleNav(i: Intent?) {
        val q = ShareLink.quick(i)
        if (q != null) { goNav(q); return }
        if (i == null || !ShareLink.isShare(i)) return
        toast("Đang đọc link địa điểm…")
        Thread {
            val d = try { ShareLink.resolve(this, i, Nav.here(), prefs.hereKey) { m -> svc?.logLine(m) } } catch (e: WazeDrive) {
                runOnUiThread { toast("Đây là link theo dõi chuyến đi của Waze, không có toạ độ điểm đến. Cứ dẫn đường trong Waze, app Làn tự lấy hướng rẽ qua Waze Mod") }
                return@Thread
            } catch (e: Exception) { svc?.logLine("LINK loi ${e.javaClass.simpleName} ${e.message}"); null }
            runOnUiThread { if (d != null) goNav(d) else toast("Không tìm được địa điểm trong link này, thử chia sẻ lại từ HERE WeGo / Google Maps") }
        }.start()
    }

    private fun goNav(d: Dest) {
        Nav.start(this, d, prefs.hereKey, prefs.routeMode)
        if (!prefs.showMap) { prefs.showMap = true; showPips() }
        toast("Dẫn đường tới ${d.name}")
    }

    private fun toast(t: String) = android.widget.Toast.makeText(this, t, android.widget.Toast.LENGTH_SHORT).show()

    private fun sizePips(w: Int) {
        if (w <= 0) return
        place3dBtn(w)
        overlay.pip = false; btnGear.visibility = View.GONE   // applyScene bat lai khi 3D toan man
        if (prefs.scene3d == 1 && !overlay.calib) { applyScene(w); return }
        // 06/12: mo trong o hep/vuong (vd o trai Cavio tren man xe) -> khong chia doi, khong PiP ban do: chi cam + thanh so lieu
        overlay.split = prefs.splitScreen && !narrow
        hud.showSplit = !narrow; hud.invalidate()
        if (prefs.splitScreen && !narrow) { applySplit(w); return }
        map.flatSplit = false
        val u = w / 100f
        overlay.onTap = null; scene?.setOnTouchListener(null)
        // thoat che do chia doi: tra camera ve toan man, ban do ve cua so goc
        overlay.layoutParams = FrameLayout.LayoutParams(-1, -1).also { overlay.x = 0f; overlay.y = 0f }
        hud.layoutParams = FrameLayout.LayoutParams(-1, -1); hud.x = 0f; hud.y = 0f
        map.square = false; map.bannerPx = 0f; map.footPx = 0f
        val topMin = { 2.2f * u + 4.6f * u + 1.2f * u + 6f * u }   // duoi hang thong so + so toc do
        temp.layoutParams = FrameLayout.LayoutParams((27 * u).toInt(), (6.2f * u).toInt())
        map.layoutParams = FrameLayout.LayoutParams((26 * u).toInt(), (19.5f * u).toInt())
        val pad = 1.8f * u
        makeDraggable(temp, topMin, pad, prefs.tempCorner) { prefs.tempCorner = it }
        makeDraggable(map, topMin, pad, prefs.mapCorner) { prefs.mapCorner = it }
        showPips()
    }

    /** Chia doi man: trai = camera + lop ve ADAS, phai = ban do (khong keo duoc, o nhiet an). */
    private fun applySplit(w: Int) {
        // 05/12 bo cuc da chot (gia-lap-vinfast-chia-6-4-v2): trai 60% camera + thanh so lieu, phai 40% ban do LANE, mep bang re ngang mep thanh tren
        val half = (w * 0.6f).toInt()
        val hh = root.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
        hud.layoutParams = FrameLayout.LayoutParams(half, hh); hud.x = 0f; hud.y = 0f
        map.square = true; map.bannerPx = hud.topH(half, hh); map.footPx = hud.botH(half, hh)
        overlay.setOnTouchListener(null)            // dam bao overlay nhan cham nut chip o nua trai
        overlay.onTap = null; scene?.setOnTouchListener(null)
        overlay.layoutParams = FrameLayout.LayoutParams(half, -1).also { overlay.x = 0f; overlay.y = 0f }
        map.setOnTouchListener(null)                // ban do co dinh nua phai, khong keo
        map.layoutParams = FrameLayout.LayoutParams(w - half, -1).also { map.x = half.toFloat(); map.y = 0f }
        map.requestLayout(); overlay.requestLayout()
        val c = overlay.calib
        temp.visibility = View.GONE
        map.visibility = if (c) View.GONE else View.VISIBLE
        // canh 3D thay ban do: nam dung cho nua phai
        if (prefs.scene3d == 2 && !c) { map.visibility = View.GONE; showScene(half.toFloat(), 0f, w - half, -1) } else hideScene()
        overlay.invalidate()
    }

    // ---------------- canh 3D kieu Tesla ----------------
    private fun ensureScene(): Scene3D = scene ?: Scene3D(this).also { sc ->
        scene = sc
        sc.view = prefs.scene3dView; sc.deco = prefs.scene3dDeco; sc.camSkin = prefs.scene3dCamSkin
        sc.onView = { v -> prefs.scene3dView = v }     // nut doi goc ngay tren man 3D
        sc.egoFile = prefs.egoGlb.ifEmpty { null }; sc.egoFlip = prefs.egoFlip; sc.egoWhite = prefs.egoWhite; sc.egoKind = prefs.egoKind
        root.addView(sc, root.indexOfChild(overlay) + 1, FrameLayout.LayoutParams(1, 1))
    }

    private fun showScene(x: Float, y: Float, w: Int, h: Int) {
        val sc = ensureScene()
        sc.layoutParams = FrameLayout.LayoutParams(w, h); sc.x = x; sc.y = y
        if (sc.visibility != View.VISIBLE) { sc.visibility = View.VISIBLE; sc.resume() }
        svc?.scene3d = true
        btn3d.bringToFront()
    }

    private fun hideScene() {
        val sc = scene ?: return
        if (sc.visibility == View.VISIBLE) { sc.visibility = View.GONE; sc.pause() }
        svc?.scene3d = false
    }

    /** 23/11: cham o PiP tren man 3D -> doi cho: camera toan man, 3D thu vao PiP; cham lai PiP 3D -> doi nguoc. */
    private var swap3d = false

    /** Toan man 3D: camera thu nho thanh cua so goc tren-phai (cham van vao nut cai dat / chia doi duoc). */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun applyScene(w: Int) {
        val u = w / 100f
        val pw = (34 * u).toInt(); val ph = pw * 9 / 16; val px = w - pw - 1.6f * u; val py = 1.6f * u
        overlay.setOnTouchListener(null)
        if (!swap3d) {
            showScene(0f, 0f, -1, -1)
            scene?.setOnTouchListener(null)
            overlay.layoutParams = FrameLayout.LayoutParams(pw, ph); overlay.x = px; overlay.y = py
            overlay.pip = true
            overlay.onTap = { swap3d = true; sizePips(root.width) }
            camGl?.bringToFront(); overlay.bringToFront()
            // nut Cai dat co man hinh (to nhu ban camera toan man), ngay duoi PiP
            val gs = (6.4f * u).toInt()
            btnGear.layoutParams = FrameLayout.LayoutParams(gs, gs); btnGear.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 3.4f * u)
            btnGear.x = w - gs - 1.6f * u; btnGear.y = py + ph + 1.4f * u
            btnGear.visibility = View.VISIBLE; btnGear.bringToFront()
        } else {
            overlay.pip = false; btnGear.visibility = View.GONE
            overlay.onTap = null
            overlay.layoutParams = FrameLayout.LayoutParams(-1, -1); overlay.x = 0f; overlay.y = 0f
            hud.layoutParams = FrameLayout.LayoutParams(-1, -1); hud.x = 0f; hud.y = 0f
            // 23/11 toi: khung 3D nho xuong goc DUOI-phai (tren-phai che chip HUD/LANE, nut cai dat va cot bien)
            showScene(px, root.height - ph - 1.6f * u, pw, ph)
            var dx = 0f; var dy = 0f
            scene?.setOnTouchListener { _, e ->   // PiP 3D: khong xoay, cham = doi lai
                if (e.action == android.view.MotionEvent.ACTION_DOWN) { dx = e.x; dy = e.y }
                if (e.action == android.view.MotionEvent.ACTION_UP && Math.hypot((e.x - dx).toDouble(), (e.y - dy).toDouble()) < 24 * resources.displayMetrics.density) { swap3d = false; sizePips(root.width) }
                true
            }
            scene?.bringToFront()
        }
        btn3d.bringToFront()
        temp.visibility = View.GONE; map.visibility = View.GONE
        overlay.requestLayout(); overlay.invalidate()
    }

    private fun place3dBtn(w: Int) {
        val u = w / 100f; val s = (5.2f * u).toInt()
        btn3d.layoutParams = FrameLayout.LayoutParams(s, s)
        btn3d.x = 1.8f * u; btn3d.y = root.height * 0.52f
        btn3d.background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = 999f
            setColor(if (prefs.scene3d != 0) 0xee1e9e5a.toInt() else 0xcc141b25.toInt()); setStroke(3, 0x66ffffff) }
        btn3d.bringToFront()
    }

    /** Nut 3D tren man: tat <-> kieu bat gan nhat (toan man hoac thay ban do). */
    private fun toggle3d() {
        swap3d = false
        if (prefs.scene3d != 0) { prefs.scene3d = 0; toast("Tắt cảnh 3D") }
        else { prefs.scene3d = prefs.scene3dLast.coerceIn(1, 2); toast(if (prefs.scene3d == 1) "Cảnh 3D toàn màn · camera ở góc" else "Cảnh 3D thay bản đồ") }
        sizePips(root.width)
    }

    /** Cua so hep/gan vuong (o cua Cavio/chia man): rong < 1,3 x cao. */
    private val narrow get() = root.width > 0 && root.height > 0 && root.width < root.height * 1.3f

    private fun showPips() {
        if (prefs.scene3d == 1 && !overlay.calib) { applyScene(root.width); return }
        overlay.pip = false; btnGear.visibility = View.GONE
        // dang chinh tay diem tu trong che do 3D toan man: tra camera ve toan man de keo
        if (prefs.scene3d == 1 && overlay.calib) { hideScene(); if (!prefs.splitScreen && overlay.layoutParams.width != -1) { sizePips(root.width); return } }
        if (prefs.splitScreen && !narrow) { applySplit(root.width); return }
        val c = overlay.calib || prefs.hidePip || narrow      // hidePip = tat nhanh het cua so noi
        temp.visibility = View.GONE
        map.visibility = if (prefs.showMap && !c) View.VISIBLE else View.GONE
        // canh 3D thay ban do (khong chia doi): nam dung o cua so ban do
        if (prefs.scene3d == 2 && !overlay.calib && map.width > 1) { map.visibility = View.GONE; showScene(map.x, map.y, map.width, map.height) }
        else if (prefs.scene3d != 1) hideScene()
    }

    override fun onStart() {
        super.onStart()
        started = true
        cameraUi.removeCallbacks(wifiMonitor); cameraUi.post(wifiMonitor)
        svc?.uiVisible = true
        if (scene?.visibility == View.VISIBLE) scene?.resume()
        camGl?.onResume()
    }

    override fun onStop() {
        started = false
        cameraUi.removeCallbacks(wifiMonitor)
        // ra nen: bo ve camera, AI van chay trong dich vu
        svc?.uiVisible = false
        overlay.frame = null
        scene?.pause()
        camGl?.onPause()
        super.onStop()
    }

    /** Bat/tat ban do 3D: tao WebView ngay DUOI TileMap (cung khung), TileMap chi ve bang re / thanh duoi de len. */
    private fun setMap3d(on: Boolean) {
        val cur = map3d
        if (on && cur == null) {
            val m = try { com.evcarhud.adas.map3d.Map3DView(this) } catch (e: Throwable) { android.util.Log.w("LANE", "map3d", e); null } ?: return
            root.addView(m, root.indexOfChild(map), FrameLayout.LayoutParams(1, 1))
            m.follow(map)
            map.under = m
            map3d = m
        } else if (!on && cur != null) {
            map.under = null
            root.removeView(cur)
            cur.release()
            map3d = null
        }
    }

    override fun onDestroy() {
        map.under = null; map3d?.release(); map3d = null
        try { carConn?.type?.removeObserver(carObs) } catch (_: Throwable) {}
        svc?.onSnap = null
        svc?.onPreview = null
        svc?.glSink = null
        startupDialog?.dismiss()
        if (svc != null) try { unbindService(conn) } catch (_: Exception) {}
        super.onDestroy()
    }

    /** 24/12: doi ma ghep voi box: box dang noi se bi ngat, phai nhap ma moi. */
    private fun newBoxCode() {
        val link = svc?.box?.link ?: return
        AlertDialog.Builder(this).setTitle("Đổi mã ghép với box?").setMessage("Box đang nối sẽ bị ngắt. Anh nhập lại mã mới vào ô LANE trên box.")
            .setPositiveButton("Đổi mã") { _, _ -> link.changeCode(); refreshSettings() }.setNegativeButton("Giữ mã cũ", null).show()
    }

    // ---------------- quyen ----------------
    private val cameraUi = android.os.Handler(android.os.Looper.getMainLooper())
    private var scanKind: String? = null
    private val wifiMonitor = object : Runnable {
        override fun run() {
            val failed = CameraWifi.failure
            if (started && failed != null && failed == prefs.camSrc) {
                CameraWifi.failure = null
                val ssid = CameraWifi.get(this@MainActivity,failed)?.ssid
                if (failed=="70mai") {
                    toast("70mai chưa kết nối · đang tự thử lại. Cài đặt Camera để đổi Wi-Fi hoặc mật khẩu.")
                } else if (ssid != null && startupDialog?.isShowing != true) AlertDialog.Builder(this@MainActivity).setTitle("Không kết nối được Wi-Fi camera")
                    .setMessage("Có thể sai mật khẩu, camera ngoài vùng phủ hoặc Android chưa cho phép kết nối riêng.")
                    .setPositiveButton("Nhập mật khẩu") { _,_ -> cameraPassword(failed,ssid) }
                    .setNeutralButton("Wi-Fi thường") { _,_ -> CameraWifi.setHidden(this@MainActivity,failed,false); svc?.restartCam(); toast("Kết nối Wi-Fi camera trong cài đặt Android") }
                    .setNegativeButton("Đóng",null).show()
            }
            if(started) cameraUi.postDelayed(this,1000)
        }
    }
    private var startupDialog: AlertDialog? = null
    private fun showStartupCheck() {
        if (startupDialog?.isShowing == true || isFinishing) return
        val density=resources.displayMetrics.density
        fun dp(v:Int)=(v*density).toInt()
        val panel=android.widget.LinearLayout(this).apply {
            orientation=android.widget.LinearLayout.VERTICAL
            setPadding(dp(20),dp(10),dp(20),dp(8))
        }
        val heading=android.widget.TextView(this).apply { textSize=20f; setTextColor(0xffeff5ff.toInt()) }
        panel.addView(heading)
        val bar=android.widget.ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply {
            max=100; progress=0
            progressTintList=android.content.res.ColorStateList.valueOf(0xff48db9b.toInt())
        }
        panel.addView(bar,android.widget.LinearLayout.LayoutParams(-1,dp(12)))
        val grid=android.widget.LinearLayout(this).apply { orientation=android.widget.LinearLayout.HORIZONTAL }
        val columns=List(2){ android.widget.LinearLayout(this).apply { orientation=android.widget.LinearLayout.VERTICAL; setPadding(dp(4),dp(6),dp(4),dp(6)) } }
        columns.forEach { grid.addView(it,android.widget.LinearLayout.LayoutParams(0,-2,1f)) }
        val rows=List(10){ i ->
            android.widget.TextView(this).apply {
                textSize=15f; setPadding(dp(4),dp(3),dp(4),dp(3)); setTextColor(0xffaab3c0.toInt())
                columns[i/5].addView(this,android.widget.LinearLayout.LayoutParams(-1,-2))
            }
        }
        panel.addView(grid)
        val mode=android.widget.TextView(this).apply { textSize=14f; setTextColor(0xfff4bf50.toInt()); setPadding(0,dp(4),0,0) }
        panel.addView(mode)
        val scroll=android.widget.ScrollView(this).apply { addView(panel) }
        val d=AlertDialog.Builder(this).setTitle("EVCarHUD LANE · SYSTEM CHECK")
            .setView(scroll).setPositiveButton("Vào LANE",null)
            .setNegativeButton("Kiểm tra lại",null)
            .setNeutralButton("Chọn camera"){_,_->
                AlertDialog.Builder(this).setTitle("Nguồn camera").setItems(arrayOf("Điện thoại","70mai","Sinjet")){_,i->
                    selectSavedCamera(if(i==0)"phone" else if(i==1)"70mai" else "mirror")
                }.show()
            }.create()
        startupDialog=d; d.show()
        var completed=0
        var logged=false
        val update=object:Runnable {
            override fun run() {
                if(!d.isShowing || isDestroyed)return
                val data=StartupCheck.items(this@MainActivity,prefs.camSrc,overlay.snap)
                completed=(completed+1).coerceAtMost(data.size)
                rows.forEachIndexed { i,v ->
                    val item=data[i]
                    val state=if(i>=completed)0 else item.state
                    val mark=when(state){1->"✓";2->"!";3->"×";else->"○"}
                    v.text="$mark ${item.title}\n    ${if(i>=completed)"Đang chờ" else item.detail}"
                    v.setTextColor(when(state){1->0xff48db9b.toInt();2->0xfff4bf50.toInt();3->0xffff7474.toInt();else->0xffaab3c0.toInt()})
                }
                bar.progress=completed*100/data.size
                heading.text=if(completed==data.size)"100% · Đã kiểm tra" else "${bar.progress}% · Đang kiểm tra"
                mode.text=StartupCheck.mode(this@MainActivity,prefs.camSrc)
                if(completed==data.size && !logged && svc!=null){svc?.logLine("STARTUP "+data.joinToString(" | "){it.title+": "+it.detail});logged=true}
                cameraUi.postDelayed(this,if(completed<data.size)200 else 1000)
            }
        }
        d.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener { completed=0;logged=false;cameraUi.removeCallbacks(update);update.run() }
        d.setOnDismissListener {cameraUi.removeCallbacks(update);startupDialog=null}
        update.run()
    }
    private fun selectSavedCamera(kind: String) {
        if(kind!="phone" && CameraWifi.hidden(this,kind) && CameraWifi.get(this,kind)==null) {
            chooseCameraWifi(kind); return
        }
        val changed=prefs.camSrc!=kind
        prefs.camSrc=kind
        if(changed) svc?.switchCam() else svc?.ensureSavedCam()
        refreshSettings()
    }
    private fun chooseCameraWifi(kind: String) {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.NEARBY_WIFI_DEVICES) != PackageManager.PERMISSION_GRANTED) {
            scanKind=kind
            requestPermissions(arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES),12)
            return
        }
        val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as android.net.wifi.WifiManager
        try { wifi.startScan() } catch (_: Exception) {}
        val wait = AlertDialog.Builder(this).setMessage("Đang dò Wi-Fi camera…").setNegativeButton("Hủy",null).create()
        wait.show()
        cameraUi.postDelayed({
            if(!wait.isShowing || isFinishing || isDestroyed) return@postDelayed
            wait.dismiss()
            val found = try { wifi.scanResults.sortedByDescending { it.level }.filter { it.SSID.isNotBlank() }.distinctBy { it.SSID } } catch (_: Exception) { emptyList() }
            val names = found.map { it.SSID }
            val labels = found.map { "${it.SSID}   ${it.level} dBm" }
            val all = labels + "Nhập tên Wi-Fi thủ công" + "Dò lại"
            AlertDialog.Builder(this).setTitle(if(kind=="70mai") "Chọn Wi-Fi 70mai" else "Chọn Wi-Fi Sinjet")
                .setItems(all.toTypedArray()) { _,i ->
                    when {
                        i < names.size -> connectCameraWifi(kind,names[i],CameraWifi.get(this,kind)?.takeIf { it.ssid==names[i] }?.password ?: "12345678")
                        i == names.size -> {
                            val field=android.widget.EditText(this).apply { hint="Tên Wi-Fi camera"; setSingleLine(true) }
                            AlertDialog.Builder(this).setTitle("Tên Wi-Fi").setView(field).setPositiveButton("Kết nối") { _,_ ->
                                val ssid=field.text.toString().trim(); if(ssid.isNotEmpty()) connectCameraWifi(kind,ssid,"12345678")
                            }.setNegativeButton("Hủy",null).show()
                        }
                        else -> chooseCameraWifi(kind)
                    }
                }.setNegativeButton("Hủy",null).show()
        },1800)
    }
    private fun cameraPassword(kind: String, ssid: String) {
        val field=android.widget.EditText(this).apply {
            hint="Mật khẩu Wi-Fi"; inputType=android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        AlertDialog.Builder(this).setTitle(ssid).setView(field).setPositiveButton("Kết nối") { _,_ ->
            val pass=field.text.toString()
            if(pass.length in 8..63) connectCameraWifi(kind,ssid,pass) else toast("Mật khẩu WPA2 cần 8–63 ký tự")
        }.setNegativeButton("Hủy",null).show()
    }
    private fun connectCameraWifi(kind: String, ssid: String, pass: String) {
        val old=CameraWifi.get(this,kind)
        val same=old?.ssid==ssid && old?.password==pass && CameraWifi.hidden(this,kind)
        CameraWifi.failure=null
        if(same && prefs.camSrc==kind) { svc?.ensureSavedCam(); refreshSettings(); return }
        CameraWifi.select(kind,ssid,pass)
        CameraWifi.setHidden(this,kind,true)
        val changed=prefs.camSrc!=kind
        prefs.camSrc=kind
        if(changed) svc?.switchCam() else svc?.restartCam()
        toast("Đang kết nối camera · xác nhận Android nếu được hỏi")
        refreshSettings()
    }

    private fun askPerms() {
        val need = mutableListOf(Manifest.permission.CAMERA, Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 31) { need += Manifest.permission.BLUETOOTH_SCAN; need += Manifest.permission.BLUETOOTH_CONNECT }
        if (Build.VERSION.SDK_INT >= 33) { need += Manifest.permission.POST_NOTIFICATIONS; need += Manifest.permission.NEARBY_WIFI_DEVICES }
        val missing = need.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) startService() else requestPermissions(missing.toTypedArray(), 1)
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(code, perms, res)
        if(code==12) { val k=scanKind; scanKind=null; if(k!=null && res.firstOrNull()==PackageManager.PERMISSION_GRANTED) chooseCameraWifi(k) else toast("Cần quyền thiết bị lân cận để kết nối Wi-Fi"); return }
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startService()
        else AlertDialog.Builder(this).setMessage("App cần quyền Camera để nhìn làn đường.").setPositiveButton("OK") { _, _ -> finish() }.show()
    }

    private fun startService() {
        AdasService.start(this)
        bindService(Intent(this, AdasService::class.java), conn, Context.BIND_AUTO_CREATE)
    }

    // ---------------- cai dat ----------------
    private fun startCalib() {
        // dau + bat dau o diem tu dang dung
        val g = svc?.currentGeom()
        val p = FloatArray(2)
        if (g != null && g.project(1000f, 0f, 0f, p, 0)) { overlay.vpX = p[0] / g.w; overlay.vpY = p[1] / g.h }
        else { overlay.vpX = 0.5f; overlay.vpY = 0.5f }
        overlay.calib = true
        showPips()
    }

    private fun menu(title: String, items: List<Pair<String, () -> Unit>>) {
        AlertDialog.Builder(this).setTitle(title).setItems(items.map { it.first }.toTypedArray()) { _, k -> items[k].second() }.show()
    }

    private var setView: SettingsView? = null

    /** Man cai dat kinh mo 2 cot (19/11): danh muc trai, noi dung phai. */
    private fun settings() {
        if (setView != null) return
        val v = SettingsView(this, settingCats()) { closeSettings() }
        setView = v
        root.addView(v, FrameLayout.LayoutParams(-1, -1))
        hud.visibility = View.GONE  // 05/12: thanh HudBar khong de len Cai dat
        if (Build.VERSION.SDK_INT >= 31) {
            val blur = android.graphics.RenderEffect.createBlurEffect(28f, 28f, android.graphics.Shader.TileMode.CLAMP)
            overlay.setRenderEffect(blur); temp.setRenderEffect(blur); map.setRenderEffect(blur)
        }
    }

    private fun closeSettings() {
        val v = setView ?: return
        root.removeView(v); setView = null
        if (Build.VERSION.SDK_INT >= 31) { overlay.setRenderEffect(null); temp.setRenderEffect(null); map.setRenderEffect(null) }
    }

    private fun refreshSettings() = setView?.refresh()

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (setView != null) closeSettings() else @Suppress("DEPRECATION") super.onBackPressed()
    }

    private fun onOff(b: Boolean) = if (b) "bật" else "tắt"

    private fun settingCats(): List<SettingsView.Cat> {
        return listOfNotNull(
            SettingsView.Cat("canh", "Cảnh báo", { if (prefs.beep) "ting · ${if (prefs.signs) "biển" else "tắt biển"}" else "im lặng" }) { listOf(
                T("Tiếng ting cảnh báo", "lệch làn, xe trước quá gần, vượt tốc độ", { prefs.beep }, { b -> prefs.beep = b; if (b) svc?.beeper?.test() }, false),
                S("Âm lượng", null, listOf("Nhỏ", "Vừa", "To"), { prefs.vol }, { k -> prefs.vol = k; svc?.beeper?.setVolume(k); svc?.beeper?.test() }, true),
                T("Cảnh báo lệch làn", "trên 50 km/h · tắt khi đi phố đông", { prefs.ldwOn }, { b -> prefs.ldwOn = b }, true),
                S("Độ nhạy xe trước", "sớm = báo sớm hơn, dễ kêu hơn", listOf("Sớm", "Vừa", "Muộn"), { prefs.fcwSens }, { k -> prefs.fcwSens = k }, true),
                H("Biển & tốc độ"),
                T("Đọc biển giao thông", "camera đọc biển khi xe chạy", { prefs.signs }, { b -> prefs.signs = b }, false),
                T("Đèn giao thông + đếm giây", "quét khi xe chậm/dừng gần giao lộ · dừng đèn đỏ thì AI nghỉ bớt cho mát máy · ting khi chuyển xanh", { prefs.tlight }, { b -> prefs.tlight = b }, false),
                S("Kêu khi vượt tốc độ", "chỉ theo biển thật / Waze / GOFA", listOf("Tắt", "+0", "+5", "+10"),
                    { when (prefs.overKmh) { -1 -> 0; 0 -> 1; 10 -> 3; else -> 2 } }, { k -> prefs.overKmh = intArrayOf(-1, 0, 5, 10)[k] }, true),
                T("Biển tốc độ từ Waze / GOFA", "bong bóng tốc độ của app dẫn đường", { prefs.navLimit }, { b -> prefs.navLimit = b }, true),
                T("Tốc độ mặc định theo luật", "50 / 60 khi chưa thấy biển (bản đồ OSM)", { prefs.defLimit }, { b -> prefs.defLimit = b }, false),
                T("Camera phạt nguội", "lấy từ Waze / GOFA", { prefs.camAlert }, { b -> prefs.camAlert = b }, false),
            ) },
            SettingsView.Cat("cam", "Camera", { (when (prefs.camSrc) { "mirror" -> "cam gương"; "70mai" -> "70mai"; else -> "ĐT" }) + " · " + (if (!prefs.autoCalib) "chỉnh tay" else if (prefs.calibrated) "đã hiệu chỉnh" else "đang học") }) { listOfNotNull(
                S("Nguồn camera", null, listOf("Điện thoại", "Cam gương", "70mai"), { when (prefs.camSrc) { "mirror" -> 1; "70mai" -> 2; else -> 0 } }, { k ->
                    val m = when (k) { 1 -> "mirror"; 2 -> "70mai"; else -> "phone" }
                    selectSavedCamera(m)
                }, false),
                A("Kiểm tra kết nối", "Wi-Fi kép, Internet, camera, AI", null) { showStartupCheck() },
                if (prefs.camSrc != "phone") A("Đo độ trễ camera", "xe đỗ · úp màn điện thoại trước ống kính, app tự đo", null) { svc?.let { sv -> closeSettings(); DoTre(this, sv, prefs.camSrc).show() } } else null,
                if (prefs.camSrc != "phone") A("Chọn Wi-Fi camera", CameraWifi.get(this,prefs.camSrc)?.ssid ?: "Chưa lưu camera", null) { chooseCameraWifi(prefs.camSrc) } else null,
                if (prefs.camSrc != "phone") A("Nhập lại mật khẩu", "Nếu mật khẩu mặc định không kết nối được", null) { val k=prefs.camSrc; val ssid=CameraWifi.get(this,k)?.ssid; if(ssid!=null) cameraPassword(k,ssid) else chooseCameraWifi(k) } else null,
                if (prefs.camSrc == "70mai") T("Giải mã nhanh 70mai (thử)", "Giảm trễ hình bằng giải mã phần cứng như app 70mai; lỗi/khựng thì tắt để về FFmpeg cũ", { prefs.mai70Fast }, { b -> prefs.mai70Fast = b; Mai70Cam.resetEngine(this); svc?.restartCam() }, false) else null,
                if (prefs.camSrc != "phone") T("Wi-Fi ẩn (thử nghiệm)", "Tách mạng camera khỏi Wi-Fi Internet nếu máy hỗ trợ", { CameraWifi.hidden(this,prefs.camSrc) }, { b -> CameraWifi.setHidden(this,prefs.camSrc,b); svc?.restartCam() }, false) else null,
                if (prefs.camSrc != "phone") A("Quên camera", "Xóa SSID và mật khẩu đã lưu", null) { CameraWifi.forget(this,prefs.camSrc); prefs.camSrc="phone"; svc?.switchCam(); refreshSettings() } else null,
                // Cac muc sau chi cho cam Wi-Fi (cam guong / 70mai)
                if (prefs.camSrc != "phone") H("Camera Wi-Fi — hiệu năng & hình ảnh") else null,
                if (prefs.camSrc != "phone") S("Độ phân giải", "720p mát, mượt, đỡ trễ · AI tự thu nhỏ ảnh nên 720p không giảm độ chính xác", listOf("720p", "1080p"), { if (prefs.camHd) 1 else 0 }, { k -> val hd = k == 1; if (hd != prefs.camHd) { prefs.camHd = hd; svc?.restartCam(); toast(if (hd) "1080p: nét hơn, nóng & trễ hơn" else "720p: mát, mượt, đỡ trễ") } }, true) else null,
                if (prefs.camSrc != "phone") T("Làm nét vật cản", "tăng nét viền xe/vật phía trước, giảm mờ xung quanh", { prefs.camSharpen }, { b -> prefs.camSharpen = b }, true) else null,
                T("Vẽ hình camera bằng GPU", "mượt 30 khung/giây, mát máy hơn · tắt = cách cũ (cần mở lại app)", { prefs.gpuPreview }, { b -> prefs.gpuPreview = b; toast("Mở lại app để áp dụng") }, true),
                if (prefs.camSrc != "phone") T("Cân màu tự động", "chống ám/bệt màu, màu trung thực hơn", { prefs.camColor }, { b -> prefs.camColor = b }, true) else null,
                H("Hiệu chỉnh"),
                T("Tự hiệu chỉnh", svc?.calibInfo()?.lineSequence()?.firstOrNull() ?: "bật lại = học lại từ đầu", { prefs.autoCalib }, { b -> svc?.setAuto(b); if (b) toast("Học lại từ đầu: chạy thẳng 1–2 phút trên đường có vạch để app tự học"); refreshSettings() }, false),
                A("Chỉnh tay (kéo điểm tụ)", null, null) { closeSettings(); startCalib() },
                A("Chiều cao camera", "từ camera xuống mặt đường", "%.1f m".format(prefs.camH)) {
                    val hs = arrayOf(0.9f, 1.0f, 1.1f, 1.2f, 1.3f, 1.4f, 1.5f, 1.7f, 1.9f)
                    AlertDialog.Builder(this).setTitle("Camera cách mặt đường")
                        .setItems(hs.map { "%.1f m".format(it) }.toTypedArray()) { _, k -> prefs.camH = hs[k]; svc?.reloadSettings(false); refreshSettings() }.show()
                },
            ) },
            SettingsView.Cat("hien", "Hiển thị", { if (prefs.hidePip) "ẩn PiP" else listOfNotNull(if (prefs.showMap) "bản đồ" else null, if (prefs.showTemp) "nhiệt" else null).joinToString(" · ").ifEmpty { "gọn" } }) { listOf(
                T("Chia đôi màn (camera | bản đồ)", "trái camera + ADAS, phải bản đồ · bật nhanh bằng nút ◫ trên màn", { prefs.splitScreen }, { b -> prefs.splitScreen = b; overlay.split = b; sizePips(root.width) }, true),
                // 05/12: an "Mau xe 3D" (3D dang an, nut 3D GONE) - giu egoModelDialog() de bat lai
                T("Ẩn cửa sổ nổi (PiP)", "ẩn nhanh bản đồ + ô nhiệt để xem camera gọn", { prefs.hidePip }, { b -> prefs.hidePip = b; showPips() }, false),
                T("Bản đồ góc", "kéo để đổi góc", { prefs.showMap }, { b -> prefs.showMap = b; showPips() }, false),
                T("Bản đồ 3D (MapLibre)", "nhà 3D, góc nhìn sau xe · mất mạng / lỗi tải tự về bản đồ 2D", { prefs.map3d }, { b -> prefs.map3d = b; setMap3d(b) }, true),
                S("Nguồn bản đồ", "bản đồ 2D (khi tắt bản đồ 3D)", listOf("Google tối", "OpenStreetMap"), { if (prefs.mapSrc == "osm") 1 else 0 }, { k -> prefs.mapSrc = if (k == 1) "osm" else "google"; map.source = prefs.mapSrc }, false),
                T("Bản đồ Google tự sáng/tối (ngày/đêm)", "ngày hiện bản đồ sáng, đêm đổi sang nền tối theo giờ mặt trời · chỉ với nguồn Google", { prefs.mapAuto }, { b -> prefs.mapAuto = b; map.autoDayNight = b }, true),
                S("Cỡ số khoảng cách + biển", "biển tốc độ, biển báo, camera", listOf("Nhỏ", "Vừa", "To", "Rất to"), { prefs.signSize }, { k -> prefs.signSize = k; overlay.signScale = SIGN_SCALE[k]; overlay.invalidate() }, true),
                S("Nguồn dẫn đường (bản đồ + màn xe Android Auto)", "Waze/Google Maps chạy nền: LANE vẽ bảng rẽ của app đó · Google Maps cần quyền đọc thông báo", listOf("Tự động", "LANE", "Waze", "Google Maps"),
                    { listOf("auto", "lane", "waze", "gmaps").indexOf(prefs.navSrc).coerceAtLeast(0) },
                    { k -> prefs.navSrc = listOf("auto", "lane", "waze", "gmaps")[k]; if (k == 3 || k == 0) gmapsAccess() }, true),
                T("Ô nhiệt độ pin", "Hiển thị nhiệt độ pin ở góc dưới trái", { prefs.showTemp }, { b -> prefs.showTemp = b; overlay.showBatteryTemp = b; showPips() }, false),
                T("Vạch làn kéo xuống đáy màn", "tắt = cắt ở mép taplo", { prefs.overHood }, { b -> prefs.overHood = b; overlay.overHood = b; overlay.invalidate() }, false),
            ) },
            SettingsView.Cat("hud", "HUD & kết nối", { if (svc?.hudConnected() == true) "đã nối" else "chưa nối" }) { listOf(
                A("Trạng thái HUD", svc?.hudStatus() ?: "dịch vụ chưa chạy", null) { },
                A("Tìm lại HUD", "quên HUD cũ, dò lại", null) { svc?.findHudAgain(); toast("Đang tìm HUD…"); refreshSettings() },
                T("Gửi biển tốc độ lên HUD", "biển camera đọc được (cần firmware 1.0.57)", { prefs.hudSign }, { b -> prefs.hudSign = b }, true),
                // 05/12: an "Android Auto – kiem tra USB" (chi la huong dan, LANE chua chieu duoc len AA) - giu aaGuide()
                H("Box trên xe (EVLauncher)"),
                T("Gửi hình LANE sang box", svc?.box?.status() ?: "dịch vụ chưa chạy", { svc?.box?.link?.on == true }, { b -> svc?.box?.link?.switch(b) }, true),
                A("Mã ghép", "nhập một lần vào ô LANE trên box · bấm để đổi mã", svc?.box?.link?.code) { newBoxCode() },
                H("Waze Mod"),
                A("Nối thẳng Waze Mod", svc?.wazeStatus() ?: "", null) { wazeAccess() },
                H("VietMap Live"),
                A("Đọc tin VietMap Live (widget)", (svc?.vmlStatus() ?: "") + " · biển tốc độ, biển sắp tới + khoảng cách, 2 cảnh báo → HUD", null) { vmlAccess() },
            ) },
            // 05/12 (chu du an chon An): muc Dan duong chi hien khi dang dan (de con nut Ket thuc), dan duong dung Waze/GOFA
            if (!Nav.active) null else SettingsView.Cat("dan", "Dẫn đường", { if (Nav.active) "đang dẫn" else if (prefs.hereKey.isEmpty()) "OSRM" else "HERE" }) { listOfNotNull(
                if (Nav.active) A("Kết thúc dẫn đường", Nav.dest?.name, null) { Nav.stop(); refreshSettings() } else null,
                A("Cách dùng", "mở trạm từ app EVCarHUD Charge, hoặc chia sẻ link HERE WeGo / Google Maps vào app này", null) { },
                A("Khoá HERE (tính đường)", if (prefs.hereKey.isEmpty()) "chưa có, đang dùng OSRM" else "đã lưu …" + prefs.hereKey.takeLast(4), null) { hereKeyDialog() },
                S("Chọn đường", "nhanh nhất: theo kẹt xe nếu có khoá HERE · ngắn nhất: ít km nhất", listOf("Nhanh nhất", "Ngắn nhất"), { if (prefs.routeMode == "short") 1 else 0 }, { k -> prefs.routeMode = if (k == 1) "short" else "fast"; Nav.mode = prefs.routeMode }, false),
            ) },
            SettingsView.Cat("nang", "Hiệu năng & nhiệt", { arrayOf("tiết kiệm", "cân bằng", "tối đa")[prefs.perf.coerceIn(0, 2)] }) { listOf(
                S("Chế độ", "tiết kiệm: AI 3 lần/giây, đọc biển thưa hơn · tối đa: chỉ giảm khi pin ≥ 43°", listOf("Tiết kiệm", "Cân bằng", "Tối đa"), { prefs.perf }, { k -> prefs.perf = k }, true),
                S("Bộ xử lý AI", "Tự động: ưu tiên NPU, máy tự đối chiếu CPU, NPU sai thì tự về CPU", listOf("Tự động (NPU)", "Ép CPU"), { if (prefs.accel == "npu") 0 else 1 }, { k -> val a = if (k == 0) "npu" else "cpu"; if (a != prefs.accel) { prefs.accel = a; svc?.reloadSettings(true) } }, false),
                A("Nhiệt độ hiện tại", svc?.heatInfo() ?: "", null) { },
            ) },
            SettingsView.Cat("kt", "Kỹ thuật", { "chẩn đoán" }) { listOf(
                A("Số liệu AI + ghi 1 khung", null, null) { diag() },
                A("Báo cáo nhận diện 2D", "FPS thực, độ trễ, tuổi kết quả, mất vết, cảnh báo (10 giây gần nhất)", null) { report2d() },
                A("Đo hiệu năng AI (CPU/GPU/NPU)", "Chỉ khi dừng xe · khoảng 1 phút, máy ấm lên", null) { benchAi() },
                A("Video Replay AI", "Thử YOLO và đèn từ video đã quay; chỉ dùng khi dừng xe", null) { pickReplay() },
                A("Gửi log lên Drive", "Chia sẻ file log trực tiếp sang Google Drive khi đã dừng xe", null) { shareDiagnostic() },
                A("Xuất Diagnostic Log", "Lưu file .txt vào Drive hoặc bộ nhớ khi đã dừng xe", null) { exportDiagnostic() },
                A("Xem ảnh mô hình AI đang thấy", null, null) { showModelView() },
                T("Hiện dòng test/log trên màn", "dòng trạng thái AI + dòng \"Cam: FFMPEG…\" + số liệu hiệu chỉnh · tắt thì ẩn hết, vẫn giữ cảnh báo thật", { prefs.showDbg }, { b -> prefs.showDbg = b }, false),
            ) },
            SettingsView.Cat("tt", "Thông tin", { appVer() }) { listOf(
                A("Phiên bản app", null, appVer()) { },
                A("Mã HUD", null, prefs.hudMac.ifEmpty { "chưa có" }) { },
                A("Giới thiệu & giấy phép", null, null) { AlertDialog.Builder(this).setTitle("EVCarHUD LANE").setMessage(ABOUT).setPositiveButton("OK", null).show() },
                A("Thoát hẳn (tắt chạy nền)", null, null) {
                    startService(Intent(this, AdasService::class.java).setAction(AdasService.ACTION_STOP))
                    finish()
                },
            ) },
        )
    }

    private fun appVer() = try { packageManager.getPackageInfo(packageName, 0).versionName ?: "-" } catch (_: Exception) { "-" }

    /** Xin quyen doc du lieu Waze Mod (bang Cho phep / Tu choi cua Waze Mod). */
    private fun wazeAccess() {
        try { startActivityForResult(Intent(WazeModLink.ACTION_REQUEST).setPackage(WazeModLink.PKG), 7) }
        catch (e: Exception) { svc?.logLine("WAZEMOD xin quyen loi ${e.javaClass.simpleName} ${e.message}"); toast(svc?.wazeStatus() ?: "Không mở được Waze Mod (${e.javaClass.simpleName})") }
    }

    private var vmlPendingId = -1

    /** Gan widget VietMap Live cho app LANE (khong can dat widget ra man hinh chinh). Da gan thi hoi ngat. */
    private fun vmlAccess() {
        val s = svc ?: run { toast("Dịch vụ chưa chạy"); return }
        if (s.vmlBound()) {
            AlertDialog.Builder(this).setTitle("VietMap Live").setMessage(s.vmlStatus() + "\n\nMở VietMap Live chạy nền để widget cập nhật.")
                .setPositiveButton("OK", null).setNegativeButton("Ngắt widget") { _, _ -> s.vmlUnbind(); refreshSettings() }.show()
            return
        }
        val (id, ok) = s.vmlAllocate() ?: return
        if (ok) { vmlDone(id, true); return }
        vmlPendingId = id
        try {
            @Suppress("DEPRECATION") startActivityForResult(Intent(android.appwidget.AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, VmlWidget.PROVIDER)
                .putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_OPTIONS, VmlWidget.options()), 11)
        } catch (e: Exception) { s.vmlDiscard(id); vmlPendingId = -1; s.logLine("VML xin quyen loi ${e.javaClass.simpleName}"); toast("Máy không cho gắn widget (${e.javaClass.simpleName})") }
    }

    private fun vmlDone(id: Int, ok: Boolean) {
        val s = svc ?: return
        if (ok && s.vmlSave(id)) toast("Đã gắn widget VietMap Live · mở VML chạy nền")
        else { s.vmlDiscard(id); toast(if (ok) s.vmlStatus() else "Chưa cho phép gắn widget VietMap Live") }
        s.logLine("VML gan widget ${if (ok) "OK" else "tu choi"}")
        refreshSettings()
    }

    private fun egoModelDialog() {
        val noFile = prefs.egoGlb.isEmpty()
        val items = arrayOf((if (noFile && prefs.egoKind != "basic") "✓ " else "") + "Xe VF7 trắng (dựng sẵn)", (if (noFile && prefs.egoKind == "basic") "✓ " else "") + "Xe cơ bản (cũ)",
            (if (!noFile) "✓ " else "") + "Chọn file .glb…", (if (prefs.egoFlip) "✓ " else "") + "Quay đầu xe 180° (file .glb)", (if (prefs.egoWhite) "✓ " else "") + "Sơn trắng thân xe (file .glb)")
        AlertDialog.Builder(this).setTitle("Mẫu xe 3D của mình").setItems(items) { _, k ->
            when (k) {
                0 -> { prefs.egoGlb = ""; prefs.egoKind = "vf7"; applyEgo() }
                1 -> { prefs.egoGlb = ""; prefs.egoKind = "basic"; applyEgo() }
                2 -> try { @Suppress("DEPRECATION") startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 8) } catch (e: Exception) { toast("Không mở được trình chọn file") }
                3 -> { prefs.egoFlip = !prefs.egoFlip; applyEgo() }
                4 -> { prefs.egoWhite = !prefs.egoWhite; applyEgo() }
            }
        }.show()
    }

    private fun applyEgo() {
        scene?.let { it.egoFile = prefs.egoGlb.ifEmpty { null }; it.egoFlip = prefs.egoFlip; it.egoWhite = prefs.egoWhite; it.egoKind = prefs.egoKind; it.applyEgo() }
        refreshSettings()
    }

    private fun pickReplay() {
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("video/*"), 10)
        } catch (_: Exception) { toast("Không mở được trình chọn video") }
    }

    private fun shareDiagnostic() {
        val service=svc
        val stamp=java.text.SimpleDateFormat("yyyyMMdd-HHmmss",java.util.Locale.US).format(java.util.Date())
        val name="lane-${appVer()}-$stamp.txt"
        Thread {
            try {
                val log=service?.diagnosticText()?.takeIf { it.isNotBlank() }
                    ?: java.io.File(filesDir,"log-lan.txt").readText()
                val dir=java.io.File(cacheDir,"diagnostic-share").apply { mkdirs() }
                dir.listFiles()?.filter { it.isFile && System.currentTimeMillis()-it.lastModified()>86400000L }?.forEach { it.delete() }
                val f=java.io.File(dir,name)
                f.writeText(log,Charsets.UTF_8)
                val uri=androidx.core.content.FileProvider.getUriForFile(this,packageName+".diagnostics",f)
                runOnUiThread {
                    if(isFinishing || isDestroyed) return@runOnUiThread
                    val send=Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_STREAM,uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    send.clipData=android.content.ClipData.newRawUri(name,uri)
                    try {
                        startActivity(Intent(send).setPackage("com.google.android.apps.docs"))
                    } catch (_: android.content.ActivityNotFoundException) {
                        try { startActivity(Intent.createChooser(send,"Gửi Diagnostic Log")) }
                        catch (_: Exception) { toast("Không có ứng dụng chia sẻ log") }
                    } catch (_: Exception) { toast("Không mở được Google Drive; dùng Xuất Diagnostic Log") }
                }
            } catch (e: Exception) { runOnUiThread { toast("Lỗi chuẩn bị log: ${e.message}") } }
        }.start()
    }

    private fun aaGuide() {
        AlertDialog.Builder(this).setTitle("AA LAB – kiểm tra tương thích")
            .setMessage("1. Đỗ xe, bật Android Auto trên VinFast.\n2. Cắm cáp USB dữ liệu, mở khóa điện thoại và xác nhận kết nối.\n3. Mở Waze hoặc Google Maps trên màn xe.\n4. Mở LANE trên điện thoại, kiểm tra 70mai và HUD P4 vẫn có dữ liệu.\n5. Tắt màn điện thoại khi xe đỗ, kiểm tra HUD và log; bật lại nếu mất dữ liệu.\n\nBản này chỉ kiểm tra kết nối song song, chưa có AA Bridge hoặc hiển thị LANE trên màn xe. Không cần Shizuku.")
            .setPositiveButton("Cài đặt Android Auto") { _, _ ->
                try { startActivity(Intent("android.settings.APPLICATION_DETAILS_SETTINGS",android.net.Uri.parse("package:com.google.android.projection.gearhead"))) }
                catch (_: Exception) { toast("Tìm Android Auto trong Cài đặt điện thoại") }
            }.setNegativeButton("Đóng",null).show()
    }

    private fun exportDiagnostic() {
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date())
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/plain").putExtra(Intent.EXTRA_TITLE, "lane-${appVer()}-$stamp.txt"), 9)
        } catch (_: Exception) { toast("Không mở được trình lưu log") }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(req, res, data)
        if (req == 10 && res == RESULT_OK) {
            val uri = data?.data ?: return
            closeSettings()
            ReplayDialog.show(this, uri)
            return
        }
        if (req == 9 && res == RESULT_OK) {
            val uri = data?.data ?: return
            val service = svc
            Thread {
                try {
                    val log = service?.diagnosticText() ?: java.io.File(filesDir, "log-lan.txt").readText()
                    contentResolver.openOutputStream(uri, "wt")?.use { it.write(log.toByteArray(Charsets.UTF_8)) }
                        ?: throw java.io.IOException("Không mở được file")
                    runOnUiThread { toast("Đã lưu Diagnostic Log") }
                } catch (e: Exception) { runOnUiThread { toast("Lỗi xuất log: ${e.message}") } }
            }.start()
            return
        }
        if (req == 8 && res == RESULT_OK) {
            val uri = data?.data ?: return
            try {
                val f = java.io.File(filesDir, "xe-3d.glb")
                contentResolver.openInputStream(uri)!!.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
                val head = f.inputStream().use { val b = ByteArray(4); it.read(b); String(b, Charsets.ISO_8859_1) }
                if (head != "glTF") { f.delete(); toast("File không phải .glb (glTF nhị phân)"); return }
                if (f.length() > 40L shl 20) { f.delete(); toast("File quá lớn (> 40 MB), nên giảm bớt tam giác"); return }
                prefs.egoGlb = f.absolutePath; applyEgo(); toast("Đã nạp mẫu xe 3D (${f.length() / 1024} KB)")
            } catch (e: Exception) { toast("Lỗi đọc file: ${e.message}") }
        }
        if (req == 11) { val id = vmlPendingId; vmlPendingId = -1; if (id >= 0) vmlDone(id, res == RESULT_OK); return }
        if (req == 7) { svc?.logLine("WAZEMOD xin quyen ket qua $res"); toast(if (res == RESULT_OK) "Đã nối Waze Mod" else "Waze Mod chưa cho phép (bị đóng ngay hoặc bấm Từ chối)"); svc?.wazeRetry(); refreshSettings() }
    }

    private fun hereKeyDialog() {
        val e = android.widget.EditText(this).apply {
            setText(prefs.hereKey); hint = "Dán API key từ platform.here.com"; setSingleLine()
        }
        AlertDialog.Builder(this).setTitle("Khoá HERE Routing")
            .setMessage("Dùng để tính đường (chính xác hơn ở Việt Nam). Để trống thì dùng OSRM miễn phí. Khoá chỉ lưu trên máy này.")
            .setView(e)
            .setPositiveButton("Lưu") { _, _ -> prefs.hereKey = e.text.toString(); toast(if (prefs.hereKey.isEmpty()) "Dùng OSRM" else "Đã lưu khoá HERE") }
            .setNegativeButton("Huỷ", null).show()
    }

    /** Anh xam ma mo hinh nhan (tren: goc hep nhin xa, duoi: goc rong) de kiem tra hieu chinh / anh dau vao. */
    private fun showModelView() {
        val bm = svc?.modelView()
        if (bm == null) {
            AlertDialog.Builder(this).setMessage("Chưa có khung nào (AI đang dừng hoặc chưa chạy).").setPositiveButton("OK", null).show()
            return
        }
        val iv = android.widget.ImageView(this).apply {
            setImageBitmap(bm); adjustViewBounds = true; scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(android.graphics.Color.BLACK)
        }
        AlertDialog.Builder(this).setTitle("Ảnh mô hình thấy · " + (svc?.aiInfo() ?: ""))
            .setView(iv).setPositiveButton("Đóng", null).show()
    }

    /** CORE 2D: dong PERF2D (op/yolo/vet/canh bao) doc de hieu. */
    private fun report2d() {
        val s = svc ?: return
        val t = s.perfLine().replace(" | ", "\n")
        AlertDialog.Builder(this).setTitle("Báo cáo nhận diện 2D").setMessage(t).setPositiveButton("Đóng", null).show()
    }

    /** P2: do toc do tung bo xu ly tren may that (chay nen, hien ket qua). */
    private fun benchAi() {
        // khong do khi dang chay: Bench chiem het CPU/NPU ~1 phut, khong duoc tranh may voi canh bao ADAS
        val sp = svc?.speedKmh() ?: 0f
        // review Codex 05/12: khi do, AI tam dung -> pose dong bang; chi tin GPS con moi lam nguon huy
        if (svc?.gpsFresh() != true) {
            AlertDialog.Builder(this).setTitle("Đo hiệu năng AI").setMessage("Cần có GPS để đo (dùng GPS để tự dừng đo khi xe chạy).")
                .setPositiveButton("Đóng", null).show(); return
        }
        if (sp > 3f) {
            AlertDialog.Builder(this).setTitle("Đo hiệu năng AI").setMessage("Chỉ đo khi xe đứng yên (đang ${sp.toInt()} km/h).")
                .setPositiveButton("Đóng", null).show(); return
        }
        if (!Bench.running.compareAndSet(false, true)) { toast("Đang đo hiệu năng, chờ lần trước xong"); return }
        val tv = android.widget.TextView(this).apply { setTextIsSelectable(true); textSize = 13f; setPadding(32, 16, 32, 16); text = "Đang đo…" }
        val dlg = AlertDialog.Builder(this).setTitle("Đo hiệu năng AI").setView(android.widget.ScrollView(this).apply { addView(tv) })
            .setPositiveButton("Đóng", null).show()
        val s = svc
        s?.benchHold = true   // tam dung openpilot + YOLO xe trong luc do (canh bao tat, xe dang dung)
        Thread {
            val r = try {
                Bench.run(this, { val a = svc; a == null || !a.gpsFresh() || a.speedKmh() > 5f }) { p -> runOnUiThread { tv.text = "Đang đo: $p (ADAS tạm dừng)" } }
            } catch (e: Bench.Aborted) { "Đã dừng đo: xe bắt đầu chạy hoặc mất GPS, ADAS chạy lại." }
            catch (e: Throwable) { "Lỗi: ${e.message}" }
            finally { s?.benchHold = false; Bench.running.set(false) }
            svc?.logLine("BENCH " + r.replace("\n", " / "))
            runOnUiThread { if (dlg.isShowing) tv.text = r }
        }.start()
    }

    /** So lieu chan doan day du (khong bi cat nhu tieu de) + nut ghi 1 khung de gui phan tich. */
    private fun diag() {
        val s = svc ?: return
        AlertDialog.Builder(this).setTitle("Chẩn đoán AI").setMessage(s.calibInfo())
            .setPositiveButton("Ghi 1 khung") { _, _ ->
                android.widget.Toast.makeText(this, "Đang ghi khung tiếp theo…", android.widget.Toast.LENGTH_SHORT).show()
                s.requestDump { m -> AlertDialog.Builder(this).setMessage(m).setPositiveButton("OK", null).show() }
            }.setNeutralButton(if (prefs.showDbg) "Ẩn khỏi màn" else "Hiện trên màn") { _, _ -> prefs.showDbg = !prefs.showDbg }
            .setNegativeButton("Đóng", null).show()
    }

    /** Do cam guong Wi-Fi, hien ket qua tung dong + nut sao chep. */
    private fun probeCam() {
        val tv = android.widget.TextView(this).apply { setTextIsSelectable(true); textSize = 12f; setPadding(32, 16, 32, 16); text = "Đang dò… (khoảng 30 giây)\n" }
        val sv = android.widget.ScrollView(this).apply { addView(tv) }
        val sb = StringBuilder()
        AlertDialog.Builder(this).setTitle("Dò cam gương Wi-Fi").setView(sv)
            .setPositiveButton("Sao chép") { _, _ ->
                (getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                    .setPrimaryClip(android.content.ClipData.newPlainText("do-cam", sb.toString()))
            }.setNegativeButton("Đóng", null).show()
        Thread {
            Probe.run(this) { line -> svc?.logLine("DO CAM $line"); runOnUiThread { sb.append(line).append('\n'); tv.text = sb.toString() } }
        }.start()
    }

    private fun mapName(k: String) = when (k) { "osm" -> "OpenStreetMap"; else -> "Google (thử nghiệm, nền tối)" }

    /** 05/12: xin quyen doc thong bao (chi duong Google Maps) neu chua co. */
    private fun gmapsAccess() {
        val ok = android.provider.Settings.Secure.getString(contentResolver, "enabled_notification_listeners")?.contains(packageName) == true
        if (ok) return
        toast("Bật \"EVCarHUD LANE · dẫn đường Google Maps\" để đọc chỉ đường của Google Maps")
        try { startActivity(android.content.Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) } catch (_: Exception) {}
    }

    companion object {
        val VIEWS3D = listOf("chase", "high", "low", "fsd")
        private const val ABOUT = "Nhận diện làn đường, mép đường, xe phía trước và đường đi dùng mô hình openpilot " +
            "(driving_vision, driving_policy v0.10.3) của comma.ai, giấy phép MIT.\n\n" +
            "Đọc biển giao thông: mô hình YOLO11n 56 loại biển Việt Nam (github.com/Namvipcf/vietnamese-traffic-sign-yolo11, giấy phép MIT).\nHình biển mẫu: gói @road-signs/vn (github.com/karlnorling/road-signs, giấy phép MIT).\nNhận loại xe: YOLOX-Nano (Megvii, giấy phép Apache-2.0). Cảnh 3D: Three.js (giấy phép MIT). Font Be Vietnam Pro (SIL OFL 1.1).\n\n" +
            "Chỉ hỗ trợ cảnh báo, không thay người lái. Bản đồ © OpenStreetMap contributors.\n\n" +
            "Chống nóng máy: AI chạy 5–20 lần/giây theo tốc độ, dừng khi xe đỗ hoặc máy quá nóng. " +
            "Nên gắn điện thoại chỗ cửa gió điều hoà, sạc 18–20 W."
    }
}
