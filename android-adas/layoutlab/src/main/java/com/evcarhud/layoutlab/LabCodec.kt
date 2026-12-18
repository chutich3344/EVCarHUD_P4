package com.evcarhud.layoutlab

/** Lưu/đọc trạng thái dạng văn bản đơn giản (SharedPreferences). Lỗi → giá trị mặc định. */
object LabCodec {
    private const val VER = "v1"

    private fun enc(l: SplitLayout) = "${l.left.name},${l.right.name},${l.ratio},${l.secondaryOpen}"

    private fun dec(s: String): SplitLayout? = runCatching {
        val p = s.split(',')
        SplitLayout(MockApp.valueOf(p[0]), MockApp.valueOf(p[1]), SplitLayout.clampRatio(p[2].toFloat()), p[3].toBooleanStrict())
    }.getOrNull()

    fun encode(s: LabState): String = buildString {
        append(VER).append('\n')
        append("L=").append(enc(s.layout)).append('\n')
        s.presets.forEachIndexed { i, p -> append("P").append(i).append('=').append(enc(p)).append('\n') }
        s.pips.values.forEach { p ->
            val r = p.rect
            append("W=${p.kind.name},${p.mode.name},${r.x},${r.y},${r.w},${r.h}\n")
        }
    }

    /**
     * Kẹp hình PiP đọc từ bộ nhớ về vùng hợp lệ 0..1 (kích thước dương, không vượt giới hạn PiP),
     * để dữ liệu sửa tay/hỏng không làm PiP mất khỏi màn hình. Vùng bảo vệ vẫn do [Placement.clamp] xử lý khi vẽ.
     */
    internal fun sane(r: NRect): NRect {
        val w = r.w.coerceIn(MIN_SIDE, Placement.MAX_PIP_W)
        val h = r.h.coerceIn(MIN_SIDE, Placement.MAX_PIP_H)
        return NRect(r.x.coerceIn(0f, 1f - w), r.y.coerceIn(0f, 1f - h), w, h)
    }

    private const val MIN_SIDE = 0.02f

    fun decode(text: String?): LabState {
        val def = LabState()
        if (text == null) return def
        val lines = text.lines()
        if (lines.firstOrNull() != VER) return def
        var layout = def.layout
        val presets = def.presets.toMutableList()
        val pips = LinkedHashMap(def.pips)
        for (ln in lines.drop(1)) {
            val eq = ln.indexOf('=')
            if (eq < 1) continue
            val k = ln.substring(0, eq)
            val v = ln.substring(eq + 1)
            when {
                k == "L" -> dec(v)?.let { layout = it }
                k.startsWith("P") -> {
                    val i = k.drop(1).toIntOrNull() ?: continue
                    if (i in 0..5) dec(v)?.let { while (presets.size <= i) presets += SplitLayout(); presets[i] = it }
                }
                k == "W" -> runCatching {
                    val p = v.split(',')
                    val kind = PipKind.valueOf(p[0])
                    val f = p.drop(2).map { it.toFloat() }
                    require(f.size == 4 && f.none { it.isNaN() || it.isInfinite() })
                    pips[kind] = PipState(kind, PipMode.valueOf(p[1]), sane(NRect(f[0], f[1], f[2], f[3])))
                }
            }
        }
        return LabState(layout, pips, presets)
    }
}
