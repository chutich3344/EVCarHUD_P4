package com.evcarhud.adas.box

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Picture
import android.graphics.Typeface
import android.net.ConnectivityManager
import android.view.View
import com.evcarhud.adas.Overlay
import com.evcarhud.adas.Prefs
import com.evcarhud.adas.SignDet
import com.evcarhud.adas.Snap
import java.net.InetAddress
import kotlin.math.roundToInt

/**
 * 24/12: Snap + ảnh xem của AdasService -> ô LANE trên EVLauncher (Android box trên xe) qua BoxLink.
 * Hình gửi đi = ảnh camera + đường dự tính, vạch làn, hộp xe (dùng lại Overlay) + khoảng cách xe trước + đèn giao thông.
 * Không gửi tốc độ (anh Kevin 24/12: LANE tập trung đo khoảng cách, tốc độ là việc của launcher).
 * Mọi hàm gọi trên luồng chính, riêng [watching] đọc được từ luồng camera.
 */
class BoxFeed(ctx: Context, private val prefs: Prefs, port: Int = BoxLink.PORT, private val log: (String) -> Unit = {}) {
    companion object {
        const val W = 960

        /** Câu ngắn cho box: việc gấp trước. Trả (câu, mức): 0 bình thường, 1 chú ý, 2 nguy hiểm. */
        fun words(sn: Snap): Pair<String, Int> {
            val fz = sn.fz
            return when {
                sn.level >= 3 -> "Phanh! Xe phía trước" to 2
                sn.level == 2 -> "Giảm tốc, xe trước gần" to 2
                sn.ldw == 'L' -> "Lệch làn bên trái" to 1
                sn.ldw == 'R' -> "Lệch làn bên phải" to 1
                sn.level == 1 -> "Giữ khoảng cách" to 1
                fz?.cutIn != null -> "Có xe chen ngang" to 1
                sn.tlSoon == 'G' -> "Đèn sắp xanh" to 0
                sn.tl == 'R' -> (sn.tlSec?.let { "Đèn đỏ $it giây" } ?: "Đèn đỏ") to 0
                sn.tl == 'Y' -> "Đèn vàng" to 0
                sn.tl == 'G' -> (sn.tlSec?.let { "Đèn xanh $it giây" } ?: "Đèn xanh") to 0
                sn.out == null -> sn.msg.ifEmpty { "Đang chờ AI" } to 0
                sn.leadM != null -> (fz?.leadCls?.takeIf { it >= 0 }?.let { SignDet.kind(if (it == 0) 3 else it).replaceFirstChar(Char::uppercase) } ?: "Xe") + " phía trước" to 0
                else -> "Đang theo dõi đường" to 0
            }
        }
    }

    private val cm = ctx.getSystemService(ConnectivityManager::class.java)
    val link = BoxLink(prefs.raw, port) { s, to -> networkOf(to)?.bindSocket(s) }
    val watching get() = link.watching
    // Nét và chữ tính theo ảnh gửi đi, không theo mật độ màn điện thoại (màn 3K sẽ ra nét quá to)
    private val ov = Overlay(ctx.createConfigurationContext(Configuration(ctx.resources.configuration).apply { densityDpi = 320 }))
        .apply { bars = false; forBox = true }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = try { Typeface.createFromAsset(ctx.assets, "fonts/BeVietnamPro-Bold.ttf") } catch (_: Exception) { Typeface.DEFAULT_BOLD }
    }
    @Volatile private var last: Snap? = null
    private var was = false

    fun start() { link.idleNote = { last?.msg?.ifEmpty { null } ?: "Camera trên LANE chưa có hình" }; link.start() }
    fun stop() = link.stop()

    fun status() = when {
        !link.on -> "đang tắt"
        link.error.isNotEmpty() -> link.error
        link.connected -> "đã nối với box"
        else -> "đang chờ box · điện thoại và box vào chung một Wi-Fi"
    }

    fun snap(sn: Snap) {
        last = sn
        if (link.connected != was) { was = !was; log(if (was) "BOX da noi" else "BOX ngat") }
        // Mất hình: không đẩy số nữa, BoxLink tự báo "đang dừng" thay vì giữ số cũ
        if (!sn.camLive || !link.connected) return
        val (say, level) = words(sn)
        link.push(BoxLink.State(sn.leadM?.takeIf { it.isFinite() } ?: Float.NaN, say, level, sn.out != null, sn.limCam ?: 0))
    }

    fun preview(bm: Bitmap) {
        val sn = last ?: return
        if (!sn.camLive || !link.wants()) return
        val c = sn.cam
        val h = if (c != null && c.w > 0) (W * c.h / c.w.toFloat()).roundToInt().coerceIn(W / 4, W) else W * bm.height / bm.width
        if (ov.width != W || ov.height != h) {
            ov.measure(View.MeasureSpec.makeMeasureSpec(W, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            ov.layout(0, 0, W, h)
        }
        ov.overHood = prefs.overHood
        ov.snap = sn
        val p = Picture()
        val cv = p.beginRecording(W, h)
        ov.draw(cv)
        marks(cv, sn, h)
        p.endRecording()
        link.picture(bm, W, h, p)
    }

    // Đặt ở giữa: ô hẹp trên box cắt bớt hai bên ảnh
    private fun marks(cv: Canvas, sn: Snap, h: Int) {
        val lead = sn.leadM?.takeIf { it.isFinite() }
        if (lead != null && sn.level < 3) {
            val bg = if (sn.level >= 2) Color.rgb(195, 18, 27) else if (sn.level == 1) Color.rgb(255, 193, 7) else Color.argb(215, 21, 26, 28)
            chip(cv, "${lead.roundToInt()} m", 78f, W / 2f, h - 66f, bg, if (sn.level == 1) Color.rgb(28, 20, 0) else Color.WHITE)
        }
        val tl = when (sn.tl) { 'R' -> Color.rgb(255, 65, 72); 'Y' -> Color.rgb(255, 204, 63); 'G' -> Color.rgb(56, 233, 128); else -> return }
        val sec = sn.tlSec?.toString() ?: sn.tlEst?.let { "~$it" }
        fill.color = Color.argb(215, 21, 26, 28)
        val w = if (sec == null) 84f else { txt.textSize = 52f; 84f + txt.measureText(sec) + 20f }
        val x = W / 2f - w / 2
        cv.drawRoundRect(x, 16f, x + w, 92f, 38f, 38f, fill)
        fill.color = tl
        cv.drawCircle(x + 42f, 54f, 24f, fill)
        if (sec != null) { txt.color = Color.WHITE; cv.drawText(sec, x + 76f + txt.measureText(sec) / 2, 73f, txt) }
    }

    private fun chip(cv: Canvas, t: String, size: Float, cx: Float, cy: Float, bg: Int, fg: Int) {
        txt.textSize = size
        val hw = txt.measureText(t) / 2 + size * .35f; val hh = size * .62f
        fill.color = bg
        cv.drawRoundRect(cx - hw, cy - hh, cx + hw, cy + hh, size * .28f, size * .28f, fill)
        txt.color = fg
        cv.drawText(t, cx, cy + size * .36f, txt)
    }

    /** Mạng của điện thoại có cùng dải địa chỉ với box. Không thấy (điện thoại đang phát hotspot) thì để hệ thống tự chọn đường. */
    @Suppress("DEPRECATION")
    private fun networkOf(to: InetAddress) = cm?.allNetworks?.firstOrNull { n ->
        cm.getLinkProperties(n)?.linkAddresses?.any { sameNet(it.address.address, to.address, it.prefixLength) } == true
    }
}

internal fun sameNet(a: ByteArray, b: ByteArray, bits: Int): Boolean {
    if (a.size != b.size || bits !in 1..a.size * 8) return false
    for (i in 0 until bits) if ((a[i / 8].toInt() xor b[i / 8].toInt()) shr (7 - i % 8) and 1 != 0) return false
    return true
}
