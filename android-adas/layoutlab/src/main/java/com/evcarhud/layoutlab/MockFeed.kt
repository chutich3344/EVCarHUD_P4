package com.evcarhud.layoutlab

/** Sự kiện GIẢ LẬP. Hết hạn [ttlMs] thì không còn hiển thị (không giữ số cũ). */
data class SimEvent(
    val kind: PipKind,
    val text: String,
    val atMs: Long,
    val ttlMs: Long,
    val countdownEndMs: Long? = null,
)

class MockFeed {
    private val events = HashMap<PipKind, SimEvent>()

    fun push(e: SimEvent) { events[e.kind] = e }
    fun clear() = events.clear()

    fun fresh(kind: PipKind, now: Long): SimEvent? {
        val e = events[kind] ?: return null
        val alive = now - e.atMs in 0..e.ttlMs && (e.countdownEndMs == null || now < e.countdownEndMs)
        if (!alive) { events.remove(kind); return null }
        return e
    }

    /** Chuỗi hiển thị; null = không có dữ liệu hợp lệ (ô ALWAYS sẽ vẽ "—", không bịa số). */
    fun display(kind: PipKind, now: Long): String? {
        val e = fresh(kind, now) ?: return null
        val end = e.countdownEndMs ?: return e.text
        val s = ((end - now + 999) / 1000).coerceAtLeast(0)
        return "${e.text} ${s}s"
    }

    fun visible(p: PipState, now: Long): Boolean = when (p.mode) {
        PipMode.OFF -> false
        PipMode.ALWAYS -> true
        PipMode.AUTO -> fresh(p.kind, now) != null
    }

    /**
     * Cảnh báo AN TOÀN không bị tắt theo widget: nếu FCW đang có sự kiện mà widget ẩn,
     * vẫn trả về để vẽ dải cảnh báo bắt buộc.
     */
    fun criticalOverride(state: LabState, now: Long): SimEvent? =
        PipKind.values().filter { it.critical }.firstNotNullOfOrNull { k ->
            val p = state.pips[k]
            val e = fresh(k, now)
            if (e != null && (p == null || p.mode == PipMode.OFF)) e else null
        }
}
