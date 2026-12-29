package com.mcarplay.app.compat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** CT5 A2LL 独立时序、阶段划分与单变量 SETUP 实验策略的回归测试。 */
class Ct5Iap2TimingTest {
    @Test
    fun ct5IdentityUsesDedicatedTimelineAndAlwaysSendsWirelessUpdate() {
        assertTrue(Ct5Iap2Timing.isCt5A2LL("General Motors", "A2LL"))
        assertTrue(Ct5Iap2Timing.skipStartHidWait("General Motors", "A2LL"))
        // 0x1D01 可收清单确实没有 0x4E0D，但不得据此抑制设备状态问候。
        assertTrue(
            Ct5Iap2Timing.sendWirelessCarPlayUpdate(
                "General Motors",
                "A2LL",
                setOf(0x4300, 0x4E09, 0x4E0A, 0x4E0B, 0x4E0C),
            ),
        )
    }

    @Test
    fun otherReceiversKeepOriginalStartHidWait() {
        assertFalse(Ct5Iap2Timing.isCt5A2LL("BMW", "iD9"))
        assertFalse(Ct5Iap2Timing.skipStartHidWait("BMW", "iD9"))
        assertFalse(Ct5Iap2Timing.isCt5A2LL("General Motors", "Anypoint"))
        assertTrue(Ct5Iap2Timing.sendWirelessCarPlayUpdate("BMW", "iD9", emptySet()))
    }

    @Test
    fun allSixPhasesHaveDistinctLogLabels() {
        val labels =
            Ct5Iap2Timing.Phase.entries.map {
                Ct5Iap2Timing.phaseLine(it, "detail")
            }
        assertEquals(6, labels.toSet().size)
        assertTrue(labels[0].startsWith("CT5-PHASE: ENDPOINT_PENDING "))
        assertTrue(Ct5Iap2Timing.phaseLine(Ct5Iap2Timing.Phase.WIFI_CONNECTING, "x").contains("WIFI_CONNECTING"))
        assertTrue(Ct5Iap2Timing.phaseLine(Ct5Iap2Timing.Phase.AIRPLAY_DISCOVERING, "x").contains("AIRPLAY_DISCOVERING"))
        assertTrue(Ct5Iap2Timing.phaseLine(Ct5Iap2Timing.Phase.PAIRING, "x").contains("PAIRING"))
        assertTrue(Ct5Iap2Timing.phaseLine(Ct5Iap2Timing.Phase.SETUP_FAILED, "x").contains("SETUP_FAILED"))
        assertTrue(Ct5Iap2Timing.phaseLine(Ct5Iap2Timing.Phase.STREAMING, "x").contains("STREAMING"))
    }

    @Test
    fun gateway7000FallbackIsNeverAVerifiedEndpoint() {
        assertTrue(Ct5Iap2Timing.isUnverifiedGatewayFallback(portIsFallback = true, airPlayPort = 7000))
        assertFalse(Ct5Iap2Timing.isUnverifiedGatewayFallback(portIsFallback = false, airPlayPort = 7000))
        assertFalse(Ct5Iap2Timing.isUnverifiedGatewayFallback(portIsFallback = true, airPlayPort = 49152))
    }

    @Test
    fun videoOnlyProbeRemovesAudioAndBufferedCapabilities() {
        val all =
            listOf(
                "uiContext",
                "viewAreas",
                "videoPlayback",
                "mainBuffered",
                "hevc",
                "altScreen",
                "enhancedSiri",
                "iAPChannel",
            )
        val videoOnly = Ct5Iap2Timing.videoOnlyFeatures(all)
        assertEquals(listOf("uiContext", "viewAreas", "videoPlayback"), videoOnly)
        assertFalse("mainBuffered" in videoOnly)
        assertFalse("hevc" in videoOnly)
        assertFalse("iAPChannel" in videoOnly)
        assertEquals(listOf("uiContext", "viewAreas", "videoPlayback"), Ct5Iap2Timing.minimalVideoFeatures(all))
    }

    @Test
    fun currentSetupProbeReflectsActualVariablesInsteadOfFixedStart() {
        assertEquals(
            Ct5Iap2Timing.SetupProbeStep.VIDEO_ONLY,
            Ct5Iap2Timing.currentSetupProbe(videoOnly = false, wifiMacResolved = true),
        )
        assertEquals(
            Ct5Iap2Timing.SetupProbeStep.REAL_WIFI_MAC,
            Ct5Iap2Timing.currentSetupProbe(videoOnly = true, wifiMacResolved = false),
        )
        assertEquals(
            Ct5Iap2Timing.SetupProbeStep.FEATURE_NARROWING,
            Ct5Iap2Timing.currentSetupProbe(videoOnly = true, wifiMacResolved = true),
        )
        // 已解析真实 MAC 且开启视频单流时，500 不应再误导去改 MAC。
        assertEquals(
            Ct5Iap2Timing.SetupProbeStep.FEATURE_NARROWING,
            Ct5Iap2Timing.nextSetupProbe(
                Ct5Iap2Timing.currentSetupProbe(videoOnly = true, wifiMacResolved = true),
                500,
            ),
        )
    }

    @Test
    fun setupProbeAdvancesOneVariableAtATimeAndStopsOn200() {
        assertEquals(500, Ct5Iap2Timing.statusCodeOf("RTSP/1.0 500 Internal Server Error"))
        assertEquals(200, Ct5Iap2Timing.statusCodeOf("RTSP/1.0 200 OK"))
        assertEquals(403, Ct5Iap2Timing.statusCodeOf("RTSP/1.0 403 Forbidden"))
        assertEquals(-1, Ct5Iap2Timing.statusCodeOf("no status"))
        assertEquals(
            Ct5Iap2Timing.SetupProbeStep.REAL_WIFI_MAC,
            Ct5Iap2Timing.nextSetupProbe(Ct5Iap2Timing.SetupProbeStep.VIDEO_ONLY, 500),
        )
        assertEquals(
            Ct5Iap2Timing.SetupProbeStep.FEATURE_NARROWING,
            Ct5Iap2Timing.nextSetupProbe(Ct5Iap2Timing.SetupProbeStep.REAL_WIFI_MAC, 500),
        )
        assertEquals(
            Ct5Iap2Timing.SetupProbeStep.DONE,
            Ct5Iap2Timing.nextSetupProbe(Ct5Iap2Timing.SetupProbeStep.VIDEO_ONLY, 200),
        )
    }
}
