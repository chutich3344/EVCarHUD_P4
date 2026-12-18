package com.evcarhud.adas

import com.evcarhud.adas.HudWriteHealth.Act
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HudWriteHealthTest {
    /** Lỗi reviewer tái hiện: gửi được nhưng HUD trả status 133 liên tục -> phải báo nối lại. */
    @Test fun rspCallbackErrorsTriggerReconnect() {
        val h = HudWriteHealth()
        var dead = false
        repeat(20) { if (!dead) { h.sent(true); dead = h.result(false) == Act.DEAD } }
        assertTrue(dead)
        assertEquals(6, h.rspFails)
    }

    @Test fun submitRejectionsTriggerReconnect() {
        val h = HudWriteHealth()
        repeat(19) { assertFalse(h.submitFailed()) }
        assertTrue(h.submitFailed())
    }

    @Test fun onlyRspSuccessClearsRspFailures() {
        val h = HudWriteHealth()
        repeat(5) { h.sent(true); h.result(false) }
        h.sent(false); assertEquals(Act.RELEASE, h.result(true))   // A1 gửi được không chứng minh HUD nhận
        assertEquals(5, h.rspFails)
        h.sent(true); assertEquals(Act.RELEASE, h.result(true))
        assertEquals(0, h.rspFails)
    }

    @Test fun timeoutCountsOnceAndLateCallbackIgnored() {
        val h = HudWriteHealth()
        val t = h.sent(true)
        assertEquals(Act.RELEASE, h.rspTimeout(t))
        assertEquals(Act.NONE, h.result(true))   // callback đến muộn sau quá hạn: bỏ qua, không xoá đếm
        assertEquals(Act.NONE, h.rspTimeout(t))  // quá hạn lặp lại: bỏ qua
        assertEquals(1, h.rspFails)
    }

    @Test fun timeoutAfterResultIgnored() {
        val h = HudWriteHealth()
        val t = h.sent(true)
        h.result(false)
        assertEquals(Act.NONE, h.rspTimeout(t))
        assertEquals(1, h.rspFails)
    }

    @Test fun timeoutsTriggerReconnect() {
        val h = HudWriteHealth()
        var last = Act.NONE
        repeat(6) { last = h.rspTimeout(h.sent(true)) }
        assertEquals(Act.DEAD, last)
    }

    @Test fun sendsClearSubmitFailuresOnly() {
        val h = HudWriteHealth()
        repeat(19) { h.submitFailed() }
        h.sent(false)
        assertFalse(h.submitFailed())
    }

    @Test fun lostCallbacksTriggerReconnect() {
        val h = HudWriteHealth()
        repeat(16) { h.sent(false) }
        assertFalse(h.failing)
        h.sent(false)
        assertTrue(h.failing)
    }

    @Test fun resetAfterReconnect() {
        val h = HudWriteHealth()
        repeat(6) { h.rspTimeout(h.sent(true)) }
        assertTrue(h.failing)
        h.reset()
        assertFalse(h.failing)
        assertEquals(0, h.rspFails); assertEquals(0, h.submitFails); assertEquals(0, h.inflightCount)
    }

    // ---- Mô phỏng HudLink (busy/flush/hẹn giờ) với GATT giả: đúng hai thứ tự reviewer tái hiện ----

    /** Sao chép logic khoá busy + act() của HudLink, gửi theo ưu tiên D1 trước A1. */
    private class Sim {
        val h = HudWriteHealth()
        var busy = false; var dead = false
        var nav: String? = null; var a1: String? = null
        val sentLog = mutableListOf<Pair<String, Int>>()   // (gói, thẻ)
        fun sendA1(p: String) { a1 = p; if (!busy) flush() }
        fun sendNav(p: String) { nav = p; if (!busy) flush() }
        fun flush() {
            nav?.let { nav = null; write(it, true); return }
            a1?.let { a1 = null; write(it, false) }
        }
        private fun write(p: String, rsp: Boolean) {
            if (busy) { if (rsp) nav = p else a1 = p; return }
            busy = true
            val t = h.sent(rsp); sentLog += p to t
            if (h.failing) dead = true
        }
        fun act(a: Act) { when (a) { Act.DEAD -> dead = true; Act.RELEASE -> if (busy) { busy = false; flush() }; Act.NONE -> {} } }
        fun callback(ok: Boolean) = act(h.result(ok))
        fun noRspTimer(t: Int) = act(h.noRspElapsed(t))
        fun rspTimer(t: Int) = act(h.rspTimeout(t))
        fun lastToken() = sentLog.last().second
    }

    /** Ca 1: callback A1 thành công bị giữ sau hẹn 80 ms; hẹn mở khoá gửi D1; rồi callback A1, rồi D1 trả 133. */
    @Test fun lateNoRspCallbackDoesNotClearNavFailure() {
        val s = Sim()
        var rounds = 0
        while (!s.dead && rounds < 20) {
            s.sendA1("A1"); val tA = s.lastToken()
            s.sendNav("D1")                        // xếp hàng, đang busy
            s.noRspTimer(tA)                       // hẹn 80 ms chạy trước -> gửi D1
            assertEquals("D1", s.sentLog.last().first)
            s.callback(true)                       // callback A1 thành công (đến muộn) -> không được tính cho D1
            assertTrue(s.busy)                     // D1 vẫn giữ khoá
            s.callback(false)                      // D1 trả 133
            rounds++
        }
        assertTrue(s.dead)
        assertEquals(6, rounds)
    }

    /** Ca 2: 4 lần D1 lỗi 133, lần 5 quá hạn đẩy D1 thứ 6; callback thành công muộn của 5 không xoá lỗi; 133 của 6 được tính. */
    @Test fun lateRspSuccessAfterTimeoutNotCreditedToNextWrite() {
        val s = Sim()
        repeat(4) { s.sendNav("D1"); s.callback(false) }
        assertEquals(4, s.h.rspFails)
        s.sendNav("D1#5"); val t5 = s.lastToken()
        s.sendNav("D1#6")                          // xếp hàng
        s.rspTimer(t5)                             // quá hạn 1500 ms -> lỗi 5, gửi #6
        assertEquals("D1#6", s.sentLog.last().first)
        assertEquals(5, s.h.rspFails)
        s.callback(true)                           // thành công muộn của #5: bỏ qua
        assertEquals(5, s.h.rspFails)
        assertTrue(s.busy)                         // #6 vẫn giữ khoá, không bị mở nhầm
        s.callback(false)                          // 133 của #6
        assertEquals(6, s.h.rspFails)
        assertTrue(s.dead)
    }

    /** Hẹn 80 ms của A1 cũ không mở khoá lần ghi D1 mới hơn. */
    @Test fun staleNoRspTimerDoesNotUnlockNewerWrite() {
        val s = Sim()
        s.sendA1("A1"); val tA = s.lastToken()
        s.callback(true)                           // A1 xong bình thường
        s.sendNav("D1")
        s.noRspTimer(tA)                           // hẹn A1 chạy muộn
        assertTrue(s.busy)
        s.callback(true)
        assertFalse(s.busy); assertEquals(0, s.h.rspFails); assertEquals(0, s.h.inflightCount)
    }
}
