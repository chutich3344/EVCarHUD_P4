package com.evcarhud.nav

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView

/** Cai dat › Camera › Xem camera: hinh truc tiep (ve GPU nhu LANE) + khung/giay, tuoi khung, trang thai, nhat ky ket noi. */
class CamTestActivity : Activity() {
    private lateinit var gl: CamGL
    private lateinit var info: TextView
    private val h = Handler(Looper.getMainLooper())
    private var showLog = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        gl = CamGL(this)
        root.addView(gl, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        info = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 14f; setBackgroundColor(0xB0000000.toInt()); setPadding(24, 18, 24, 18)
            setOnClickListener { showLog = !showLog }
        }
        root.addView(info, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP).apply { topMargin = 90 })
        val close = Button(this).apply { text = "Đóng"; setOnClickListener { finish() } }
        root.addView(close, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = 80 })
        setContentView(root)
        CamEngine.viewer = { f -> fit(f.width, f.height); gl.push(f) }
        val ssid = Core.prefs.all().optString("camSsid")
        if (ssid.isNotEmpty()) CamEngine.start(this, CamEngine.kindOf(ssid), Core.prefs.all().optBoolean("camHd"), Core.prefs.all().optBoolean("mai70Fast"))
        h.post(tick)
    }

    private fun fit(fw: Int, fh: Int) {
        val vw = gl.width.toFloat(); val vh = gl.height.toFloat()
        if (vw <= 0 || vh <= 0) return
        val s = minOf(vw / fw, vh / fh); val w = fw * s; val hh = fh * s
        gl.dst.set((vw - w) / 2, (vh - hh) / 2, (vw + w) / 2, (vh + hh) / 2)
    }

    private val tick = object : Runnable {
        override fun run() {
            val e = CamEngine
            val age = if (e.lastFrameAt > 0) SystemClock.elapsedRealtime() - e.lastFrameAt else -1
            val ssid = Core.prefs.all().optString("camSsid")
            info.text = buildString {
                append(if (ssid.isEmpty()) "Chưa chọn camera (Cài đặt › Camera › Quét)" else "$ssid · ${if (e.kind == "70mai") "70mai" else "cam gương"}\n")
                append(e.status)
                if (e.live()) append(String.format(java.util.Locale.US, "\n%.1f khung/giây · khung mới cách %d ms · xử lý trên máy %d ms", e.fps, age, e.ageMs))
                if (CameraWifi.failure != null) append("\nKhông vào được Wi-Fi camera: sai mật khẩu hoặc ngoài tầm")
                if (showLog) append("\n— nhật ký —\n").append(e.logText().takeLast(1500)) else append("\n(chạm để xem nhật ký kết nối)")
            }
            h.postDelayed(this, 500)
        }
    }

    override fun onResume() { super.onResume(); gl.onResume() }
    override fun onPause() { gl.onPause(); super.onPause() }
    override fun onDestroy() {
        h.removeCallbacks(tick)
        CamEngine.viewer = null
        CamEngine.stop()                     // xem xong thi tha Wi-Fi cam (khong giu lam mat Android Auto)
        super.onDestroy()
    }
}
