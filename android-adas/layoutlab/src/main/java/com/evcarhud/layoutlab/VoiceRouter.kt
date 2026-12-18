package com.evcarhud.layoutlab

import java.text.Normalizer

sealed class LabAction {
    data class SetPip(val kind: PipKind, val mode: PipMode) : LabAction()
    data class SetAllNoncritical(val on: Boolean) : LabAction()
    data class OpenSecondary(val app: MockApp?) : LabAction()
    object CloseSecondary : LabAction()
    data class CloseApp(val app: MockApp) : LabAction()
    object Swap : LabAction()
    data class SetRatio(val leftRatio: Float) : LabAction()
    data class NudgeRatio(val delta: Float) : LabAction()
    data class SetSlotApp(val left: Boolean, val app: MockApp) : LabAction()
    data class ApplyPreset(val index: Int) : LabAction()
    /** "phóng to bản đồ": controller tự tính hướng theo ô đang chứa app. */
    data class SlotNudge(val app: MockApp, val delta: Float) : LabAction()
}

/**
 * Bộ định tuyến lệnh thoại tiếng Việt (gõ tay / giả lập). Lệnh không hiểu → null, KHÔNG làm gì.
 * Chấp nhận có hoặc không dấu.
 */
object VoiceRouter {
    fun normalize(s: String): String {
        val d = Normalizer.normalize(s.lowercase().replace('đ', 'd'), Normalizer.Form.NFD)
        return d.replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^a-z0-9% ]"), " ")
            .replace(Regex("\\s+"), " ").trim()
    }

    private fun has(t: String, w: String) = Regex("(^| )" + Regex.escape(w) + "( |$)").containsMatchIn(t)

    private fun findPip(t: String): PipKind? =
        PipKind.values().flatMap { k -> k.aliases.map { it to k } }
            .sortedByDescending { it.first.length }
            .firstOrNull { has(t, it.first) }?.second

    private fun findApp(t: String): MockApp? =
        MockApp.values().flatMap { a -> a.aliases.map { it to a } }
            .sortedByDescending { it.first.length }
            .firstOrNull { has(t, it.first) }?.second

    private val OFF_WORDS = listOf("tat", "an", "dong", "bo", "go")
    private val ON_WORDS = listOf("bat", "hien", "mo", "hien thi", "cho hien")

    fun parse(raw: String): LabAction? {
        val t = normalize(raw)
        if (t.isEmpty()) return null

        // Bố cục / preset
        Regex("(bo cuc|preset|kieu) ([123])").find(t)?.let {
            return LabAction.ApplyPreset(it.groupValues[2].toInt() - 1)
        }

        // PiP (ưu tiên trước app: "camera phạt nguội" ≠ "camera")
        val pip = findPip(t)
        val off = OFF_WORDS.any { has(t, it) }
        val on = ON_WORDS.any { has(t, it) }
        if (pip != null) {
            return when {
                has(t, "luon hien") || has(t, "luon") -> LabAction.SetPip(pip, PipMode.ALWAYS)
                has(t, "tu dong") -> LabAction.SetPip(pip, PipMode.AUTO)
                off -> LabAction.SetPip(pip, PipMode.OFF)
                on -> LabAction.SetPip(pip, pip.onMode)
                else -> null
            }
        }
        if (has(t, "tat ca") || has(t, "toan bo") || has(t, "het")) {
            // "tất cả" chứa "tat": bỏ cụm này trước khi xét động từ
            val v = t.replace(Regex("(^| )tat ca( |$)"), " ").trim()
            if (OFF_WORDS.any { has(v, it) }) return LabAction.SetAllNoncritical(false)
            if (ON_WORDS.any { has(v, it) }) return LabAction.SetAllNoncritical(true)
        }

        if (has(t, "doi o") || has(t, "doi cho") || has(t, "hoan doi") || has(t, "dao o")) return LabAction.Swap

        // Tỷ lệ: "tỉ lệ 60 40", "tỷ lệ 70", "chia 60 40"
        Regex("(ti le|ty le|chia) (\\d{2})( (\\d{2}))?").find(t)?.let {
            val l = it.groupValues[2].toInt()
            return LabAction.SetRatio(l / 100f)
        }
        if (has(t, "chia doi") || has(t, "nua nua")) return LabAction.SetRatio(0.5f)

        val app = findApp(t)
        val leftSide = has(t, "o trai") || has(t, "ben trai")
        val rightSide = has(t, "o phai") || has(t, "ben phai") || has(t, "o phu")

        if (has(t, "phong to") || has(t, "mo rong") || has(t, "to hon") || has(t, "thu nho") || has(t, "nho lai")) {
            val grow = !(has(t, "thu nho") || has(t, "nho lai"))
            val target = when {
                leftSide -> true
                rightSide -> false
                app != null -> null
                else -> true
            }
            val d = 0.10f * (if (grow) 1 else -1)
            return when (target) {
                true -> LabAction.NudgeRatio(d)
                false -> LabAction.NudgeRatio(-d)
                null -> LabAction.SlotNudge(app!!, d)
            }
        }

        if (has(t, "toan man") || has(t, "mot man") || has(t, "dong o phu") || has(t, "bo chia") ||
            has(t, "full")) return LabAction.CloseSecondary

        if (app != null) {
            if (leftSide && !off) return LabAction.SetSlotApp(true, app)
            if (rightSide && !off) return LabAction.SetSlotApp(false, app)
            if (off) return LabAction.CloseApp(app)
            if (has(t, "them") || on || has(t, "chon") || has(t, "mo them")) return LabAction.OpenSecondary(app)
        }
        if (has(t, "chia man hinh") || has(t, "them o")) return LabAction.OpenSecondary(null)
        return null
    }

}
