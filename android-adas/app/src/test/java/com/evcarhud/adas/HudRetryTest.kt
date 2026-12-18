package com.evcarhud.adas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * connectGatt tra null (dich vu Bluetooth chua san sang): ca noi thang va autoConnect phai bo phien,
 * hen dung 1 lan thu lai, khong vang; stop huy hen. Mo phong dung trinh tu HudLink.connect/drop/stop
 * voi HudRetry + HudRetry.open va luong chinh gia.
 */
class HudRetryTest {
    private class Link {
        var now = 0L
        private var seq = 0
        val tasks = mutableListOf<Triple<Long, Int, () -> Unit>>()
        fun post(ms: Long, r: () -> Unit) { tasks += Triple(now + ms, seq++, r) }
        fun runUntil(t: Long) {
            while (true) {
                val n = tasks.filter { it.first <= t }.minWithOrNull(compareBy({ it.first }, { it.second })) ?: break
                tasks.remove(n); now = n.first; n.third()
            }
            now = t
        }
        fun removeAll() = tasks.clear()   // Handler.removeCallbacksAndMessages(null)

        val retry = HudRetry { ms, r -> post(ms, r) }
        var stopped = true
        var fails = 0
        var gatt: String? = null
        var armed = 0
        var attempts = mutableListOf<Boolean>()   // auto cua moi lan connectGatt
        var gattReturns: (Boolean) -> String? = { null }
        val states = mutableListOf<String>()

        fun start() { stop(); stopped = false; fails = 0; connect() }
        fun stop() { stopped = true; removeAll(); retry.cancel(); gatt = null }
        fun connect() {
            if (stopped) return
            val auto = fails >= 3
            HudRetry.open(auto, { a -> attempts += a; gattReturns(a) },
                onFail = { drop("Không mở được kết nối HUD, thử lại…", 3000) },
                onOpen = { g -> gatt = g; if (!auto) armed++ })
        }
        fun drop(msg: String, ms: Long) {
            fails++; gatt = null; states += msg
            if (!stopped) retry.schedule(ms) { connect() }
        }
    }

    @Test fun directConnectNullSchedulesOneRetry() {
        val l = Link()
        l.start()                                   // khong vang (truoc: NullPointerException)
        assertNull(l.gatt)
        assertEquals(listOf(false), l.attempts)
        assertEquals(0, l.armed)
        assertTrue(l.retry.pending)
        assertEquals(1, l.tasks.size)               // dung 1 hen
        l.runUntil(3000)
        assertEquals(listOf(false, false), l.attempts)
    }

    @Test fun autoConnectNullAlsoRetries() {
        val l = Link()
        l.start()
        l.runUntil(9000)                            // 3 lan noi thang tra null (0, 3, 6 s) -> lan 4 (9 s) dung autoConnect
        assertEquals(listOf(false, false, false, true), l.attempts)
        assertTrue(l.retry.pending)                 // autoConnect tra null van hen thu lai (truoc: dung han)
        l.runUntil(12_000)
        assertEquals(5, l.attempts.size)
    }

    @Test fun openThrowsTreatedAsNull() {
        val l = Link()
        l.gattReturns = { throw SecurityException("no BLUETOOTH_CONNECT") }
        l.start()
        assertTrue(l.retry.pending)
    }

    @Test fun recoversWhenGattBecomesAvailable() {
        val l = Link()
        l.start()
        l.gattReturns = { "G" }
        l.runUntil(3000)
        assertEquals("G", l.gatt)
        assertEquals(1, l.armed)                    // noi thang co canh gac 20 s
        assertFalse(l.retry.pending)
    }

    @Test fun repeatedDropsKeepSingleRetry() {
        val l = Link()
        l.start()
        l.drop("x", 1000); l.drop("y", 2000)
        l.runUntil(10_000)
        // 1 hen cuoi cung (2000) chay, cac hen cu bi thay -> chi them 1 lan noi + hen moi cua no
        assertTrue(l.attempts.size <= 1 + 1 + 3)
        assertEquals(1, l.tasks.size)
    }

    @Test fun stopCancelsRetry() {
        val l = Link()
        l.start()
        assertTrue(l.retry.pending)
        l.stop()
        assertFalse(l.retry.pending)
        l.runUntil(60_000)
        assertEquals(1, l.attempts.size)
    }

    @Test fun cancelledRetryNeverRunsEvenIfPosted() {
        var ran = false
        val posted = mutableListOf<() -> Unit>()
        val r = HudRetry { _, f -> posted += f }
        r.schedule(1000) { ran = true }
        r.cancel()
        posted.forEach { it() }                     // Handler van chay runnable cu
        assertFalse(ran)
    }
}
