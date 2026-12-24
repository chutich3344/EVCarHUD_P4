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
 * Man hinh chinh: hinh camera toan man + lop ve (Overlay) + so lieu noi (MainBar).
 * Thoat ra (vd. mo Waze) thi dich vu van chay nen, chi bo ve camera cho mat may.
 */
class MainActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var root: FrameLayout
    private lateinit var overlay: Overlay
    private lateinit var bar: MainBar
    private var svc: AdasService? = null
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
            s.onSnap = { sn ->
                if (!sn.camLive) overlay.frame = null
                syncGl(sn.camLive); overlay.snap = sn; bar.snap = sn
                bar.box = s.box?.link.let { l -> if (l?.on != true) MainBar.Box.OFF else if (l.connected) MainBar.Box.ON else MainBar.Box.WAIT }
                showBar()
            }
            s.onPreview = { bm -> if (camGl == null) overlay.frame = bm }
            s.glSink = camGl?.let { g -> { im: YuvFrame -> g.flip = s.camFlip(); g.push(im) } }
            s.uiVisible = started
        }
        override fun onServiceDisconnected(n: ComponentName?) { svc = null }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        prefs = Prefs(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // hien phien ban moi lan mo app de biet da cai dung ban (nguoi dung hoi 20/11)
        android.widget.Toast.makeText(this, "App LANE ${appVer()}", android.widget.Toast.LENGTH_LONG).show()
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        root = FrameLayout(this).apply { setBackgroundColor(0xff0b0e13.toInt()) }
        overlay = Overlay(this).also { it.overHood = prefs.overHood }
        // 12/12 (#38): hinh camera ve bang GPU nam DUOI overlay (overlay chi ve HUD/vach/xe de len)
        if (prefs.gpuPreview) camGl = try { CamGL(this).also { g -> g.colorBoost = prefs.camColor; g.sharpen = prefs.camSharpen; root.addView(g, FrameLayout.LayoutParams(-1, -1)) } } catch (e: Throwable) { null }
        root.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        bar = MainBar(this) { key -> settings(key) }
        root.addView(bar, FrameLayout.LayoutParams(-1, -1))
        overlay.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> camGl?.let { g -> overlay.imgDst(g.dst) } }
        setContentView(root)
        overlay.onCalibDone = { ok ->
            if (ok) svc?.setManualVp(overlay.vpX, overlay.vpY)
            showBar()
        }
        askPerms()
        if (b == null && prefs.camSrc != "phone" && CameraWifi.get(this,prefs.camSrc)==null && CameraWifi.hidden(this,prefs.camSrc)) root.post { if (!isFinishing) showStartupCheck() }
    }

    private fun toast(t: String) = android.widget.Toast.makeText(this, t, android.widget.Toast.LENGTH_SHORT).show()

    private fun showBar() { bar.visibility = if (setView != null || overlay.calib) View.GONE else View.VISIBLE }

    override fun onStart() {
        super.onStart()
        started = true
        cameraUi.removeCallbacks(wifiMonitor); cameraUi.post(wifiMonitor)
        svc?.uiVisible = true
        camGl?.onResume()
    }

    override fun onStop() {
        started = false
        cameraUi.removeCallbacks(wifiMonitor)
        // ra nen: bo ve camera, AI van chay trong dich vu
        svc?.uiVisible = false
        overlay.frame = null
        camGl?.onPause()
        super.onStop()
    }

    override fun onDestroy() {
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
        val rows=List(9){ i ->
            android.widget.TextView(this).apply {
                textSize=15f; setPadding(dp(4),dp(3),dp(4),dp(3)); setTextColor(0xffaab3c0.toInt())
                columns[i/5].addView(this,android.widget.LinearLayout.LayoutParams(-1,-2))
            }
        }
        panel.addView(grid)
        val mode=android.widget.TextView(this).apply { textSize=14f; setTextColor(0xfff4bf50.toInt()); setPadding(0,dp(4),0,0) }
        panel.addView(mode)
        val scroll=android.widget.ScrollView(this).apply { addView(panel) }
        val d=AlertDialog.Builder(this).setTitle("Kiểm tra hệ thống")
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
        overlay.calib = true; overlay.invalidate()
        showBar()
    }

    private var setView: SettingsView? = null

    /** Man cai dat kinh mo 2 cot (19/11): danh muc trai, noi dung phai. key = mo thang trang do. */
    private fun settings(key: String? = null) {
        if (setView != null) return
        val v = SettingsView(this, settingCats()) { closeSettings() }
        setView = v
        if (key != null) v.selectKey(key)
        root.addView(v, FrameLayout.LayoutParams(-1, -1))
        showBar()
        if (Build.VERSION.SDK_INT >= 31) {
            val blur = android.graphics.RenderEffect.createBlurEffect(28f, 28f, android.graphics.Shader.TileMode.CLAMP)
            overlay.setRenderEffect(blur)
        }
    }

    private fun closeSettings() {
        val v = setView ?: return
        root.removeView(v); setView = null; showBar()
        if (Build.VERSION.SDK_INT >= 31) overlay.setRenderEffect(null)
    }

    private fun refreshSettings() = setView?.refresh()

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (setView != null) closeSettings() else @Suppress("DEPRECATION") super.onBackPressed()
    }

    private fun settingCats(): List<SettingsView.Cat> {
        return listOf(
            SettingsView.Cat("cam", "Camera", { (when (prefs.camSrc) { "mirror" -> "cam gương"; "70mai" -> "70mai"; else -> "điện thoại" }) + " · " + (if (!prefs.autoCalib) "chỉnh tay" else if (prefs.calibrated) "đã hiệu chỉnh" else "đang học") }) { listOfNotNull(
                S("Nguồn camera", "camera điện thoại, hoặc cam hành trình qua Wi-Fi", listOf("Điện thoại", "Cam gương", "70mai"), { when (prefs.camSrc) { "mirror" -> 1; "70mai" -> 2; else -> 0 } }, { k ->
                    val m = when (k) { 1 -> "mirror"; 2 -> "70mai"; else -> "phone" }
                    selectSavedCamera(m)
                }),
                A("Kiểm tra kết nối", "Wi-Fi kép, Internet, camera, AI", null) { showStartupCheck() },
                if (prefs.camSrc != "phone") A("Đo độ trễ camera", "xe đỗ · úp màn điện thoại trước ống kính, app tự đo", null) { svc?.let { sv -> closeSettings(); DoTre(this, sv, prefs.camSrc).show() } } else null,
                if (prefs.camSrc != "phone") A("Chọn Wi-Fi camera", CameraWifi.get(this,prefs.camSrc)?.ssid ?: "Chưa lưu camera", null) { chooseCameraWifi(prefs.camSrc) } else null,
                if (prefs.camSrc != "phone") A("Nhập lại mật khẩu", "Nếu mật khẩu mặc định không kết nối được", null) { val k=prefs.camSrc; val ssid=CameraWifi.get(this,k)?.ssid; if(ssid!=null) cameraPassword(k,ssid) else chooseCameraWifi(k) } else null,
                if (prefs.camSrc == "70mai") T("Giải mã nhanh 70mai (thử)", "Giảm trễ hình bằng giải mã phần cứng như app 70mai; lỗi/khựng thì tắt để về FFmpeg cũ", { prefs.mai70Fast }, { b -> prefs.mai70Fast = b; Mai70Cam.resetEngine(this); svc?.restartCam() }) else null,
                if (prefs.camSrc != "phone") T("Wi-Fi ẩn (thử nghiệm)", "Tách mạng camera khỏi Wi-Fi Internet nếu máy hỗ trợ", { CameraWifi.hidden(this,prefs.camSrc) }, { b -> CameraWifi.setHidden(this,prefs.camSrc,b); svc?.restartCam() }) else null,
                if (prefs.camSrc != "phone") A("Quên camera", "Xóa SSID và mật khẩu đã lưu", null) { CameraWifi.forget(this,prefs.camSrc); prefs.camSrc="phone"; svc?.switchCam(); refreshSettings() } else null,
                // Cac muc sau chi cho cam Wi-Fi (cam guong / 70mai)
                if (prefs.camSrc != "phone") H("Camera Wi-Fi — hiệu năng & hình ảnh") else null,
                if (prefs.camSrc != "phone") S("Độ phân giải", "720p mát, mượt, đỡ trễ · AI tự thu nhỏ ảnh nên 720p không giảm độ chính xác", listOf("720p", "1080p"), { if (prefs.camHd) 1 else 0 }, { k -> val hd = k == 1; if (hd != prefs.camHd) { prefs.camHd = hd; svc?.restartCam(); toast(if (hd) "1080p: nét hơn, nóng & trễ hơn" else "720p: mát, mượt, đỡ trễ") } }) else null,
                if (prefs.camSrc != "phone") T("Làm nét vật cản", "tăng nét viền xe/vật phía trước, giảm mờ xung quanh", { prefs.camSharpen }, { b -> prefs.camSharpen = b }) else null,
                T("Vẽ hình camera bằng GPU", "mượt 30 khung/giây, mát máy hơn · tắt = cách cũ (cần mở lại app)", { prefs.gpuPreview }, { b -> prefs.gpuPreview = b; toast("Mở lại app để áp dụng") }),
                if (prefs.camSrc != "phone") T("Cân màu tự động", "chống ám/bệt màu, màu trung thực hơn", { prefs.camColor }, { b -> prefs.camColor = b }) else null,
                H("Hiệu chỉnh"),
                T("Tự hiệu chỉnh", svc?.calibInfo()?.lineSequence()?.firstOrNull() ?: "bật lại = học lại từ đầu", { prefs.autoCalib }, { b -> svc?.setAuto(b); if (b) toast("Học lại từ đầu: chạy thẳng 1–2 phút trên đường có vạch để app tự học"); refreshSettings() }),
                A("Chỉnh tay (kéo điểm tụ)", null, null) { closeSettings(); startCalib() },
                A("Chiều cao camera", "từ camera xuống mặt đường", "%.1f m".format(prefs.camH)) {
                    val hs = arrayOf(0.9f, 1.0f, 1.1f, 1.2f, 1.3f, 1.4f, 1.5f, 1.7f, 1.9f)
                    AlertDialog.Builder(this).setTitle("Camera cách mặt đường")
                        .setItems(hs.map { "%.1f m".format(it) }.toTypedArray()) { _, k -> prefs.camH = hs[k]; svc?.reloadSettings(false); refreshSettings() }.show()
                },
            ) },
            SettingsView.Cat("lan", "Vạch làn", { if (prefs.ldwOn) "báo lệch làn" else "chỉ vẽ" }) { listOf(
                T("Báo khi lệch làn", "khi chạy trên 50 km/h, tắt nếu hay đi phố đông", { prefs.ldwOn }, { b -> prefs.ldwOn = b }),
                T("Kéo vạch xuống đáy màn", "tắt thì cắt ở mép taplo", { prefs.overHood }, { b -> prefs.overHood = b; overlay.overHood = b }),
                S("Bộ xử lý comma.ai", "Tự động: ưu tiên NPU, máy tự đối chiếu với CPU, NPU sai thì tự về CPU", listOf("Tự động (NPU)", "Ép CPU"), { if (prefs.accel == "npu") 0 else 1 }, { k -> val a = if (k == 0) "npu" else "cpu"; if (a != prefs.accel) { prefs.accel = a; svc?.reloadSettings(true) } }),
            ) },
            SettingsView.Cat("vat", "Vật cản và đèn", { if (prefs.tlight) "có đọc đèn" else "không đọc đèn" }) { listOf(
                S("Báo xe trước quá gần", "sớm thì báo sớm hơn, dễ kêu hơn", listOf("Sớm", "Vừa", "Muộn"), { prefs.fcwSens }, { k -> prefs.fcwSens = k }),
                T("Đèn giao thông và số giây", "đọc khi xe chạy dưới 70 km/h, dày hơn khi xe chậm hoặc dừng", { prefs.tlight }, { b -> prefs.tlight = b }),
            ) },
            SettingsView.Cat("box", "Ô LANE trên box", { if (svc?.box?.link?.on != true) "tắt" else if (svc?.box?.link?.connected == true) "đã nối" else "đang chờ" }) { listOf(
                T("Gửi hình LANE sang box", svc?.box?.status() ?: "dịch vụ chưa chạy", { svc?.box?.link?.on == true }, { b -> svc?.box?.link?.switch(b) }),
                A("Mã ghép", "nhập một lần vào ô LANE của EVLauncher, bấm để đổi mã", svc?.box?.link?.code) { newBoxCode() },
            ) },
            SettingsView.Cat("may", "Âm báo và máy", { if (prefs.beep) "có tiếng" else "im lặng" }) { listOf(
                T("Tiếng ting cảnh báo", "lệch làn, xe trước quá gần", { prefs.beep }, { b -> prefs.beep = b; if (b) svc?.beeper?.test() }),
                S("Âm lượng", null, listOf("Nhỏ", "Vừa", "To"), { prefs.vol }, { k -> prefs.vol = k; svc?.beeper?.setVolume(k); svc?.beeper?.test() }),
                S("Tốc độ xử lý", "tiết kiệm: mát máy hơn, quét thưa hơn. Tối đa: chỉ giảm khi pin từ 43°", listOf("Tiết kiệm", "Cân bằng", "Tối đa"), { prefs.perf }, { k -> prefs.perf = k }),
                A("Nhiệt độ hiện tại", svc?.heatInfo() ?: "", null) { refreshSettings() },
            ) },
            SettingsView.Cat("kt", "Hỗ trợ", { appVer() }) { listOf(
                A("Gửi log lên Drive", "khi đã dừng xe", null) { shareDiagnostic() },
                A("Lưu log vào máy", "file .txt, khi đã dừng xe", null) { exportDiagnostic() },
                A("Báo cáo nhận diện", "tốc độ xử lý, độ trễ, số lần cảnh báo", null) { report2d() },
                T("Hiện số liệu kỹ thuật trên màn", null, { prefs.showDbg }, { b -> prefs.showDbg = b }),
                A("Giới thiệu và giấy phép", null, null) { AlertDialog.Builder(this).setTitle("EVCarHUD LANE ${appVer()}").setMessage(ABOUT).setPositiveButton("OK", null).show() },
                A("Thoát hẳn (tắt chạy nền)", null, null) {
                    startService(Intent(this, AdasService::class.java).setAction(AdasService.ACTION_STOP))
                    finish()
                },
            ) },
        )
    }

    private fun appVer() = try { packageManager.getPackageInfo(packageName, 0).versionName ?: "-" } catch (_: Exception) { "-" }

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
    }

    /** CORE 2D: dong PERF2D (op/yolo/vet/canh bao) doc de hieu. */
    private fun report2d() {
        val s = svc ?: return
        val t = s.perfLine().replace(" | ", "\n")
        AlertDialog.Builder(this).setTitle("Báo cáo nhận diện 2D").setMessage(t).setPositiveButton("Đóng", null).show()
    }

    companion object {
        private const val ABOUT = "Nhận diện làn đường, mép đường, xe phía trước và đường đi dùng mô hình openpilot " +
            "(driving_vision, driving_policy v0.10.3) của comma.ai, giấy phép MIT.\n\n" +
            "Nhận vật cản và đèn giao thông: YOLOX-Nano (Megvii, giấy phép Apache-2.0). Font Be Vietnam Pro (SIL OFL 1.1).\n\n" +
            "Chỉ hỗ trợ cảnh báo, không thay người lái.\n\n" +
            "Chống nóng máy: AI chạy 5–20 lần/giây theo tốc độ, dừng khi xe đỗ hoặc máy quá nóng. " +
            "Nên gắn điện thoại chỗ cửa gió điều hoà, sạc 18–20 W."
    }
}
