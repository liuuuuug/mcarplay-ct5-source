package com.mcarplay.app.usb.probe

import com.mcarplay.app.iap2.Iap2Csm
import com.mcarplay.app.iap2.Iap2MessageIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BridgeRequirementChecklistTest {
    private fun ct5Frames(): List<Iap2ProbeFrame> =
        Iap2ProbeDecoder.decode(
            Iap2Csm.encode(
                Iap2MessageIds.IDENTIFICATION_INFORMATION,
                Iap2Csm.string(0, "CT5") +
                    Iap2Csm.string(1, "A2LL") +
                    Iap2Csm.string(2, "General Motors") +
                    Iap2Csm.u16List(6, intArrayOf(0x4301)) +
                    Iap2Csm.u16List(7, intArrayOf(0x4300, 0x5702)),
            ),
        )

    private fun iap2Device(): UsbDeviceFacts =
        UsbDeviceFacts(
            vendorId = 0x05AC,
            productId = 0x12A8,
            interfaces =
                listOf(
                    UsbInterfaceFacts(
                        id = 0,
                        interfaceClass = 0xFF,
                        interfaceSubclass = 0xF0,
                        interfaceProtocol = 0,
                        endpoints =
                            listOf(
                                UsbEndpointFacts(0x81, 2),
                                UsbEndpointFacts(0x02, 2),
                            ),
                    ),
                ),
        )

    @Test
    fun emptyProbeStillProducesFullChecklist() {
        val items = BridgeRequirementChecklist.build(null, emptyList(), null)
        assertEquals(13, items.size)
        assertEquals(items.size, BridgeRequirementChecklist.missingCount(items) + items.count { it.status == RequirementStatus.INFERRED })
        assertEquals(0, BridgeRequirementChecklist.capturedCount(items))
        assertTrue(items.all { it.usedBy.isNotBlank() && it.source.isNotBlank() && it.fallback.isNotBlank() })
        assertEquals("IDENTITY", items.first().key)
    }

    @Test
    fun ct5IdentificationFillsIdentityAndBothLists() {
        val items = BridgeRequirementChecklist.build(iap2Device(), ct5Frames(), null).associateBy { it.key }
        assertEquals(RequirementStatus.CAPTURED, items["IDENTITY"]!!.status)
        assertTrue(items["IDENTITY"]!!.value.contains("General Motors"))
        assertEquals(RequirementStatus.CAPTURED, items["IAP2_SEND_LIST"]!!.status)
        assertTrue(items["IAP2_SEND_LIST"]!!.value.contains("0x4301"))
        assertEquals(RequirementStatus.CAPTURED, items["IAP2_RECV_LIST"]!!.status)
        assertTrue(items["IAP2_RECV_LIST"]!!.value.contains("0x4E0D") || items["IAP2_RECV_LIST"]!!.value.contains("0x4300"))
        assertEquals(RequirementStatus.INFERRED, items["CT5_BURST_POLICY"]!!.status)
        assertTrue(items["CT5_BURST_POLICY"]!!.value.contains("0xFFF0"))
        assertEquals(RequirementStatus.CAPTURED, items["USB_IAP2"]!!.status)
    }

    @Test
    fun startSessionMarksAirplayAndCredentialsCaptured() {
        val frames =
            ct5Frames() +
                Iap2ProbeDecoder.decode(
                    Iap2Csm.encode(
                        Iap2MessageIds.CARPLAY_START_SESSION,
                        Iap2Csm.group(1, Iap2Csm.string(0, "HOTSPOT"), Iap2Csm.string(1, "psk")) + Iap2Csm.u16(2, 7000),
                    ),
                )
        val items = BridgeRequirementChecklist.build(iap2Device(), frames, null).associateBy { it.key }
        assertEquals(RequirementStatus.CAPTURED, items["WIFI_CREDENTIALS"]!!.status)
        assertEquals(RequirementStatus.CAPTURED, items["AIRPLAY_ENDPOINT"]!!.status)
        assertFalse(items["WIFI_CREDENTIALS"]!!.value.contains("HOTSPOT"))
    }

    @Test
    fun infoFactsFillHidAndDisplayGeometry() {
        val info =
            AirPlayInfoFacts(
                displayWidth = 1896,
                displayHeight = 554,
                displayType = 110,
                hasSafeArea = true,
                hidDescriptorCount = 1,
                hidCoordinateMaxX = 3600,
                hidCoordinateMaxY = 1000,
            )
        val items = BridgeRequirementChecklist.build(iap2Device(), ct5Frames(), info).associateBy { it.key }
        assertEquals(RequirementStatus.CAPTURED, items["HID_DESCRIPTOR"]!!.status)
        assertTrue(items["HID_DESCRIPTOR"]!!.value.contains("3600"))
        assertEquals(RequirementStatus.CAPTURED, items["DISPLAY_GEOMETRY"]!!.status)
        assertTrue(items["DISPLAY_GEOMETRY"]!!.value.contains("1896×554"))
    }

    @Test
    fun carlifeTouchItemListsAllSevenPorts() {
        val item = BridgeRequirementChecklist.build(null, emptyList(), null).single { it.key == "CARLIFE_TOUCH" }
        assertTrue(item.value.contains("9340"))
        assertTrue(item.value.contains("7240"))
        assertTrue(item.value.contains("9440"))
        assertTrue(item.value.contains("425985"))
    }

    @Test
    fun nextStepsAreActionableForEmptyAndMediaOnlyProbes() {
        val empty = BridgeRequirementChecklist.nextSteps(null, emptyList(), null)
        assertTrue(empty.any { it.contains("数据线") })
        assertTrue(empty.any { it.contains("ep0") || it.contains("iAP2") })
        val media =
            UsbDeviceFacts(
                vendorId = 1,
                productId = 2,
                interfaces = listOf(UsbInterfaceFacts(0, 0x08, 0x06)),
            )
        val steps = BridgeRequirementChecklist.nextSteps(media, emptyList(), null)
        assertTrue(steps.any { it.contains("MTP") })
        assertTrue(steps.any { it.contains("HID") })
        assertTrue(steps.last().contains("诊断报告"))
    }
}
