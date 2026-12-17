package com.evcarhud.layoutlab

/** Vị trí ô và vùng bảo vệ (turn card), tính theo tọa độ chuẩn hóa của vùng host cấp. */
object Placement {
    const val MAX_PIP_W = 0.5f
    const val MAX_PIP_H = 0.6f

    data class Slot(val app: MockApp, val rect: NRect, val isLeft: Boolean)

    fun slots(layout: SplitLayout, effRatio: Float?): List<Slot> =
        if (effRatio == null) listOf(Slot(layout.left, NRect(0f, 0f, 1f, 1f), true))
        else listOf(
            Slot(layout.left, NRect(0f, 0f, effRatio, 1f), true),
            Slot(layout.right, NRect(effRatio, 0f, 1f - effRatio, 1f), false),
        )

    /** Turn card ở góc trên-trái mỗi ô dẫn đường: PiP không được che. */
    fun protectedZones(layout: SplitLayout, effRatio: Float?): List<NRect> =
        slots(layout, effRatio).filter { it.app.isNav }.map { s ->
            val w = maxOf(s.rect.w * 0.34f, 0.16f).coerceAtMost(s.rect.w)
            NRect(s.rect.x, 0f, w, 0.30f)
        }

    /**
     * Kẹp PiP vào vùng host + đẩy ra khỏi vùng bảo vệ theo hướng dịch ít nhất.
     * Gọi lại mỗi khi đổi tỷ lệ chia hoặc kích thước host (reflow).
     */
    fun clamp(r: NRect, zones: List<NRect>, minW: Float, minH: Float): NRect {
        val w = r.w.coerceIn(minOf(minW, MAX_PIP_W), MAX_PIP_W)
        val h = r.h.coerceIn(minOf(minH, MAX_PIP_H), MAX_PIP_H)
        val base = NRect(r.x.coerceIn(0f, 1f - w), r.y.coerceIn(0f, 1f - h), w, h)
        if (zones.none { base.intersects(it) }) return base
        val cands = ArrayList<NRect>()
        for (z in zones) {
            cands += base.copy(x = z.right)
            cands += base.copy(y = z.bottom)
            cands += base.copy(x = z.x - w)
            cands += base.copy(y = z.y - h)
            cands += base.copy(x = z.right, y = z.bottom)
        }
        val ok = cands.filter { c ->
            c.x >= -EPS && c.y >= -EPS && c.right <= 1f + EPS && c.bottom <= 1f + EPS &&
                zones.none { c.intersects(it) }
        }
        val best = ok.minByOrNull { Math.abs(it.x - base.x) + Math.abs(it.y - base.y) }
            ?: base.copy(x = 1f - w, y = 1f - h)
        return best.copy(x = best.x.coerceIn(0f, 1f - w), y = best.y.coerceIn(0f, 1f - h))
    }

    private const val EPS = 1e-4f
}
