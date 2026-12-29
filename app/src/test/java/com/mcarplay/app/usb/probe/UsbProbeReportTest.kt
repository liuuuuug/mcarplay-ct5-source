package com.mcarplay.app.usb.probe

import com.mcarplay.app.iap2.Iap2Csm
import com.mcarplay.app.iap2.Iap2MessageIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AirPlayInfoProbeTest {
    @Test
    fun fromMapExtractsDisplayGeometryAndHidCounts() {
        val root =
            mapOf<String, Any?>(
                "displays" to
                    listOf(
                        mapOf<String, Any?>(
                            "widthPixels" to 1896L,
                            "heightPixels" to 554L,
                            "type" to 110L,
                            "viewAreas" to listOf(mapOf<String, Any?>("safeArea" to mapOf<String, Any?>("drawUIOutsideSafeArea" to true))),
                        ),
                    ),
                "hidDevices" to
                    listOf(
                        mapOf<String, Any?>("uuid" to "0", "hidDescriptor" to ByteArray(32)),
                        mapOf<String, Any?>("uuid" to "1", "hidDescriptor" to ByteArray(16)),
                    ),
            )
        val facts = AirPlayInfoProbe.fromMap(root)
        assertEquals(1896, facts!!.displayWidth)
        assertEquals(554, facts.displayHeight)
        assertEquals(110, facts.displayType)
        assertTrue(facts.hasSafeArea)
        assertTrue(facts.hasViewAreas)
        assertEquals(2, facts.hidDeviceCount)
        assertEquals(2, facts.hidDescriptorCount)
        assertTrue(facts.hasHidDescriptor)
        assertTrue(facts.topLevelKeys.contains("displays"))
    }

    @Test
    fun nullRootReturnsNull() {
        assertEquals(null, AirPlayInfoProbe.fromMap(null))
    }

    @Test
    fun emptyMapIsStillAValidButEmptyFact() {
        val facts = AirPlayInfoProbe.fromMap(emptyMap<String, Any?>())
        assertFalse(facts!!.hasHidDescriptor)
        assertEquals(0, facts.hidDescriptorCount)
    }
}

class UsbProbeReportTest {
    private fun snapshot(): UsbProbeSnapshot {
        val device =
            UsbDeviceFacts(
                vendorId = 0x05AC,
                productId = 0x12A8,
                manufacturer = "Apple Inc.",
                product = "iPhone",
                serialNumber = "SERIAL-DO-NOT-EXPORT",
                aoaProtocolVersion = 2,
                rawDeviceDescriptorHex = "12 01 00 02",
                interfaces =
                    listOf(
                        UsbInterfaceFacts(
                            id = 0,
                            interfaceClass = 0xFF,
                            interfaceSubclass = 0xF0,
                            interfaceProtocol = 0,
                            endpoints = listOf(UsbEndpointFacts(0x81, 2), UsbEndpointFacts(0x02, 2)),
                        ),
                        UsbInterfaceFacts(
                            id = 1,
                            interfaceClass = 0x03,
                            interfaceSubclass = 0,
                            interfaceProtocol = 0,
                            extraDescriptor = byteArrayOf(0x05, 0x0D, 0x09),
                        ),
                    ),
            )
        val frames =
            Iap2ProbeDecoder.decode(
                Iap2Csm.encode(
                    Iap2MessageIds.IDENTIFICATION_INFORMATION,
                    Iap2Csm.string(1, "A2LL") + Iap2Csm.string(2, "General Motors"),
                ) +
                    Iap2Csm.encode(
                        Iap2MessageIds.ACCESSORY_WIFI_CONFIGURATION,
                        Iap2Csm.string(1, "GM-HOTSPOT") + Iap2Csm.string(2, "cleartext-psk"),
                    ),
            )
        return UsbProbeSnapshot(
            device = device,
            frames = frames,
            info = AirPlayInfoFacts(displayWidth = 1896, displayHeight = 554, hidDescriptorCount = 1, hidCoordinateMaxX = 3600),
            runLog = listOf("getDeviceList 返回 1 个设备", "AOA GET_PROTOCOL 版本=2"),
            timestampLabel = "2026-12-25 12:00:00",
        )
    }

    @Test
    fun reportContainsAllSevenSections() {
        val report = UsbProbeReport.render(snapshot())
        for (
        title in
        listOf(
            "一、USB 连接角色与设备",
            "二、接口语义",
            "三、iAP2 抓帧",
            "四、/info",
            "五、桥接需要的信息核对表",
            "六、下一步",
            "七、原始证据",
            "局限与边界",
        )
        ) {
            assertTrue("缺少章节 $title", report.contains(title))
        }
        assertTrue(report.contains("AOA GET_PROTOCOL: 版本 2"))
        assertTrue(report.contains("iAP2 over USB"))
        assertTrue(report.contains("HID 类接口"))
        assertTrue(report.contains("0x1D01 IdentificationInformation"))
        assertTrue(report.contains("统计: 已抓到"))
    }

    @Test
    fun reportNeverLeaksSecrets() {
        val report = UsbProbeReport.render(snapshot())
        assertFalse(report.contains("cleartext-psk"))
        assertFalse(report.contains("SERIAL-DO-NOT-EXPORT"))
        assertTrue(report.contains("serial="))
        assertTrue(report.contains("凭据"))
    }

    @Test
    fun emptySnapshotRendersBoundaryExplanation() {
        val report = UsbProbeReport.render(UsbProbeSnapshot())
        assertTrue(report.contains("未枚举到 USB 设备"))
        assertTrue(report.contains("车机作为 USB 主机时不会把 0x1D01/0x4301 发到手机侧"))
        assertTrue(report.contains("需要 root/USB gadget"))
        assertTrue(report.contains("统计: 已抓到 0"))
    }
}
