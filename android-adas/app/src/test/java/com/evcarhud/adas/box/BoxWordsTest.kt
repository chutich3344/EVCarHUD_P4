package com.evcarhud.adas.box

import com.evcarhud.adas.Fusion
import com.evcarhud.adas.Op
import com.evcarhud.adas.Snap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Câu và mức gửi sang box: việc gấp phải thắng tin thường. */
class BoxWordsTest {
    private fun snap(level: Int = 0, ldw: Char = '-', lead: Float? = null, ai: Boolean = true, msg: String = "") =
        Snap(if (ai) Op.Out() else null, null, 1.2f, 60f, ldw, null, lead, null, level, 5, 20, "NPU", 35f, 0, 0, msg, "", false, 0.0, 0.0, 0f, true)

    @Test fun urgentFirst() {
        assertEquals("Phanh! Xe phía trước" to 2, BoxFeed.words(snap(3, 'L', 6f).also { it.tl = 'R'; it.tlSec = 9 }))
        assertEquals("Giảm tốc, xe trước gần" to 2, BoxFeed.words(snap(2, lead = 9f)))
        assertEquals("Lệch làn bên trái" to 1, BoxFeed.words(snap(1, 'L', 20f)))
        assertEquals("Giữ khoảng cách" to 1, BoxFeed.words(snap(1, lead = 20f)))
    }

    @Test fun calmWords() {
        assertEquals("Đèn đỏ 12 giây" to 0, BoxFeed.words(snap(lead = 8f).also { it.tl = 'R'; it.tlSec = 12 }))
        assertEquals("Đèn sắp xanh" to 0, BoxFeed.words(snap().also { it.tl = 'R'; it.tlSoon = 'G' }))
        assertEquals("Xe tải phía trước" to 0, BoxFeed.words(snap(lead = 30f).also { it.fz = Fusion.Res().apply { leadCls = 7 } }))
        assertEquals("Đang theo dõi đường" to 0, BoxFeed.words(snap()))
        assertEquals("Xe đỗ: tạm dừng AI cho mát máy" to 0, BoxFeed.words(snap(ai = false, msg = "Xe đỗ: tạm dừng AI cho mát máy")))
    }

    @Test fun sameNetwork() {
        fun ip(vararg p: Int) = ByteArray(4) { p[it].toByte() }
        assertTrue(sameNet(ip(192, 168, 43, 7), ip(192, 168, 43, 200), 24))
        assertFalse(sameNet(ip(192, 168, 0, 7), ip(192, 168, 1, 7), 24))
        assertTrue(sameNet(ip(172, 20, 10, 2), ip(172, 20, 10, 14), 28))
        assertFalse(sameNet(ip(172, 20, 10, 2), ip(172, 20, 10, 18), 28))
        assertFalse(sameNet(ByteArray(16), ip(1, 2, 3, 4), 24))
    }
}
