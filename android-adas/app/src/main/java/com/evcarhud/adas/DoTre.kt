package com.evcarhud.adas

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * 11/12/2026 (Kevin: "tan dung toi da request xu ly vu 70MAI"): DO TRE CAM THAT, KHONG CAN QUAY CLIP.
 *
 * Man dien thoai nhay DEN <-> TRANG; nguoi dung ap man DT truoc ong kinh cam (xe do). App do tu luc
 * doi mau man toi luc khung cam (vao AdasService.onFrame) doi do sang = tre tu ong kinh toi app
 * (cam ma hoa + Wi-Fi + nhan/giai ma + hang cho), chua tinh ve len man (~1 khung man hinh).
 *
 * 70mai: do lan luot nhieu cau hinh nhan (MirrorCam.testVariant70) de biet tre nam o cam hay o app:
 * tat ca cau hinh deu ~1,5 s -> tre o phia cam; mot cau hinh thap han -> dua no thanh mac dinh.
 * Ket qua ghi log "DOTRE ..." (CloudLog) de doc tu xa.
 */
class DoTre(private val act: Activity, private val svc: AdasService, private val camSrc: String) {
    private class Flip(val at: Long, val white: Boolean) {
        val before = ArrayList<Float>()            // do sang 400 ms truoc luc doi
        val after = ArrayList<Pair<Long, Float>>()  // (thoi diem, do sang) sau luc doi
    }
    private class Res(val name: String) { val ms = ArrayList<Long>(); var note = "" }

    private val main = Handler(Looper.getMainLooper())
    private val lock = Any()
    private val recent = ArrayDeque<Pair<Long, Float>>()
    private var cur: Flip? = null
    private val flips = ArrayList<Flip>()
    @Volatile private var lastFrame = 0L
    @Volatile private var running = false
    private lateinit var dlg: Dialog
    private lateinit var root: FrameLayout
    private lateinit var msg: TextView
    private lateinit var btn: Button
    private val results = ArrayList<Res>()

    // Cau hinh thu cho 70mai: 0 = mac dinh hien tai. Cam khac chi do cau hinh dang dung.
    private val variants: List<Pair<Int, String>> =
        if (camSrc == "70mai") listOf(0 to "Hiện tại (UDP)", 1 to "UDP không đệm", 2 to "TCP", 3 to "Luồng phụ /11")
        else listOf(0 to "Hiện tại")

    fun show() {
        val d = act.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        root = FrameLayout(act).apply { setBackgroundColor(Color.BLACK) }
        val col = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(24), dp(24), dp(24), dp(24))
        }
        msg = TextView(act).apply {
            textSize = 17f; setTextColor(0xffd8e0ea.toInt()); gravity = Gravity.CENTER
            text = "ĐO ĐỘ TRỄ CAMERA (xe đỗ)\n\n" +
                "1. Để app nhận hình cam như bình thường.\n" +
                "2. Bấm Bắt đầu, rồi úp màn điện thoại sát trước ống kính cam (cách 3–10 cm).\n" +
                "3. Giữ yên khoảng ${if (variants.size > 1) "2 phút" else "30 giây"}. Màn sẽ nháy đen/trắng.\n\n" +
                "Không cần cam thấy rõ, chỉ cần thấy sáng/tối."
        }
        btn = Button(act).apply { text = "Bắt đầu"; textSize = 18f; setOnClickListener { if (running) stop("Đã dừng") else start() } }
        val close = Button(act).apply { text = "Đóng"; textSize = 16f; setOnClickListener { dlg.dismiss() } }
        col.addView(msg, LinearLayout.LayoutParams(-1, -2))
        col.addView(btn, LinearLayout.LayoutParams(dp(220), dp(56)).apply { topMargin = dp(18) })
        col.addView(close, LinearLayout.LayoutParams(dp(220), dp(50)).apply { topMargin = dp(8) })
        root.addView(col, FrameLayout.LayoutParams(-1, -1))
        dlg = Dialog(act, android.R.style.Theme_Black_NoTitleBar_Fullscreen).apply {
            setContentView(root, ViewGroup.LayoutParams(-1, -1))
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            window?.attributes = window?.attributes?.also { it.screenBrightness = 1f }
            setOnDismissListener { stop(null) }
        }
        dlg.show()
    }

    /** Goi tu AdasService.onFrame (luong cam). Chi lay do sang vung giua, lay mau thua -> rat nhe. */
    private val tap: (YuvFrame, Long) -> Unit = { im, now ->
        val y = centerMean(im)
        lastFrame = now
        synchronized(lock) {
            recent.addLast(now to y)
            while (recent.size > 1 && now - recent.first().first > 600) recent.removeFirst()
            cur?.after?.add(now to y)
        }
    }

    private fun centerMean(im: YuvFrame): Float {
        val p = im.planes[0]; val b = p.buffer; val rs = p.rowStride; val ps = p.pixelStride
        val w = im.width; val h = im.height
        var s = 0L; var n = 0
        var yy = h / 4
        while (yy < h * 3 / 4) {
            var xx = w / 4
            while (xx < w * 3 / 4) {
                val i = yy * rs + xx * ps
                if (i < b.limit()) { s += (b.get(i).toInt() and 0xff); n++ }
                xx += 16
            }
            yy += 16
        }
        return if (n > 0) s.toFloat() / n else 0f
    }

    private fun start() {
        running = true; btn.text = "Dừng"; results.clear()
        svc.frameTap = tap
        Thread { try { runAll() } catch (e: Throwable) { ui { stop("Lỗi: ${e.message}") } } }.apply { isDaemon = true; start() }
    }

    private fun stop(why: String?) {
        if (!running && why != null) { msg.text = why; return }
        running = false
        svc.frameTap = null
        if (MirrorCam.testVariant70 != 0) { MirrorCam.testVariant70 = 0; main.post { svc.restartCam() } }
        main.post { if (::root.isInitialized) root.setBackgroundColor(Color.BLACK) }
        if (why != null && ::msg.isInitialized) ui { msg.text = why; btn.text = "Bắt đầu" }
    }

    private fun ui(f: () -> Unit) = main.post { try { f() } catch (_: Exception) {} }
    private fun sleep(ms: Long) { try { Thread.sleep(ms) } catch (_: InterruptedException) {} }

    private fun runAll() {
        for ((v, name) in variants) {
            if (!running) return
            val r = Res(name); results.add(r)
            if (v != MirrorCam.testVariant70) {
                MirrorCam.testVariant70 = v
                ui { msg.text = "Đang mở cam cấu hình: $name…"; root.setBackgroundColor(Color.BLACK) }
                main.post { svc.restartCam() }
                sleep(1500)
            }
            // cho co hinh (toi da 15 s) roi cho on dinh 3 s
            val t0 = SystemClock.elapsedRealtime()
            while (running && SystemClock.elapsedRealtime() - lastFrame > 500 && SystemClock.elapsedRealtime() - t0 < 15_000) sleep(100)
            if (SystemClock.elapsedRealtime() - lastFrame > 500) { r.note = "không có hình"; log(r); continue }
            sleep(3000)
            measure(r, if (variants.size > 1) 8 else 12)
            log(r)
            // cau hinh dang dung (0): luu tre do duoc -> AdasService bu so giay dem lui den giao thong
            if (v == 0 && r.ms.size >= 4) { val sm = r.ms.sorted(); act.getSharedPreferences("camlat", Activity.MODE_PRIVATE).edit().putLong(camSrc, sm[sm.size / 2]).apply() }
        }
        val txt = buildString {
            append("KẾT QUẢ ĐỘ TRỄ CAM ($camSrc)\n\n")
            for (r in results) append(r.name).append(": ").append(summary(r)).append('\n')
            append("\nĐã ghi vào log. Màn hiện trên điện thoại cộng thêm ~0,05–0,1 s.")
        }
        running = false
        svc.frameTap = null
        if (MirrorCam.testVariant70 != 0) { MirrorCam.testVariant70 = 0; main.post { svc.restartCam() } }
        ui { root.setBackgroundColor(Color.BLACK); msg.text = txt; btn.text = "Đo lại" }
    }

    private fun measure(r: Res, count: Int) {
        var white = false
        val rnd = java.util.Random()
        for (k in 0 until count) {
            if (!running) return
            white = !white
            val f = Flip(0, white)
            val wcol = white
            // doi mau tren luong giao dien, lay moc thoi gian SAU khi ve xong khung (post sau invalidate)
            val atBox = LongArray(1)
            val done = Object()
            synchronized(lock) { f.before.addAll(recent.map { it.second }) }
            main.post {
                root.setBackgroundColor(if (wcol) Color.WHITE else Color.BLACK)
                msg.text = if (k == 0) "Giữ yên… (${r.name})" else ""
                root.postOnAnimation {
                    synchronized(done) { atBox[0] = SystemClock.elapsedRealtime(); done.notifyAll() }
                }
            }
            synchronized(done) { if (atBox[0] == 0L) try { done.wait(1000) } catch (_: InterruptedException) {} }
            val fl = Flip(if (atBox[0] > 0) atBox[0] else SystemClock.elapsedRealtime(), white)
            fl.before.addAll(f.before)
            synchronized(lock) { cur = fl }
            sleep(3000L + rnd.nextInt(600))
            synchronized(lock) { cur = null }
            flips.add(fl)
            val ms = latencyOf(fl)
            if (ms != null) r.ms.add(ms)
            ui { msg.text = "${r.name}: ${if (ms != null) "%.2f s".format(ms / 1000f) else "—"}" }
        }
    }

    /** Tre = luc khung dau tien vuot NUA DUONG giua muc truoc va muc sau doi mau. */
    private fun latencyOf(f: Flip): Long? {
        if (f.before.isEmpty() || f.after.size < 6) return null
        val b0 = f.before.sorted()[f.before.size / 2]
        val tail = f.after.filter { it.first >= f.after.last().first - 500 }.map { it.second }.sorted()
        val b1 = tail[tail.size / 2]
        if (kotlin.math.abs(b1 - b0) < 12f) return null            // cam khong thay man nhay
        if ((b1 > b0) != f.white) return null                      // doi nguoc chieu -> nhieu, bo
        val mid = (b0 + b1) / 2f
        val hit = f.after.firstOrNull { if (f.white) it.second >= mid else it.second <= mid } ?: return null
        return hit.first - f.at
    }

    private fun summary(r: Res): String {
        if (r.ms.isEmpty()) return if (r.note.isNotEmpty()) r.note else "không đo được (cam không thấy màn nháy?)"
        val s = r.ms.sorted()
        return "%.2f s (thấp %.2f – cao %.2f, %d lần)".format(s[s.size / 2] / 1000f, s.first() / 1000f, s.last() / 1000f, s.size)
    }

    private fun log(r: Res) {
        val s = r.ms.sorted()
        svc.logLine("DOTRE cam=$camSrc cfg=${r.name} " + (if (s.isEmpty()) "loi=${r.note.ifEmpty { "khong thay nhay" }}"
            else "med=${s[s.size / 2]}ms min=${s.first()} max=${s.last()} n=${s.size} all=${r.ms.joinToString(",")}"))
    }
}
