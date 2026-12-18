package com.evcarhud.adas.car

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.evcarhud.adas.MainActivity
import com.evcarhud.adas.Prefs

/**
 * 05/12 Kevin: chon "Dung man hinh xe" -> dien thoai thanh REMOTE: bo cuc 6/4 · 4/6 · 1 man, noi dung tung o
 * (Camera / Ban do / YouTube), nguon dan duong, link YouTube. Man xe (CarSurface) nghe SharedPreferences doi la cap nhat ngay.
 */
class RemoteActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var body: LinearLayout
    private val green = Color.rgb(56, 233, 128)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        prefs = Prefs(this)
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(20), dp(20), dp(28)) }
        setContentView(ScrollView(this).apply { setBackgroundColor(Color.rgb(11, 14, 19)); addView(body) })
        build()
    }

    private fun build() {
        body.removeAllViews()
        title("Đang dùng màn hình xe", 24f)
        note("Điện thoại là remote. Chỉnh xong có thể tắt màn hình, LANE vẫn chạy trên xe.\nLần đầu: chạm biểu tượng LANE trong Android Auto trên màn xe.")
        val mode = CarLayout.mode(prefs)
        section("Bố cục màn xe")
        seg(listOf("64" to "6/4", "46" to "4/6", "1" to "1 màn"), mode) {
            CarLayout.set(prefs, CarLayout.K_MODE, it)
            // 06/12 Kevin: 2 o khong duoc trung noi dung; tu 1 man chuyen sang chia ma 2 o trung -> doi o phai + bao
            if (it != "1" && CarLayout.slotB(prefs) == CarLayout.slotA(prefs)) {
                val nb = if (CarLayout.slotA(prefs) == "map") "cam" else "map"
                CarLayout.set(prefs, CarLayout.K_B, nb)
                Toast.makeText(this, "Ô phải đã đổi sang ${kindName(nb)} (2 ô không được trùng nội dung)", Toast.LENGTH_LONG).show()
            }
            build()
        }
        val kinds = listOf("cam" to "Camera", "map" to "Bản đồ", "yt" to "YouTube")
        section(if (mode == "1") "Nội dung" else "Ô trái (${if (mode == "46") "40%" else "60%"})")
        seg(kinds, CarLayout.slotA(prefs), if (mode == "1") null else CarLayout.slotB(prefs)) { if (mode == "1" || okPick(it, CarLayout.slotB(prefs), "phải")) { CarLayout.set(prefs, CarLayout.K_A, it); build() } }
        if (mode != "1") {
            section("Ô phải (${if (mode == "46") "60%" else "40%"})")
            seg(kinds, CarLayout.slotB(prefs), CarLayout.slotA(prefs)) { if (okPick(it, CarLayout.slotA(prefs), "trái")) { CarLayout.set(prefs, CarLayout.K_B, it); build() } }
        }
        if (mode == "1" && CarLayout.slotA(prefs) == "yt") {
            // 06/12 Kevin chot: 1 man YouTube -> bong bong ADAS trong suot (mac dinh bat)
            section("Bong bóng ADAS trên YouTube")
            seg(listOf("1" to "Bật", "0" to "Tắt"), if (CarLayout.bubble(prefs)) "1" else "0") {
                prefs.raw.edit().putBoolean(CarLayout.K_BUBBLE, it == "1").apply(); build()
            }
        }
        section("Nguồn dẫn đường (ô Bản đồ)")
        seg(listOf("auto" to "Tự động", "lane" to "LANE", "waze" to "Waze", "gmaps" to "Google Maps"), prefs.navSrc) {
            prefs.navSrc = it
            if (it == "gmaps" || it == "auto") gmapsAccess()
            build()
        }
        section("YouTube")
        val ed = EditText(this).apply {
            hint = "Tìm trên YouTube (gõ ở đây, màn xe không có bàn phím)"; setTextColor(Color.WHITE); setHintTextColor(Color.GRAY); textSize = 17f
            background = box(Color.rgb(28, 33, 42), Color.rgb(60, 66, 80)); setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        body.addView(ed, lp(top = 6))
        body.addView(button("Tìm / mở trên màn xe") {
            val t = ed.text.toString().trim()
            if (t.isEmpty()) return@button
            val url = if (t.startsWith("http")) t else "https://m.youtube.com/results?search_query=" + Uri.encode(t)
            CarLayout.set(prefs, CarLayout.K_YT, url)
            if (CarLayout.slotA(prefs) != "yt" && (CarLayout.mode(prefs) == "1" || CarLayout.slotB(prefs) != "yt"))
                CarLayout.set(prefs, if (CarLayout.mode(prefs) == "1") CarLayout.K_A else CarLayout.K_B, "yt")
            Toast.makeText(this, "Đã gửi lên màn xe", Toast.LENGTH_SHORT).show(); build()
        }, lp(top = 8))
        // 06/12: YouTube tren man xe treo / lac trang -> dieu khien tu remote
        // 06/12 Kevin: khong tua duoc tren khung phat -> hang nut tua/phat
        for (row in listOf(
            listOf("rew" to "⏪ 10 giây", "play" to "⏯ Phát/Dừng", "fwd" to "10 giây ⏩"),
            listOf("back" to "◀ Quay lại", "reload" to "⟳ Tải lại", "home" to "Trang chủ"))) {
            val nav = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for ((cmd, label) in row) {
                nav.addView(button(label) { CarLayout.set(prefs, CarLayout.K_YTCMD, cmd + "|" + System.currentTimeMillis()) },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) })
            }
            body.addView(nav, lp(top = 8))
        }
        section("Khác")
        body.addView(button("Cài đặt LANE") { startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)) }, lp(top = 6))
        body.addView(button("Dùng trên điện thoại") {
            prefs.raw.edit().putString(K_USE, "phone").apply()
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)); finish()
        }, lp(top = 8))
    }

    private fun kindName(k: String) = when (k) { "map" -> "Bản đồ"; "yt" -> "YouTube"; else -> "Camera" }

    /** 06/12 Kevin: 6/4, 4/6 khong cho 2 o cung noi dung (vd 2 Camera) -> bao chon lai, khong luu. */
    private fun okPick(k: String, other: String, otherSide: String): Boolean {
        if (k != other) return true
        android.app.AlertDialog.Builder(this).setTitle("Chọn lại nội dung")
            .setMessage("Ô $otherSide đang là ${kindName(k)}. Hai ô không thể cùng hiện ${kindName(k)}, anh chọn nội dung khác cho ô này (hoặc đổi ô $otherSide trước).")
            .setPositiveButton("OK", null).show()
        return false
    }

    private fun gmapsAccess() {
        val ok = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")?.contains(packageName) == true
        if (ok) return
        Toast.makeText(this, "Bật \"EVCarHUD LANE · dẫn đường Google Maps\"", Toast.LENGTH_LONG).show()
        try { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) } catch (_: Exception) {}
    }

    /** off = lua chon dang dung o o kia (06/12 Kevin): ve mo, cham khong chon duoc. */
    private fun seg(opts: List<Pair<String, String>>, cur: String, off: String? = null, pick: (String) -> Unit) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((k, label) in opts) {
            val on = k == cur
            row.addView(TextView(this).apply {
                text = label; textSize = 16f; gravity = Gravity.CENTER; setPadding(dp(6), dp(12), dp(6), dp(12))
                setTextColor(if (on) Color.BLACK else Color.WHITE)
                background = box(if (on) green else Color.rgb(28, 33, 42), if (on) green else Color.rgb(60, 66, 80))
                if (k == off && !on) {
                    alpha = 0.3f
                    setOnClickListener { Toast.makeText(this@RemoteActivity, "Ô kia đang hiện $label", Toast.LENGTH_SHORT).show() }
                } else setOnClickListener { pick(k) }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) })
        }
        body.addView(row, lp(top = 6))
    }

    private fun title(t: String, size: Float) = body.addView(TextView(this).apply { text = t; textSize = size; setTextColor(Color.WHITE); paint.isFakeBoldText = true })
    private fun note(t: String) = body.addView(TextView(this).apply { text = t; textSize = 14f; setTextColor(Color.rgb(170, 176, 190)) }, lp(top = 6))
    private fun section(t: String) = body.addView(TextView(this).apply { text = t; textSize = 15f; setTextColor(green); paint.isFakeBoldText = true }, lp(top = 20))
    private fun button(t: String, f: () -> Unit) = Button(this).apply {
        text = t; isAllCaps = false; textSize = 16f; setTextColor(Color.WHITE)
        background = box(Color.rgb(28, 33, 42), Color.rgb(60, 66, 80)); setOnClickListener { f() }
    }
    private fun box(fill: Int, stroke: Int) = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(fill); setStroke(dp(1), stroke) }
    private fun lp(top: Int) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(top) }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object {
        /** "car" / "phone": lua chon lan cam xe gan nhat (popup hoi lai moi lan noi Android Auto). */
        const val K_USE = "carUse"

        /** Popup khi dien thoai vua noi Android Auto: Su dung tren dien thoai / Dung man hinh xe. */
        /** Da hoi trong lan noi xe nay (chung ca app). */
        @Volatile var asked = false
        private var dlg: android.app.AlertDialog? = null

        fun ask(a: Activity) {
            if (a.isFinishing) return
            if (dlg?.isShowing == true) return
            dlg = android.app.AlertDialog.Builder(a)
                .setTitle("Đã nối Android Auto")
                .setMessage("Dùng LANE ở đâu?")
                .setPositiveButton("Dùng màn hình xe") { _, _ ->
                    Prefs(a).raw.edit().putString(K_USE, "car").apply()
                    a.startActivity(Intent(a, RemoteActivity::class.java))
                }
                .setNegativeButton("Sử dụng trên điện thoại") { _, _ -> Prefs(a).raw.edit().putString(K_USE, "phone").apply() }
                .setOnDismissListener { dlg = null }
                .show()
        }
    }
}
