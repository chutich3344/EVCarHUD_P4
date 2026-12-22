package com.evcarhud.nav

import android.content.Context
import android.os.SystemClock
import android.util.Log

/**
 * Camera hanh trinh cho app Nav: dung NGUYEN bo nhan hinh cua LANE (ban 0.1.228 anh da test):
 * MirrorCam (ffmpeg, 70mai dang ky 1 lan + lam tuoi phien 3 s, vot khung moi nhat; cam guong Sinjet),
 * Mai70Cam (giai ma nhanh 70mai, tuy chon), CameraWifi (luu Wi-Fi cam, noi kieu LANE).
 * Chi chay khi can (xem thu camera / sau nay man lan) de khoi giu Wi-Fi cam lam mat Android Auto.
 */
object CamEngine {
    @Volatile var src: FrameSource? = null; private set
    @Volatile var kind = ""; private set
    @Volatile var status = "Chưa mở camera"; private set
    @Volatile var lastFrameAt = 0L; private set
    @Volatile var fps = 0.0; private set
    @Volatile var w = 0; private set
    @Volatile var h = 0; private set
    /** Tre tu luc nhan khung toi luc ve (ms) - chi tren may; tre that cua cam do bang nut "Do do tre" ben LANE. */
    @Volatile var ageMs = 0L; private set
    @Volatile var viewer: ((YuvFrame) -> Unit)? = null
    private var n = 0; private var t0 = 0L
    private val logs = ArrayDeque<String>()

    fun kindOf(ssid: String) = if (ssid.startsWith("70mai", true) || ssid.startsWith("71mai", true)) "70mai" else "mirror"

    @Synchronized fun start(ctx: Context, k: String, hd: Boolean = false, fast: Boolean = false) {
        if (src != null && kind == k && src!!.isOpen) return
        stop()
        kind = k; status = "Đang nối camera…"; n = 0; t0 = SystemClock.elapsedRealtime(); lastFrameAt = 0
        CameraWifi.failure = null
        val app = ctx.applicationContext
        val onFrame: (YuvFrame) -> Unit = { f ->
            val now = SystemClock.elapsedRealtime()
            lastFrameAt = now; w = f.width; h = f.height; n++
            ageMs = (now - f.timestamp / 1_000_000L).coerceIn(0, 9999)
            if (now - t0 >= 2000) { fps = n * 1000.0 / (now - t0); n = 0; t0 = now }
            status = "Đang lên hình ${f.width}x${f.height}"
            CameraWifi.markOk(app, k)
            viewer?.invoke(f)
        }
        val onErr: (String) -> Unit = { e -> if (SystemClock.elapsedRealtime() - lastFrameAt > 3000) status = e }
        val log: (String) -> Unit = { s -> Log.i("CAM", s); synchronized(logs) { logs.addLast(s); while (logs.size > 40) logs.removeFirst() } }
        val s: FrameSource = if (k == "70mai" && fast) Mai70Cam(app, onFrame, onErr, {}, log, hd)
            else MirrorCam(app, onFrame, onErr, {}, log, k, hd)
        src = s
        s.open()
    }

    @Synchronized fun stop() {
        src?.let { try { it.release() } catch (_: Exception) {} }
        src = null; fps = 0.0
        if (status.startsWith("Đang")) status = "Đã tắt camera"
    }

    fun live() = src != null && SystemClock.elapsedRealtime() - lastFrameAt < 2500
    fun logText(): String = synchronized(logs) { logs.joinToString("\n") }
}
