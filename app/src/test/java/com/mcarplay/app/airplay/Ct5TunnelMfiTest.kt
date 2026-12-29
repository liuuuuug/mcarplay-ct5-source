package com.mcarplay.app.airplay

import com.mcarplay.app.iap2.Iap2Csm
import com.mcarplay.app.iap2.Iap2LinkEngine
import com.mcarplay.app.iap2.ReceiverProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * CT5 / GM A2LL WiFi 控制通道的 MFi 认证闭环。
 *
 * 现场证据（ct5-lab-20261229-175615-7557a5、180021-e28c44）：
 * 沿用蓝牙 RFCOMM 0xAA03 证据跳过隧道 MFi 挑战、不发 0xAA05 时，
 * 车机全程不下发 0x4157/0x4154/0x4170 订阅，约 30s 后 peer_fin。
 * DroidCar 对同一车机在 WiFi 侧完整跑 0xAA02→0xAA03→0xAA05 后会话持续。
 *
 * 本测试保证 CT5 必须走真实挑战，且不影响非 CT5 车机既有的 RFCOMM 证据沿用路径。
 */
class Ct5TunnelMfiTest {
    private fun setup(
        ct5: Boolean,
        inheritFromRfcomm: Boolean = true,
    ): VirtualIap2LinkTest.Harness {
        val h = VirtualIap2LinkTest.Harness()
        h.link.setGeneration(ReceiverProfile.LinkGeneration.EVENT_LINK)
        h.link.ct5DeviceStateBurst = ct5
        h.link.requireMfiResponse = true
        h.link.inheritMfiFromRfcomm = { inheritFromRfcomm }
        h.link.armMib3()
        h.car.start(0)
        h.exchangeUntilNormal()
        assertEquals(Iap2LinkEngine.State.NORMAL, h.car.state)
        assertTrue(h.controlFrames().map { it.second }.contains(0x1D00))
        assertEquals(listOf(0x1D02, 0xAA00), h.carSends(0x1D01, Iap2Csm.string(0, "ConfigCapableCar")))
        assertEquals(listOf(0xAA00), h.carSends(0xAA06, Iap2Csm.string(0, "serial")))
        return h
    }

    @Test
    fun ct5CertificateStartsRealChallengeAndOnlyAcceptsRealSignature() {
        val h = setup(ct5 = true)
        val onCertificate = h.carSends(0xAA01, Iap2Csm.param(0, ByteArray(612)))
        assertTrue("必须先发真实 0xAA02 挑战，实际=$onCertificate logs=${h.logs.takeLast(12)}", onCertificate.contains(0xAA02))
        assertEquals(listOf(20), h.challengeLengths())
        assertFalse("CT5 不得沿用 RFCOMM 证据跳过挑战", h.logs.any { it.contains("跳过无应答挑战") })
        assertFalse("未收到真实 0xAA03 前不得发 0xAA05", h.controlFrames().map { it.second }.contains(0xAA05))
        assertFalse("未收到真实 0xAA03 前不得发突发", h.logs.any { it.contains("MIB3 突发已发") })
        assertFalse("未收到真实 0xAA03 前不得自报 WIFI_IAP_MFI_CONFIRMED", h.logs.any { it.contains("WIFI_IAP_MFI_CONFIRMED") })

        val onSignature = h.carSends(0xAA03, Iap2Csm.param(0, ByteArray(96)))
        assertTrue("收到真实 0xAA03 后才发 0xAA05，实际=$onSignature", onSignature.contains(0xAA05))
        assertTrue("必须记录 WIFI_IAP_MFI_CONFIRMED", h.logs.any { it.contains("WIFI_IAP_MFI_CONFIRMED") })
        assertTrue(h.logs.any { it.contains("MIB3 突发已发") })
    }

    @Test
    fun ct5WifiSilentChallengesNeverInheritRfcommEvidenceOrBurst() {
        val h = setup(ct5 = true, inheritFromRfcomm = true)
        assertEquals(listOf(0xAA02), h.carSends(0xAA01, Iap2Csm.param(0, ByteArray(612))))
        assertTrue("RFCOMM 证据应仅作诊断留痕", h.logs.any { it.contains("RFCOMM_MFI_CONFIRMED") })

        // 依次耗尽 20B / 32B / 16B 三档静默窗口（6s / 3s / 3s）
        h.advanceClock(6_001)
        h.exchange()
        h.advanceClock(3_001)
        h.exchange()
        h.advanceClock(3_001)
        h.exchange()

        assertTrue("必须记录 WIFI_IAP_MFI_SILENT", h.logs.any { it.contains("WIFI_IAP_MFI_SILENT") })
        assertFalse("不得自报 WIFI_IAP_MFI_CONFIRMED", h.logs.any { it.contains("WIFI_IAP_MFI_CONFIRMED") })
        assertFalse("无本链路 0xAA03 不得发 0xAA05", h.controlFrames().map { it.second }.contains(0xAA05))
        assertFalse("无本链路 0xAA03 不得发 0x4E0C", h.controlFrames().map { it.second }.contains(0x4E0C))
        assertFalse("不得发起认证后 MIB3 突发", h.logs.any { it.contains("MIB3 突发已发") })
    }

    @Test
    fun nonCt5StillInheritsRfcommEvidenceWhenConfigured() {
        val h = setup(ct5 = false, inheritFromRfcomm = true)
        val onCertificate = h.carSends(0xAA01, Iap2Csm.param(0, ByteArray(642)))
        assertFalse("非 CT5 仍沿用既有跳过策略", onCertificate.contains(0xAA02))
        assertTrue(onCertificate.contains(0x4E0C))
        assertTrue(h.logs.any { it.contains("沿用 RFCOMM 0xaa03 已确认认证") })
        assertFalse(h.controlFrames().map { it.second }.contains(0xAA05))
    }
}
