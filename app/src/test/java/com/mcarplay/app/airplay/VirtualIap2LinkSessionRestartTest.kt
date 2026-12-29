package com.mcarplay.app.airplay

import com.mcarplay.app.iap2.Iap2Csm
import com.mcarplay.app.iap2.Iap2LinkEngine
import com.mcarplay.app.iap2.ReceiverProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * CT5 / GM A2LL 会话内 marker 重识别（DroidCar 机制融合）。
 *
 * 现场证据（ct5-lab-20261229-144336-fe4c8e，14:44:19.460～14:44:38.491）：
 * 一次完整 AirPlay 控制会话（0x1D00 → MFi → 突发 → RECORD）后，车机在事件通道
 * 以 1 Hz 连发 20 个 `FF 55 02 00 EE 10` marker，无人应答，约 20 s 后 FIN 拆链。
 * DroidCar 对同一车机的处理是「连续 2 个 marker 后重建 iAP2 链路并重跑
 * identification/MFi/突发，每会话最多 2 次」，从而重置车机看门狗。
 *
 * 本测试验证融合行为不伪造协议、不跳过认证，并且只影响显式开启的 CT5 路径。
 */
class VirtualIap2LinkSessionRestartTest {
    /** 跑完一次完整的 MIB3 控制会话（0x1D00 → 0x1D01 → 0xAA01 → 0xAA03 → 突发）。 */
    private fun completedSession(enabled: Boolean): VirtualIap2LinkTest.Harness {
        val h = VirtualIap2LinkTest.Harness()
        h.link.restartAfterSessionOnMarker = enabled
        h.link.setGeneration(ReceiverProfile.LinkGeneration.EVENT_LINK)
        h.link.armMib3()
        h.car.start(0)
        h.exchangeUntilNormal()
        assertEquals(Iap2LinkEngine.State.NORMAL, h.car.state)
        assertTrue("start identification: ${h.logs}", h.controlFrames().map { it.second }.contains(0x1D00))
        // CT5 事件通道形态：车机连发 2 个 marker 后升级为控制通道协商；
        // 此时认证尚未开始，不会触发会话内重识别。丢弃升级阶段补发的一轮协商 SYN，
        // 让后续断言只观察会话完成后的 marker 行为。
        h.link.onCarBytes(Iap2LinkEngine.MARKER)
        h.link.onCarBytes(Iap2LinkEngine.MARKER)
        h.controlSent.clear()
        assertEquals(listOf(0x1D02, 0xAA00), h.carSends(0x1D01, Iap2Csm.string(0, "ConfigCapableCar")))
        assertEquals(listOf(0xAA00), h.carSends(0xAA06, Iap2Csm.string(0, "serial")))
        assertTrue("AA01: ${h.logs}", h.carSends(0xAA01, Iap2Csm.param(0, ByteArray(642))).contains(0xAA02))
        assertTrue("AA03: ${h.logs}", h.carSends(0xAA03, Iap2Csm.param(0, ByteArray(96))).contains(0xAA05))
        assertTrue("burst: ${h.logs}", h.logs.any { it.contains("MIB3 突发已发") })
        return h
    }

    /** 模拟车机对重协商的响应：重新开链，交换 SYN/SYN|ACK/ACK。 */
    private fun carRestartAndNegotiate(h: VirtualIap2LinkTest.Harness) {
        h.car.restartNegotiation(h.now)
        h.exchangeUntilNormal()
        // exchangeUntilNormal 在车机进入 NORMAL 时就返回；补一轮让车机最终 ACK
        // 到达手机，手机侧才进入 NORMAL 并重发 0x1D00。
        h.exchange()
    }

    @Test
    fun markerAfterCompletedSessionRestartsIdentificationWhenEnabled() {
        val h = completedSession(enabled = true)
        val startIds = h.controlFrames().map { it.second }
        // 第 1 个 marker 只累计，第 2 个才触发重识别（避开 MIB3 的一次探测重发）
        h.link.onCarBytes(Iap2LinkEngine.MARKER)
        assertFalse(h.logs.any { it.contains("CT5 会话内 marker 重识别") })
        h.link.onCarBytes(Iap2LinkEngine.MARKER)
        assertTrue(h.logs.any { it.contains("CT5 会话内 marker 重识别 #1") })
        carRestartAndNegotiate(h)
        val addedIds = h.controlFrames().map { it.second }.drop(startIds.size)
        assertTrue(
            "重识别后必须重新 0x1D00 StartIdentification added=$addedIds logs=${h.logs.takeLast(20)}",
            addedIds.contains(0x1D00),
        )
    }

    @Test
    fun markerAfterCompletedSessionIsOnlyCountedWhenDisabled() {
        val h = completedSession(enabled = false)
        val startCount = h.controlFrames().size
        repeat(4) { h.link.onCarBytes(Iap2LinkEngine.MARKER) }
        assertFalse(h.logs.any { it.contains("CT5 会话内 marker 重识别") })
        assertEquals(startCount, h.controlFrames().size)
    }

    @Test
    fun sessionRestartsAreCappedPerAirPlaySession() {
        val h = completedSession(enabled = true)
        repeat(2) {
            h.link.onCarBytes(Iap2LinkEngine.MARKER)
            h.link.onCarBytes(Iap2LinkEngine.MARKER)
            carRestartAndNegotiate(h)
            // 重新跑完 identification/MFi/突发，才能进入下一轮会话完成态
            h.carSends(0x1D01)
            h.carSends(0xAA01, Iap2Csm.param(0, ByteArray(642)))
            h.carSends(0xAA03, Iap2Csm.param(0, ByteArray(96)))
        }
        assertTrue(h.logs.any { it.contains("CT5 会话内 marker 重识别 #1") })
        assertTrue(h.logs.any { it.contains("CT5 会话内 marker 重识别 #2") })
        val startCount = h.controlFrames().size
        repeat(4) { h.link.onCarBytes(Iap2LinkEngine.MARKER) }
        assertFalse("超过上限后不得无限重协商", h.logs.any { it.contains("重识别 #3") })
        assertTrue(h.logs.any { it.contains("已达上限") })
        assertEquals(startCount, h.controlFrames().size)
    }

    @Test
    fun spacedMarkersDoNotAccumulateAcrossGap() {
        val h = completedSession(enabled = true)
        h.link.onCarBytes(Iap2LinkEngine.MARKER)
        h.advanceClock(VirtualIap2Link.SESSION_MARKER_GAP_MILLIS + 1)
        h.link.onCarBytes(Iap2LinkEngine.MARKER)
        assertFalse("间隔超过 3s 的 marker 应重新计数", h.logs.any { it.contains("CT5 会话内 marker 重识别") })
    }
}
