package com.evcarhud.layoutlab

/** Áp hành động lên trạng thái; trả câu xác nhận ngắn tiếng Việt. Thuần Kotlin để unit test. */
class LabController(var state: LabState = LabState()) {

    fun apply(a: LabAction): String {
        val L = state.layout
        when (a) {
            is LabAction.SetPip -> {
                val p = state.pips[a.kind] ?: return "Không có widget ${a.kind.label}"
                state = state.copy(pips = state.pips + (a.kind to p.copy(mode = a.mode)))
                val extra = if (a.kind.critical && a.mode == PipMode.OFF)
                    " · cảnh báo nguy hiểm vẫn bật" else ""
                return "${a.kind.label}: ${a.mode.label}$extra"
            }
            is LabAction.SetAllNoncritical -> {
                state = state.copy(pips = state.pips.mapValues { (k, p) ->
                    if (k.critical) p else p.copy(mode = if (a.on) k.onMode else PipMode.OFF)
                })
                return if (a.on) "Đã bật các widget phụ" else "Đã ẩn các widget phụ · cảnh báo nguy hiểm vẫn bật"
            }
            is LabAction.OpenSecondary -> {
                val nl = L.openedSecondary(a.app ?: L.right)
                state = state.copy(layout = nl)
                return "Chia 2 ô: ${nl.left.label} | ${nl.right.label}"
            }
            LabAction.CloseSecondary -> {
                state = state.copy(layout = L.closedSecondary())
                return "${L.left.label} toàn màn hình"
            }
            is LabAction.CloseApp -> {
                if (!L.secondaryOpen) return "Chỉ có 1 ô, không đóng"
                val nl = when (a.app) {
                    L.right -> L.closedSecondary()
                    L.left -> L.copy(left = L.right, right = L.left).closedSecondary()
                    else -> return "${a.app.label} không mở"
                }
                state = state.copy(layout = nl)
                return "Đã đóng ${a.app.label}"
            }
            LabAction.Swap -> {
                if (!L.secondaryOpen) return "Chỉ có 1 ô, không đổi"
                state = state.copy(layout = L.swapped())
                return "Đã đổi chỗ 2 ô"
            }
            is LabAction.SetRatio -> {
                val nl = L.copy(secondaryOpen = true).withRatio(a.leftRatio)
                state = state.copy(layout = nl)
                return "Tỷ lệ ${pct(nl.ratio)} / ${pct(1 - nl.ratio)}"
            }
            is LabAction.NudgeRatio -> {
                if (!L.secondaryOpen) return "Chỉ có 1 ô"
                val nl = L.withRatio(L.ratio + a.delta)
                state = state.copy(layout = nl)
                return "Tỷ lệ ${pct(nl.ratio)} / ${pct(1 - nl.ratio)}"
            }
            is LabAction.SlotNudge -> {
                if (!L.secondaryOpen) return "Chỉ có 1 ô"
                val sign = when (a.app) { L.left -> 1f; L.right -> -1f; else -> return "${a.app.label} không mở" }
                return apply(LabAction.NudgeRatio(sign * a.delta))
            }
            is LabAction.SetSlotApp -> {
                val nl = if (a.left) {
                    if (L.secondaryOpen && a.app == L.right) L.copy(left = a.app, right = L.left)
                    else L.copy(left = a.app)
                } else {
                    if (a.app == L.left) L.swapped().copy(secondaryOpen = true)
                    else L.copy(right = a.app, secondaryOpen = true)
                }
                state = state.copy(layout = nl)
                return "Ô ${if (a.left) "trái" else "phải"}: ${a.app.label}"
            }
            is LabAction.ApplyPreset -> {
                val p = state.presets.getOrNull(a.index) ?: return "Không có bố cục ${a.index + 1}"
                state = state.copy(layout = p)
                return "Bố cục ${a.index + 1}"
            }
        }
    }

    fun command(text: String): String {
        val a = VoiceRouter.parse(text) ?: return "Chưa hiểu lệnh · không thay đổi"
        return apply(a)
    }

    fun savePreset(i: Int) {
        val list = state.presets.toMutableList()
        while (list.size <= i) list += SplitLayout()
        list[i] = state.layout
        state = state.copy(presets = list)
    }

    private fun pct(f: Float) = "${Math.round(f * 100)}%"
}
