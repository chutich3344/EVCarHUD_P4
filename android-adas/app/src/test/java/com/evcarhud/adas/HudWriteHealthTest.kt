package com.evcarhud.adas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HudWriteHealthTest {
    /** Lỗi reviewer tái hiện: gửi được nhưng HUD trả status 133 liên tục -> phải báo nối lại. */
    @Test fun rspCallbackErrorsTriggerReconnect() {
        val h = HudWriteHealth()
        var dead = false
        repeat(20) { if (!dead) { h.rspSent(); dead = h.rspResult(false) } }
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
        repeat(5) { h.rspSent(); h.rspResult(false) }
        h.noRspSent()                       // gửi A1 được không chứng minh HUD nhận
        assertEquals(5, h.rspFails)
        h.rspSent(); assertFalse(h.rspResult(true))
        assertEquals(0, h.rspFails)
    }

    @Test fun timeoutCountsOnceAndLateCallbackIgnored() {
        val h = HudWriteHealth()
        val t = h.rspSent()
        h.rspTimeout(t)
        h.rspResult(true)                   // callback đến muộn sau quá hạn: bỏ qua
        h.rspTimeout(t)                     // quá hạn lặp lại: bỏ qua
        assertEquals(1, h.rspFails)
    }

    @Test fun timeoutAfterResultIgnored() {
        val h = HudWriteHealth()
        val t = h.rspSent()
        h.rspResult(false)
        h.rspTimeout(t)
        assertEquals(1, h.rspFails)
    }

    @Test fun timeoutsTriggerReconnect() {
        val h = HudWriteHealth()
        var dead = false
        repeat(6) { dead = h.rspTimeout(h.rspSent()) }
        assertTrue(dead)
    }

    @Test fun noRspSendsClearSubmitFailuresOnly() {
        val h = HudWriteHealth()
        repeat(19) { h.submitFailed() }
        h.noRspSent()
        assertFalse(h.submitFailed())
    }

    @Test fun resetAfterReconnect() {
        val h = HudWriteHealth()
        repeat(6) { h.rspTimeout(h.rspSent()) }
        assertTrue(h.failing)
        h.reset()
        assertFalse(h.failing)
        assertEquals(0, h.rspFails); assertEquals(0, h.submitFails)
    }
}
