package com.evcarhud.nav

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebView
import org.json.JSONArray
import org.json.JSONObject

/** Giao dien = trang assets/app.html (MapLibre GL JS + nen OpenFreeMap) trong WebView; moi viec that do Core lam. */
class MainActivity : Activity() {
    private lateinit var web: WebView
    private var pendingPerm: PermissionRequest? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        Core.init(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = 0xFF0B0D14.toInt()
        web = WebView(this)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.mediaPlaybackRequiresUserGesture = false
        web.setBackgroundColor(0xFF0B0D14.toInt())
        web.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(m: ConsoleMessage) = true
            // quet ma QR Wi-Fi camera bang getUserMedia trong trang
            override fun onPermissionRequest(r: PermissionRequest) {
                runOnUiThread {
                    if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) r.grant(r.resources)
                    else { pendingPerm = r; requestPermissions(arrayOf(Manifest.permission.CAMERA), 2) }
                }
            }
        }
        // goi ban do offline: tra o ban do / kieu / font tu may thay vi tai mang
        web.webViewClient = object : android.webkit.WebViewClient() {
            override fun shouldInterceptRequest(v: WebView, r: android.webkit.WebResourceRequest) =
                Offline.intercept(r.url.toString(), Core.prefs.offMap) ?: super.shouldInterceptRequest(v, r)
            override fun onPageFinished(v: WebView, url: String) { pageReady = true; pendingJs?.let { js(it) }; pendingJs = null }
        }
        web.addJavascriptInterface(Bridge(), "Android")
        web.loadUrl("file:///android_asset/app.html")
        setContentView(web)
        Core.ui = { t, o -> runOnUiThread { js("window.onEvt&&onEvt('$t',${o})") } }
        askPerms()
        handleShare(intent)
    }

    // ------------------------------------------------ 23/12: Chia se tu Google Maps -> diem den (tu tinh tuyen OSM)
    private var pageReady = false
    private var pendingJs: String? = null
    private fun deliver(s: String) = runOnUiThread { if (pageReady) js(s) else pendingJs = s }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); setIntent(i); handleShare(i) }

    private fun handleShare(i: Intent?) {
        if (i?.action != Intent.ACTION_SEND) return
        val t = i.getStringExtra(Intent.EXTRA_TEXT) ?: return
        i.action = null                                          // xoay man khong nhan lai
        deliver("toast('Đang đọc điểm đến từ Google Maps…')")
        Thread {
            val (nm, la, lo) = try { GmapsListener.fromShare(t) } catch (_: Exception) { Triple("", Double.NaN, Double.NaN) }
            if (!la.isNaN()) {
                val name = nm.ifEmpty { Router.reverse(la, lo) }.ifEmpty { "Điểm từ Google Maps" }
                deliver("extDest(" + JSONObject().put("name", name).put("lat", la).put("lon", lo) + ")")
            } else if (nm.isNotEmpty()) runOnUiThread {
                Core.search(nm) { a, _ ->
                    val x = a?.optJSONObject(0)
                    deliver(if (x != null) "extDest($x)" else "toast(" + JSONObject.quote("Không tìm được: $nm") + ")")
                }
            } else deliver("toast('Link Google Maps không có toạ độ')")
        }.start()
    }

    private fun js(s: String) { web.evaluateJavascript(s, null) }
    private fun cb(id: Int, v: Any?) = runOnUiThread { js("window.__cb&&__cb($id,${v ?: "null"})") }

    private fun askPerms() {
        val need = ArrayList<String>()
        need += Manifest.permission.ACCESS_FINE_LOCATION
        if (Build.VERSION.SDK_INT >= 31) { need += Manifest.permission.BLUETOOTH_CONNECT; need += Manifest.permission.BLUETOOTH_SCAN }
        if (Build.VERSION.SDK_INT >= 33) { need += Manifest.permission.POST_NOTIFICATIONS; need += Manifest.permission.NEARBY_WIFI_DEVICES }
        val miss = need.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (miss.isNotEmpty()) requestPermissions(miss.toTypedArray(), 1) else startSvc()
    }

    override fun onRequestPermissionsResult(rc: Int, p: Array<out String>, g: IntArray) {
        super.onRequestPermissionsResult(rc, p, g)
        if (rc == 2) {
            val r = pendingPerm; pendingPerm = null
            if (g.firstOrNull() == PackageManager.PERMISSION_GRANTED) r?.grant(r.resources) else r?.deny()
            return
        }
        startSvc()
    }

    /** Waze chi tinh bien / canh bao deu khi dang dan: mo Waze dan cung diem den, 5 s sau dua app Nav len lai. */
    private fun wazeCoNav() {
        val d = Core.wps.lastOrNull() ?: return
        val u = android.net.Uri.parse(String.format(java.util.Locale.US, "https://waze.com/ul?ll=%.6f,%.6f&navigate=yes", d.lat, d.lon))
        try {
            startActivity(Intent(Intent.ACTION_VIEW, u).setPackage("com.waze").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            web.postDelayed({
                startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_NEW_TASK))
            }, 5000)
        } catch (_: Exception) { js("window.toast&&toast('Không mở được Waze')") }
    }

    /** 23/12: mo Google Maps dan toi cung diem den; HUD lay the re tu thong bao GMaps, vach xanh van tu tuyen OSM cua app. */
    private fun gmCoNav() {
        val d = Core.wps.lastOrNull() ?: return
        val u = android.net.Uri.parse(String.format(java.util.Locale.US, "google.navigation:q=%.6f,%.6f&mode=d", d.lat, d.lon))
        try { startActivity(Intent(Intent.ACTION_VIEW, u).setPackage("com.google.android.apps.maps").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (_: Exception) { js("window.toast&&toast('Không mở được Google Maps')") }
    }

    private fun startSvc() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) NavService.start(this)
        if (Core.prefs.hudMac.isNotEmpty() && !Core.hud.ready) Core.hud.start(Core.prefs.hudMac)
    }

    override fun onResume() { super.onResume(); Core.fg = true; startSvc(); NavService.refresh(this) }
    override fun onPause() { Core.fg = false; NavService.refresh(this); super.onPause() }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { js("window.goBack&&goBack()") }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(rc: Int, res: Int, data: Intent?) {
        super.onActivityResult(rc, res, data)
        if (rc == 7) Core.waze.retry()
    }

    inner class Bridge {
        @JavascriptInterface fun prefs(): String = Core.prefs.all().toString()
        @JavascriptInterface fun setPref(k: String, json: String) = runOnUiThread {
            val v = try { JSONArray("[$json]").get(0) } catch (_: Exception) { json }
            Core.prefs.set(k, if (v == JSONObject.NULL) null else v)
            if (k == "srcWaze") { if (Core.prefs.srcWaze) Core.waze.start() else Core.waze.stop() }
        }
        @JavascriptInterface fun state(): String = Core.stateJson().toString()
        @JavascriptInterface fun tripLog(on: Boolean) { if (on) TripLog.start() else TripLog.stop() }
        @JavascriptInterface fun tripState(): String = TripLog.status().toString()
        @JavascriptInterface fun tripShare() = runOnUiThread {
            val f = TripLog.latest() ?: return@runOnUiThread
            val u = android.net.Uri.parse("content://com.evcarhud.nav.logs/" + f.name)
            val i = Intent(Intent.ACTION_SEND).setType("application/json").putExtra(Intent.EXTRA_STREAM, u)
                .putExtra(Intent.EXTRA_SUBJECT, "EVCarHUD Nav log " + f.name).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(i, "Gửi log chuyến đi"))
        }
        @JavascriptInterface fun gmAllow() = runOnUiThread { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        @JavascriptInterface fun gmState(): String = JSONObject().put("perm", GmapsListener.permitted(this@MainActivity))
            .put("live", GmapsListener.fresh()?.let { "${it.dist} m · ${it.street}" } ?: "").toString()
        @JavascriptInterface fun search(q: String, id: Int) = runOnUiThread {
            Core.search(q) { a, e -> cb(id, JSONObject().put("items", a ?: JSONArray()).put("err", e ?: "")) }
        }
        @JavascriptInterface fun reverse(lat: Double, lon: Double, id: Int) = runOnUiThread {
            Core.reverse(lat, lon) { s -> cb(id, JSONObject.quote(s)) }
        }
        @JavascriptInterface fun plan(wpsJson: String, mode: String, id: Int) = runOnUiThread {
            val a = JSONArray(wpsJson)
            val w = (0 until a.length()).map { val o = a.getJSONObject(it); Wp(o.getDouble("lat"), o.getDouble("lon"), o.optString("name")) }
            Core.plan(w, mode) { r, e -> cb(id, JSONObject().put("routes", r ?: JSONArray()).put("err", e ?: "")) }
        }
        @JavascriptInterface fun choose(i: Int) = runOnUiThread { Core.chosen = i }
        @JavascriptInterface fun start(sim: Boolean) = runOnUiThread {
            if (!Core.start(sim)) { js("window.toast&&toast('Chưa có tuyến')"); return@runOnUiThread }
            if (!sim && Core.prefs.gmNav) gmCoNav()                 // 23/12: dan theo Google Maps -> mo GMaps dan cung diem den
            else if (!sim && Core.prefs.srcWaze && Core.prefs.wazeCo) wazeCoNav()
        }
        @JavascriptInterface fun stop() = runOnUiThread { Core.stop() }
        @JavascriptInterface fun hudScan(id: Int) = runOnUiThread {
            Core.hud.scan { l -> cb(id, JSONArray().apply { l.forEach { put(JSONObject().put("name", it.name).put("mac", it.mac).put("rssi", it.rssi)) } }) }
        }
        @JavascriptInterface fun hudPick(mac: String, name: String) = runOnUiThread {
            Core.prefs.hudMac = mac; Core.prefs.hudName = name; Core.hud.start(mac)
        }
        @JavascriptInterface fun wazeAllow() = runOnUiThread {
            try {
                @Suppress("DEPRECATION")
                startActivityForResult(Intent(WazeModLink.ACTION_REQUEST).setPackage(WazeModLink.PKG), 7)
            } catch (_: Exception) { Core.waze.retry() }
        }
        @JavascriptInterface fun deviceScan(id: Int) { Thread { cb(id, DeviceScan.run(this@MainActivity)) }.start() }
        @JavascriptInterface fun laneDemo(view: String) = runOnUiThread { Core.laneDemo(if (view == "P") 'P' else 'T') }
        @JavascriptInterface fun hudAuto() = runOnUiThread { Core.hudAuto() }
        @JavascriptInterface fun simRate(m: Int) = Core.simRate(m)
        @JavascriptInterface fun simSpeed(d: Int) = runOnUiThread { Core.simSpeed(d) }
        @JavascriptInterface fun overlayOk(): Boolean = Settings.canDrawOverlays(this@MainActivity)
        @JavascriptInterface fun overlayPerm() = runOnUiThread {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        @JavascriptInterface fun camScan(id: Int) = runOnUiThread { Core.cam.scan { a -> cb(id, a) } }
        @JavascriptInterface fun camConnect(ssid: String, pass: String, id: Int) = runOnUiThread {
            Core.cam.connect(ssid, pass) { r ->
                if (r == "ok") { Core.prefs.set("camSsid", ssid); Core.prefs.set("camPass", pass) }
                cb(id, JSONObject.quote(r))
            }
        }
        @JavascriptInterface fun camView() = runOnUiThread { startActivity(Intent(this@MainActivity, CamTestActivity::class.java)) }
        @JavascriptInterface fun offStatus(): String = Offline.status().toString()
        @JavascriptInterface fun offRemote(id: Int) { Thread { val r = try { Offline.remote().let { JSONObject().put("ver", it.first).put("mb", it.second) } } catch (e: Exception) { JSONObject().put("err", e.message ?: "lỗi mạng") }; cb(id, r) }.start() }
        @JavascriptInterface fun offDownload() = Offline.download { e -> runOnUiThread { js("window.offDone&&offDone(${JSONObject.quote(e ?: "")})") } }
        @JavascriptInterface fun offCancel() = Offline.cancel()
        @JavascriptInterface fun offDelete() = Offline.delete()
        @JavascriptInterface fun camState(): String = Core.cam.status(Core.prefs.all().optString("camSsid")).toString()
        @JavascriptInterface fun openWifi() = runOnUiThread {
            startActivity(Intent(if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_WIFI else Settings.ACTION_WIFI_SETTINGS))
        }
        @JavascriptInterface fun beep(n: Int) = runOnUiThread { Beep.play(n) }
        @JavascriptInterface fun background() = runOnUiThread { moveTaskToBack(true) }
        @JavascriptInterface fun exit() = runOnUiThread { Core.stop(); finishAndRemoveTask() }
    }
}
