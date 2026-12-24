package com.evcarhud.nav

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject

/**
 * Noi Wi-Fi camera hanh trinh: quet song -> loc mang camera (70mai, mirror_wifi, DDPAI, VIOFIC...) -> cham la noi
 * bang mat khau mac dinh 12345678; sai / khong noi duoc thi giao dien hoi mat khau hoac quet ma QR Wi-Fi.
 * Dung WifiNetworkSpecifier (Android 10+): may hien hop "Ket noi thiet bi", khong doi Wi-Fi he thong, 4G van chay
 * (ban do + Waze khong mat mang). Chi giu 1 mang camera mot luc.
 */
@SuppressLint("MissingPermission")
class CamWifi(private val ctx: Context) {
    companion object {
        const val DEFAULT_PASS = "12345678"
        private val CAM = Regex("(?i)^(70mai|mirror_wifi|ddpai|viofo|vietmap|carcam|dashcam|dvr|hikvision|xiaomi|mi_dashcam|blackvue|thinkware|71mai|sinjet|kc|wificam|cam)")
    }

    private val main = Handler(Looper.getMainLooper())
    private val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    private val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private var cb: ConnectivityManager.NetworkCallback? = null
    @Volatile var net: Network? = null; private set
    @Volatile var ssid = ""; private set
    @Volatile var state = "Chưa nối camera"; private set

    /** Quet Wi-Fi ~6 giay. Tra ve [{ssid, rssi, lock, cam}], mang camera len dau. */
    fun scan(done: (JSONArray) -> Unit) {
        var fired = false
        val rx = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { if (!fired) { fired = true; finish(this, done) } }
        }
        if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(rx, IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION), Context.RECEIVER_EXPORTED)
        else ctx.registerReceiver(rx, IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION))
        @Suppress("DEPRECATION") val ok = try { wm.startScan() } catch (_: Exception) { false }
        // may han che quet (4 lan / 2 phut): dung ket qua cu
        main.postDelayed({ if (!fired) { fired = true; finish(rx, done) } }, if (ok) 7000L else 300L)
    }

    private fun finish(rx: BroadcastReceiver, done: (JSONArray) -> Unit) {
        try { ctx.unregisterReceiver(rx) } catch (_: Exception) {}
        val seen = HashMap<String, JSONObject>()
        val list = try { wm.scanResults } catch (_: Exception) { emptyList() }
        for (r in list) {
            @Suppress("DEPRECATION") val s = (if (Build.VERSION.SDK_INT >= 33) r.wifiSsid?.toString()?.trim('"') else r.SSID) ?: continue
            if (s.isBlank() || s == "<unknown ssid>") continue
            val lock = r.capabilities.contains("WPA") || r.capabilities.contains("WEP") || r.capabilities.contains("SAE")
            val o = JSONObject().put("ssid", s).put("rssi", r.level).put("lock", lock).put("cam", CAM.containsMatchIn(s))
            val old = seen[s]
            if (old == null || old.optInt("rssi") < r.level) seen[s] = o
        }
        val out = JSONArray()
        seen.values.sortedWith(compareByDescending<JSONObject> { it.optBoolean("cam") }.thenByDescending { it.optInt("rssi") }).forEach { out.put(it) }
        done(out)
    }

    /**
     * Noi camera kieu LANE (0.1.228 da test): luu Wi-Fi cam (CameraWifi), mo bo nhan hinh (MirrorCam) - no tu xin mang
     * Wi-Fi cam, dang ky 70mai / vao che do ghi cam guong roi mo RTSP. result: "ok" khi co khung hinh dau, "wrong" khi
     * khong vao duoc Wi-Fi (sai mat khau / ngoai tam / tu choi), "timeout" khi 35 s chua len hinh.
     */
    fun connect(s: String, pass: String, result: (String) -> Unit) {
        if (Build.VERSION.SDK_INT < 29) { result("old"); return }
        val k = CamEngine.kindOf(s)
        ssid = s; state = "Đang nối $s…"
        CameraWifi.select(k, s, pass)
        CamEngine.stop()
        CamEngine.start(ctx, k)
        val t0 = android.os.SystemClock.elapsedRealtime()
        val poll = object : Runnable {
            override fun run() {
                val dt = android.os.SystemClock.elapsedRealtime() - t0
                when {
                    CamEngine.live() -> { state = "Đã nối $s"; net = null; result("ok"); main.postDelayed({ if (CamEngine.viewer == null) CamEngine.stop() }, 3000) }
                    CameraWifi.failure == k -> { state = "Không nối được $s"; CamEngine.stop(); result("wrong") }
                    dt > 35000 -> { state = "Chưa lên hình $s"; CamEngine.stop(); result("timeout") }
                    else -> main.postDelayed(this, 500)
                }
            }
        }
        main.postDelayed(poll, 800)
    }

    /**
     * May co noi duoc Wi-Fi camera SONG SONG voi Wi-Fi dang dung (vd. Android Auto khong day dang chiem Wi-Fi xe)?
     * Android 12+: "STA concurrency cho ket noi noi bo" - chip Wi-Fi chay 2 ket noi cung luc. Khong co thi noi camera
     * se cat Android Auto.
     */
    fun dual(): Boolean = Build.VERSION.SDK_INT >= 31 && try { wm.isStaConcurrencyForLocalOnlyConnectionsSupported } catch (_: Exception) { false }

    /** Ten Wi-Fi he thong dang noi (can quyen vi tri), "" neu khong ro. */
    fun systemSsid(): String = try {
        @Suppress("DEPRECATION") val i = wm.connectionInfo
        @Suppress("DEPRECATION") (i?.ssid ?: "").trim('"').let { if (it == "<unknown ssid>") "" else it }
    } catch (_: Exception) { "" }

    /** Trang thai that: mang camera app dang giu, hoac Wi-Fi he thong dang la camera da luu / co ten camera. */
    fun status(saved: String): JSONObject {
        val sys = systemSsid()
        val linked = CamEngine.live() || (CameraWifi.everOk(ctx, CamEngine.kindOf(saved)) && saved.isNotEmpty())
        val cur = when {
            linked -> ssid
            sys.isNotEmpty() && (sys == saved || CAM.containsMatchIn(sys)) -> sys
            else -> ""
        }
        return JSONObject().put("ok", cur.isNotEmpty()).put("ssid", cur).put("dual", dual()).put("sys", sys)
            .put("live", CamEngine.live())
            .put("text", if (CamEngine.live()) "Đang lên hình · $cur" else if (state.startsWith("Đang")) state else if (cur.isNotEmpty()) "Đã lưu $cur · tự nối khi cần" else "Chưa nối camera")
    }

    fun release() {
        cb?.let { try { cm.unregisterNetworkCallback(it) } catch (_: Exception) {} }
        cb = null; net = null
    }
}
