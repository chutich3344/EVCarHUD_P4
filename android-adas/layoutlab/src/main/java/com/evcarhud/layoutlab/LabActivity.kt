package com.evcarhud.layoutlab

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Layout Lab V1 (#43): CHỈ BỐ CỤC. Mọi app/dữ liệu là GIẢ LẬP.
 * Không nhúng app thật, không AI/camera/SDK bản đồ, không mạng.
 */
class LabActivity : Activity() {
    private val ctl = LabController()
    private val feed = MockFeed()
    private lateinit var lab: LabView
    private lateinit var status: TextView
    private lateinit var parkBtn: Button
    private lateinit var hostBtn: Button
    private lateinit var splitBtn: Button
    private val ui = Handler(Looper.getMainLooper())
    private var speedSim = false
    private var simSpeed = 0f
    private val hostSteps = floatArrayOf(1f, 0.78f, 0.6f)
    private var hostIdx = 0

    private val dp get() = resources.displayMetrics.density
    private val prefs get() = getSharedPreferences("layoutlab", MODE_PRIVATE)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        ctl.state = LabCodec.decode(prefs.getString("state", null))

        lab = LabView(this, ctl, feed,
            onChanged = { save() },
            onLocked = { say("Chỉ chỉnh bố cục khi ĐỖ XE") },
            onPickApp = { left -> pickApp(left) },
            onCloseSecondary = { run(LabAction.CloseSecondary) },
        )

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xff0b0e13.toInt())
        }
        // Thanh điều khiển (cuộn ngang, nút cao ≥ 40dp cho ngón tay)
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(px(6), px(4), px(6), px(4)) }
        parkBtn = chip("") { togglePark() }
        bar.addView(parkBtn)
        for (i in 0..2) bar.addView(chip("Bố cục ${i + 1}") { run(LabAction.ApplyPreset(i)) }.also {
            it.setOnLongClickListener { if (guard()) { ctl.savePreset(i); save(); say("Đã lưu vào bố cục ${i + 1}") }; true }
        })
        splitBtn = chip("") { if (guard()) run(if (ctl.state.layout.secondaryOpen) LabAction.CloseSecondary else LabAction.OpenSecondary(null)) }
        bar.addView(splitBtn)
        bar.addView(chip("Đổi ô") { if (guard()) run(LabAction.Swap) })
        bar.addView(chip("Widget") { if (guard()) pickWidgets() })
        bar.addView(chip("Sự kiện GL") { simMenu() })
        hostBtn = chip("") { hostIdx = (hostIdx + 1) % hostSteps.size; lab.hostWidthFrac = hostSteps[hostIdx]; refresh() }
        bar.addView(hostBtn)
        bar.addView(chip("Đặt lại") { if (guard()) confirmReset() })
        root.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(bar) },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        root.addView(lab, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        // Ô lệnh thoại gõ tay
        val cmdRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(px(6), px(4), px(6), px(4))
        }
        val input = EditText(this).apply {
            hint = "Lệnh thoại (gõ thử): tắt đèn đỏ · thêm Waze · tỉ lệ 60 40"
            setHintTextColor(0xff6b7685.toInt()); setTextColor(0xffeff5ff.toInt())
            textSize = 14f; isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            background = pill(0xff161d26.toInt()); setPadding(px(12), px(6), px(12), px(6))
        }
        val send = { val t = input.text.toString(); if (t.isNotBlank()) { say(ctl.command(t)); afterChange(); input.setText("") } }
        input.setOnEditorActionListener { _, id, ev ->
            if (id == EditorInfo.IME_ACTION_SEND || ev?.keyCode == KeyEvent.KEYCODE_ENTER) { send(); true } else false
        }
        cmdRow.addView(input, LinearLayout.LayoutParams(0, px(40), 1.4f))
        cmdRow.addView(chip("Gửi") { send() })
        status = TextView(this).apply {
            setTextColor(0xff48db9b.toInt()); textSize = 13f; setPadding(px(8), 0, 0, 0); maxLines = 2
        }
        cmdRow.addView(status, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        root.addView(cmdRow, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        setContentView(root)
        refresh()
        say("Dữ liệu và app đều GIẢ LẬP · chỉ thử bố cục")
    }

    override fun onResume() { super.onResume(); ui.post(tick) }
    override fun onPause() { ui.removeCallbacks(tick); save(); super.onPause() }

    /** 4 Hz: đủ cho đếm ngược/hết hạn sự kiện, nhẹ CPU. */
    private val tick = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            if (speedSim) {
                simSpeed = (simSpeed + (Math.random() * 6 - 2.5)).toFloat().coerceIn(0f, 90f)
                feed.push(SimEvent(PipKind.SPEED, "${simSpeed.toInt()} km/h", now, 1500))
            }
            lab.invalidate()
            ui.postDelayed(this, 250)
        }
    }

    private fun guard(): Boolean { if (!lab.parked) say("Chỉ chỉnh bố cục khi ĐỖ XE"); return lab.parked }

    private fun run(a: LabAction) { say(ctl.apply(a)); afterChange() }

    private fun afterChange() { lab.reflowPips(); save(); refresh() }

    private fun save() { prefs.edit().putString("state", LabCodec.encode(ctl.state)).apply() }

    private fun refresh() {
        parkBtn.text = if (lab.parked) "● Đỗ xe" else "▶ Đang chạy"
        (parkBtn.background as? GradientDrawable)?.setColor(if (lab.parked) 0xff1d3a2e.toInt() else 0xff3a2a12.toInt())
        splitBtn.text = if (ctl.state.layout.secondaryOpen) "Đóng ô phụ" else "Chia 2 ô"
        hostBtn.text = "Host ${Math.round(hostSteps[hostIdx] * 100)}%"
        lab.invalidate()
    }

    private fun togglePark() { lab.parked = !lab.parked; refresh(); say(if (lab.parked) "Đỗ xe: mở chỉnh bố cục" else "Đang chạy (giả lập): khóa kéo/chọn app") }

    private fun say(s: String) { status.text = s }

    private fun pickApp(left: Boolean) {
        val apps = MockApp.values()
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(if (left) "App ô trái (giả lập)" else "App ô phải (giả lập)")
            .setItems(apps.map { it.label }.toTypedArray()) { _, i -> run(LabAction.SetSlotApp(left, apps[i])) }
            .show()
    }

    private fun pickWidgets() {
        val kinds = PipKind.values()
        val labels = kinds.map { k ->
            val m = ctl.state.pips[k]?.mode ?: PipMode.OFF
            k.label + " · " + m.label + if (k.critical) " (cảnh báo luôn bật)" else ""
        }.toTypedArray()
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Widget PiP")
            .setItems(labels) { _, i ->
                val k = kinds[i]
                val modes = PipMode.values()
                AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(k.label)
                    .setItems(modes.map { it.label }.toTypedArray()) { _, j -> run(LabAction.SetPip(k, modes[j])) }
                    .show()
            }.show()
    }

    private fun simMenu() {
        val now = { System.currentTimeMillis() }
        val items = listOf<Pair<String, () -> Unit>>(
            "Đèn ĐỎ đếm 15s" to { feed.push(SimEvent(PipKind.TRAFFIC_LIGHT, "ĐỎ", now(), 20_000, now() + 15_000)) },
            "Đèn XANH đếm 8s" to { feed.push(SimEvent(PipKind.TRAFFIC_LIGHT, "XANH", now(), 10_000, now() + 8_000)) },
            "Đèn VÀNG (không đếm)" to { feed.push(SimEvent(PipKind.TRAFFIC_LIGHT, "VÀNG", now(), 3_000)) },
            "Biển cấm vượt" to { feed.push(SimEvent(PipKind.SIGN, "Cấm vượt", now(), 8_000)) },
            "Giới hạn 60" to { feed.push(SimEvent(PipKind.SPEED_LIMIT, "60", now(), 30_000)) },
            "Camera phạt nguội 500 m" to { feed.push(SimEvent(PipKind.SPEED_CAMERA, "500 m", now(), 10_000)) },
            "Xe trước quá gần (FCW)" to { feed.push(SimEvent(PipKind.FCW, "12 m", now(), 3_000)) },
            (if (speedSim) "Dừng tốc độ giả lập" else "Chạy tốc độ giả lập") to { speedSim = !speedSim; if (speedSim) simSpeed = 30f },
            "Xóa mọi sự kiện" to { feed.clear(); speedSim = false },
        )
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Sự kiện GIẢ LẬP")
            .setItems(items.map { it.first }.toTypedArray()) { _, i -> items[i].second(); lab.invalidate() }
            .show()
    }

    private fun confirmReset() {
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setMessage("Đặt lại bố cục, widget và 3 preset về mặc định?")
            .setPositiveButton("Đặt lại") { _, _ -> ctl.state = LabState(); afterChange(); say("Đã đặt lại") }
            .setNegativeButton("Hủy", null).show()
    }

    private fun px(v: Int) = (v * dp).toInt()

    private fun pill(color: Int) = GradientDrawable().apply { cornerRadius = 20 * dp; setColor(color) }

    private fun chip(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; textSize = 13f
        setTextColor(0xffeff5ff.toInt())
        background = pill(0xff1e2733.toInt())
        minHeight = px(40); minimumHeight = px(40); minWidth = 0; minimumWidth = 0
        setPadding(px(14), 0, px(14), 0)
        stateListAnimator = null
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, px(40)).apply { marginEnd = px(6) }
    }
}
