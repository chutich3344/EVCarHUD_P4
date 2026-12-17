package com.evcarhud.layoutlab

import org.junit.Assert.*
import org.junit.Test

class SplitLayoutTest {
    @Test fun ratioClampedTo30_70() {
        assertEquals(0.30f, SplitLayout().withRatio(0.1f).ratio, 1e-6f)
        assertEquals(0.70f, SplitLayout().withRatio(0.95f).ratio, 1e-6f)
        assertEquals(0.5f, SplitLayout.clampRatio(Float.NaN), 1e-6f)
    }
    @Test fun defaultIsFullMap() {
        val l = SplitLayout()
        assertFalse(l.secondaryOpen)
        assertEquals(MockApp.MAP, l.left)
        assertNull(l.effectiveRatio(2000f, 160f))
    }
    @Test fun swapKeepsEachAppWidth() {
        val l = SplitLayout(MockApp.MAP, MockApp.LANE, 0.65f, true).swapped()
        assertEquals(MockApp.LANE, l.left)
        assertEquals(0.35f, l.ratio, 1e-5f)
    }
    @Test fun narrowHostFallsBackToSingleSlot() {
        val l = SplitLayout(secondaryOpen = true)
        assertNull(l.effectiveRatio(300f, 160f))
        // Hẹp vừa đủ: min px thắng tỷ lệ 30%
        val r = SplitLayout(secondaryOpen = true, ratio = 0.3f).effectiveRatio(400f, 160f)!!
        assertEquals(0.4f, r, 1e-5f)
    }
    @Test fun neverMoreThanTwoSlots() {
        assertTrue(Placement.slots(SplitLayout(secondaryOpen = true), 0.5f).size <= 2)
    }
}

class PlacementTest {
    private val L = SplitLayout(MockApp.MAP, MockApp.LANE, 0.6f, true)

    @Test fun turnCardZoneOnlyForNavSlot() {
        val z = Placement.protectedZones(L, 0.6f)
        assertEquals(1, z.size)
        assertEquals(0f, z[0].x, 1e-6f)
        val z2 = Placement.protectedZones(L.swapped(), 0.4f)
        assertEquals(0.4f, z2[0].x, 1e-6f)
    }
    @Test fun pipPushedOutOfTurnCard() {
        val z = Placement.protectedZones(L, 0.6f)
        val r = Placement.clamp(NRect(0.02f, 0.02f, 0.1f, 0.1f), z, 0.05f, 0.05f)
        assertTrue(z.none { it.intersects(r) })
    }
    @Test fun pipStaysInsideViewportAndMinSize() {
        val r = Placement.clamp(NRect(0.95f, 0.95f, 0.01f, 0.01f), emptyList(), 0.06f, 0.1f)
        assertTrue(r.right <= 1f + 1e-5f && r.bottom <= 1f + 1e-5f)
        assertEquals(0.06f, r.w, 1e-6f); assertEquals(0.1f, r.h, 1e-6f)
    }
    @Test fun reflowAfterSplitChangeAvoidsNewTurnCard() {
        // PiP hợp lệ khi bản đồ ở trái, nhưng đổi ô → turn card dời sang phải
        val pip = NRect(0.45f, 0.05f, 0.1f, 0.1f)
        val z = Placement.protectedZones(L.swapped(), 0.4f)
        assertTrue(z.any { it.intersects(pip) })
        val r = Placement.clamp(pip, z, 0.05f, 0.05f)
        assertTrue(z.none { it.intersects(r) })
    }
}

class MockFeedTest {
    @Test fun staleEventsNotShown() {
        val f = MockFeed()
        f.push(SimEvent(PipKind.SIGN, "Cấm vượt", 1000, 2000))
        assertEquals("Cấm vượt", f.display(PipKind.SIGN, 2500))
        assertNull(f.display(PipKind.SIGN, 3001))
    }
    @Test fun countdownEndsNoStaleZero() {
        val f = MockFeed()
        f.push(SimEvent(PipKind.TRAFFIC_LIGHT, "ĐỎ", 0, 20_000, 5_000))
        assertEquals("ĐỎ 5s", f.display(PipKind.TRAFFIC_LIGHT, 0))
        assertEquals("ĐỎ 1s", f.display(PipKind.TRAFFIC_LIGHT, 4_500))
        assertNull(f.display(PipKind.TRAFFIC_LIGHT, 5_000))
    }
    @Test fun alwaysWithoutDataShowsNoFabricatedValue() {
        val f = MockFeed()
        val p = PipState(PipKind.SPEED, PipMode.ALWAYS, NRect(0f, 0f, .1f, .1f))
        assertTrue(f.visible(p, 0)); assertNull(f.display(PipKind.SPEED, 0))
        assertFalse(f.visible(p.copy(mode = PipMode.AUTO), 0))
    }
    @Test fun hiddenFcwStillRaisesCriticalAlert() {
        val f = MockFeed()
        val c = LabController()
        c.apply(LabAction.SetPip(PipKind.FCW, PipMode.OFF))
        f.push(SimEvent(PipKind.FCW, "12 m", 0, 3000))
        assertNotNull(f.criticalOverride(c.state, 100))
        assertNull(f.criticalOverride(c.state, 3500))
    }
}

class VoiceRouterTest {
    private fun p(s: String) = VoiceRouter.parse(s)

    @Test fun pipAliases() {
        assertEquals(LabAction.SetPip(PipKind.TRAFFIC_LIGHT, PipMode.OFF), p("tắt đèn đỏ"))
        assertEquals(LabAction.SetPip(PipKind.TRAFFIC_LIGHT, PipMode.AUTO), p("bật đèn giao thông"))
        assertEquals(LabAction.SetPip(PipKind.SPEED_CAMERA, PipMode.OFF), p("ẩn cam phạt nguội"))
        assertEquals(LabAction.SetPip(PipKind.SPEED_CAMERA, PipMode.AUTO), p("hiện camera phạt nguội"))
        assertEquals(LabAction.SetPip(PipKind.SPEED_LIMIT, PipMode.OFF), p("tắt giới hạn tốc độ"))
        assertEquals(LabAction.SetPip(PipKind.SPEED, PipMode.ALWAYS), p("bật tốc độ"))
        assertEquals(LabAction.SetPip(PipKind.SIGN, PipMode.ALWAYS), p("luôn hiện biển báo"))
        assertEquals(LabAction.SetPip(PipKind.TRAFFIC_LIGHT, PipMode.OFF), p("tat den do")) // không dấu
    }
    @Test fun allNoncritical() {
        assertEquals(LabAction.SetAllNoncritical(false), p("ẩn tất cả"))
        assertEquals(LabAction.SetAllNoncritical(true), p("hiện tất cả"))
    }
    @Test fun layoutCommands() {
        assertEquals(LabAction.OpenSecondary(MockApp.WAZE), p("thêm Waze"))
        assertEquals(LabAction.OpenSecondary(MockApp.CAMERA), p("mở camera"))
        assertEquals(LabAction.CloseSecondary, p("bản đồ toàn màn hình"))
        assertEquals(LabAction.CloseSecondary, p("đóng ô phụ"))
        assertEquals(LabAction.Swap, p("đổi chỗ"))
        assertEquals(LabAction.SetRatio(0.6f), p("tỉ lệ 60 40"))
        assertEquals(LabAction.SetRatio(0.5f), p("chia đôi"))
        assertEquals(LabAction.SlotNudge(MockApp.MAP, 0.1f), p("phóng to bản đồ"))
        assertEquals(LabAction.SetSlotApp(false, MockApp.MUSIC), p("ô phải nghe nhạc"))
        assertEquals(LabAction.ApplyPreset(1), p("bố cục 2"))
        assertEquals(LabAction.CloseApp(MockApp.CAMERA), p("tắt camera"))
    }
    @Test fun unknownDoesNothing() {
        assertNull(p("hôm nay trời đẹp"))
        assertNull(p(""))
        val c = LabController(); val before = c.state
        assertEquals("Chưa hiểu lệnh · không thay đổi", c.command("abc xyz"))
        assertEquals(before, c.state)
    }
}

class ControllerTest {
    @Test fun hideAllKeepsCriticalMode() {
        val c = LabController()
        val msg = c.command("ẩn tất cả")
        assertTrue(msg.contains("cảnh báo nguy hiểm vẫn bật"))
        assertEquals(PipMode.AUTO, c.state.pips[PipKind.FCW]!!.mode)
        assertEquals(PipMode.OFF, c.state.pips[PipKind.SPEED]!!.mode)
    }
    @Test fun addAppThenCloseReturnsFullMap() {
        val c = LabController()
        c.command("thêm camera")
        assertTrue(c.state.layout.secondaryOpen)
        assertEquals(MockApp.CAMERA, c.state.layout.right)
        c.command("bản đồ toàn màn")
        assertFalse(c.state.layout.secondaryOpen)
        assertEquals(MockApp.MAP, c.state.layout.left)
    }
    @Test fun nudgeMapGrowsItsSide() {
        val c = LabController(LabState(layout = SplitLayout(MockApp.LANE, MockApp.MAP, 0.5f, true)))
        c.command("phóng to bản đồ")
        assertEquals(0.4f, c.state.layout.ratio, 1e-5f)
    }
    @Test fun savePresetPersistsThroughCodec() {
        val c = LabController()
        c.command("thêm Waze"); c.command("tỉ lệ 55 45"); c.savePreset(2)
        c.apply(LabAction.SetPip(PipKind.SIGN, PipMode.OFF))
        val back = LabCodec.decode(LabCodec.encode(c.state))
        assertEquals(c.state, back)
        assertEquals(MockApp.WAZE, back.presets[2].right)
    }
    @Test fun corruptStorageFallsBackToDefaults() {
        assertEquals(LabState(), LabCodec.decode("garbage"))
        assertEquals(LabState(), LabCodec.decode(null))
        val s = LabCodec.decode("v1\nL=NOPE,MAP,0.5,true\nW=SPEED,ALWAYS,NaN,0,0.1,0.1")
        assertEquals(LabState(), s)
    }
    @Test fun outOfRangeStoredPipIsClampedIntoViewport() {
        val s = LabCodec.decode("v1\nW=SIGN,ALWAYS,-3,1.5,9,-1")
        val r = s.pips[PipKind.SIGN]!!.rect
        assertEquals(PipMode.ALWAYS, s.pips[PipKind.SIGN]!!.mode)
        assertTrue(r.x >= 0f && r.y >= 0f && r.right <= 1f + 1e-5f && r.bottom <= 1f + 1e-5f)
        assertTrue(r.w > 0f && r.w <= Placement.MAX_PIP_W && r.h > 0f && r.h <= Placement.MAX_PIP_H)
    }
    @Test fun defaultPipsSurviveSanitizeUnchanged() {
        LabState.defaultPips().values.forEach { assertEquals(it.rect, LabCodec.sane(it.rect)) }
    }
}
