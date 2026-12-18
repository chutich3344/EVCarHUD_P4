package com.evcarhud.adas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Kiem thu hang gui HudWriter dung nhu HudLink dung no: luong chinh gia (dong ho ao, chay theo thu tu dang),
 * GATT gia cam ghi chong (giong BluetoothGatt: chi nhan ghi moi khi ghi truoc da xong o tang Bluetooth),
 * onDead mo phong HudLink.drop: dong kenh, doi phien gatt, hen noi lai.
 */
class HudWriterTest {
    private class Rig(noRsp: Boolean = true) {
        var now = 0L
        private var seq = 0
        private val tasks = mutableListOf<Triple<Long, Int, () -> Unit>>()
        fun post(ms: Long, r: () -> Unit) { tasks += Triple(now + ms, seq++, r) }
        /** Chay moi tac vu den han toi thoi diem t (giong Looper: theo gio roi theo thu tu dang). */
        fun runUntil(t: Long) {
            while (true) {
                val next = tasks.filter { it.first <= t }.minWithOrNull(compareBy({ it.first }, { it.second })) ?: break
                tasks.remove(next); now = next.first; next.third()
            }
            now = t
        }

        var stackBusy = false
        val accepted = mutableListOf<Pair<String, Boolean>>()   // (goi, noRsp)
        var rejected = 0
        var gattId = 1
        var closed = 0
        var reconnectScheduled = false
        lateinit var w: HudWriter

        init {
            w = HudWriter(
                post = { ms, r -> post(ms, r) },
                submit = { d, nr ->
                    if (stackBusy) { rejected++; false } else { stackBusy = true; accepted += String(d) to nr; true }
                },
                onDead = {   // HudLink.drop: gatt.close(), gatt = null, writer.close(false), hen connect()
                    closed++; gattId++; w.close(all = false)
                    reconnectScheduled = true
                },
            )
            w.open(noRsp)
        }

        /** Tang Bluetooth xong lan ghi dang chay; callback toi luong chinh sau [delay] ms (sau cac tac vu da dang cung han). */
        fun complete(status: Int, delay: Long = 0) {
            stackBusy = false
            val id = gattId
            post(delay) { if (id == gattId) w.onWriteResult(status == 0) }   // HudLink: if (g != gatt) return
        }

        val ready get() = closed == 0
    }

    /** Ca 1 reviewer: callback A1 thanh cong bi giu sau hen 80 ms; hen gui D1; roi callback A1, D1 tra 133 (va qua han). */
    @Test fun lateA1CallbackThenD1Errors_closesAndReconnects() {
        val r = Rig()
        var rounds = 0
        while (r.ready && rounds < 20) {
            val t0 = r.now
            r.w.send("A1".toByteArray())               // A1 khong phan hoi, gui ngay
            r.w.sendNav("D1".toByteArray())            // xep hang (busy)
            r.complete(0, delay = 80)                  // Bluetooth xong A1, callback dang sau hen 80 ms
            r.runUntil(t0 + 80)                        // hen 80 ms chay truoc -> gui D1, roi callback A1
            assertEquals("D1", r.accepted.last().first)
            r.complete(133)                            // D1 loi
            r.runUntil(t0 + 2000)                      // ca hen qua han 1500 ms cua D1
            rounds++
        }
        assertFalse(r.ready)
        assertTrue(r.reconnectScheduled)
        assertEquals(6, rounds)
        assertEquals(1, r.closed)
    }

    /** Ca 2 reviewer: 4 D1 loi 133, lan 5 qua han roi lan 6 gui; thanh cong muon cua 5 khong xoa loi; 133 cua 6 -> nối lại. */
    @Test fun lateSuccessAfterTimeoutNotCreditedToNext_closesAndReconnects() {
        val r = Rig()
        repeat(4) { r.w.sendNav("D1".toByteArray()); r.complete(133); r.runUntil(r.now + 10) }
        assertEquals(4, r.w.health.rspFails)
        val t5 = r.now
        r.w.sendNav("D1#5".toByteArray())
        r.w.sendNav("D1#6".toByteArray())             // xep hang
        r.runUntil(t5 + 1499)
        r.complete(0, delay = 1)                       // Bluetooth xong #5 sat han; callback sau hen 1500 ms
        r.runUntil(t5 + 1500)                          // qua han #5 (loi 5) -> gui #6 -> callback thanh cong muon cua #5
        assertEquals("D1#6", r.accepted.last().first)
        assertEquals(5, r.w.health.rspFails)
        assertTrue(r.w.busy)                           // #6 van giu khoa
        assertTrue(r.ready)
        r.complete(133)                                // 133 cua #6
        r.runUntil(r.now + 10)
        assertFalse(r.ready)
        assertTrue(r.reconnectScheduled)
    }

    /** Hen A1 cu khong mo khoa D1 moi hon; luong binh thuong khong ngat. */
    @Test fun normalFlowStaysConnected() {
        val r = Rig()
        repeat(50) {
            val t0 = r.now
            r.w.send("A1".toByteArray()); r.complete(0, 5); r.runUntil(t0 + 10)
            r.w.sendNav("D1".toByteArray()); r.complete(0, 30); r.runUntil(t0 + 100)  // hen 80 ms cua A1 cu chay luc D1 dang cho
            r.runUntil(t0 + 2000)
        }
        assertTrue(r.ready)
        assertEquals(0, r.w.health.rspFails)
        assertEquals(100, r.accepted.size)
        assertEquals(0, r.rejected)
    }

    /** Android tu choi ghi lien tuc (kenh chet chua bao mat noi) -> ngat, noi lai. */
    @Test fun repeatedRejectionsCloseAndReconnect() {
        val r = Rig()
        r.stackBusy = true                             // tang Bluetooth ket
        r.w.sendNav("D1".toByteArray())
        r.runUntil(30_000)
        assertFalse(r.ready)
        assertTrue(r.reconnectScheduled)
        assertEquals(20, r.rejected)
    }

    /** Callback cua phien gatt cu / hen gio cu sau khi noi lai khong tac dong phien moi. */
    @Test fun oldSessionEventsIgnoredAfterReopen() {
        val r = Rig()
        r.w.sendNav("D1".toByteArray())
        r.complete(0, delay = 50)
        r.gattId++; r.w.close(all = false); r.stackBusy = false; r.w.open(true)   // noi lai truoc khi callback cu toi
        r.w.sendNav("D1b".toByteArray())
        r.runUntil(1000)                               // callback cu bi bo; hen 1500 cu chua toi
        assertTrue(r.w.busy)
        r.complete(0); r.runUntil(1100)
        assertFalse(r.w.busy)
        r.runUntil(5000)                               // hen qua han cua phien cu: bo qua
        assertEquals(0, r.w.health.rspFails)
        assertTrue(r.ready)
    }
}
