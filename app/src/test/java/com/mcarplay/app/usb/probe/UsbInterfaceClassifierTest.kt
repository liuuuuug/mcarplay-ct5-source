package com.mcarplay.app.usb.probe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UsbInterfaceClassifierTest {
    private fun bulkPair(
        id: Int,
        cls: Int,
        sub: Int,
        proto: Int = 0,
        name: String? = null,
    ) = UsbInterfaceFacts(
        id = id,
        interfaceClass = cls,
        interfaceSubclass = sub,
        interfaceProtocol = proto,
        name = name,
        endpoints =
            listOf(
                UsbEndpointFacts(address = 0x81, type = 2, maxPacketSize = 512),
                UsbEndpointFacts(address = 0x02, type = 2, maxPacketSize = 512),
            ),
    )

    @Test
    fun iap2VendorInterfaceRequiresVendorClassSubclassAndBulkPair() {
        val iap = bulkPair(0, 0xFF, 0xF0, 0x00, "iAP Interface")
        assertEquals(InterfaceRole.IAP2_OVER_USB, UsbInterfaceClassifier.classify(iap))
        assertFalse(UsbInterfaceClassifier.classify(iap.copy(endpoints = iap.endpoints.drop(1))) == InterfaceRole.IAP2_OVER_USB)
        assertEquals(InterfaceRole.VENDOR_UNKNOWN, UsbInterfaceClassifier.classify(bulkPair(1, 0xFF, 0x00)))
    }

    @Test
    fun ncmControlAndDataAreRecognizedAsUsbNetwork() {
        val control = bulkPair(0, 0x02, 0x0D).copy(endpoints = emptyList())
        val data = bulkPair(1, 0x0A, 0x00)
        val device =
            UsbDeviceFacts(vendorId = 0x05AC, productId = 0x12A8, interfaces = listOf(control, data))
        val roles = UsbInterfaceClassifier.classifyAll(device).map { it.first }
        assertEquals(InterfaceRole.CDC_NCM_CONTROL, roles[0])
        assertEquals(InterfaceRole.CDC_NCM_DATA, roles[1])
        val caps = UsbInterfaceClassifier.capabilities(device)
        assertTrue(caps.anyNetwork)
        assertTrue(caps.ncmNetwork)
        assertTrue(caps.appleIdentity)
        assertFalse(caps.mediaOnly)
    }

    @Test
    fun accessoryProductAndRoleDriveAoaClassification() {
        assertTrue(UsbInterfaceClassifier.isAccessoryProduct(0x18D1, 0x2D00))
        assertTrue(UsbInterfaceClassifier.isAccessoryProduct(0x18D1, 0x2D01))
        assertFalse(UsbInterfaceClassifier.isAccessoryProduct(0x05AC, 0x12A8))
        val device =
            UsbDeviceFacts(
                vendorId = 0x18D1,
                productId = 0x2D00,
                role = UsbLinkRole.ACCESSORY_MODE,
                interfaces = listOf(bulkPair(0, 0xFF, 0xFF, 0x00)),
            )
        assertEquals(InterfaceRole.AOA_ACCESSORY, UsbInterfaceClassifier.classifyAll(device).single().first)
        assertTrue(UsbInterfaceClassifier.capabilities(device).aoaAccessory)
        assertEquals("Google Inc.（AOA 配件模式）", UsbInterfaceClassifier.vendorName(0x18D1))
    }

    @Test
    fun hidAndMediaOnlyAreDistinguished() {
        val hid =
            bulkPair(0, 0x03, 0x00).copy(
                endpoints = listOf(UsbEndpointFacts(address = 0x81, type = 3, maxPacketSize = 64)),
            )
        assertEquals(InterfaceRole.HID, UsbInterfaceClassifier.classify(hid))
        val media = UsbDeviceFacts(vendorId = 1, productId = 2, interfaces = listOf(bulkPair(0, 0x08, 0x06)))
        assertTrue(UsbInterfaceClassifier.capabilities(media).mediaOnly)
        assertFalse(UsbInterfaceClassifier.capabilities(media).hidInterface)
        assertTrue(UsbInterfaceClassifier.capabilities(UsbDeviceFacts(1, 2, interfaces = listOf(hid))).hidInterface)
    }

    @Test
    fun describeInterfaceIncludesClassLabelAndEndpoints() {
        val described = UsbInterfaceClassifier.describeInterface(InterfaceRole.IAP2_OVER_USB, bulkPair(3, 0xFF, 0xF0, name = "iAP"))
        assertTrue(described.contains("iface#3"))
        assertTrue(described.contains("0xFF/0xF0/0x00"))
        assertTrue(described.contains("IN-批量(512)"))
        assertTrue(described.contains("name=iAP"))
    }

    @Test
    fun nullDeviceHasNoCapabilities() {
        val caps = UsbInterfaceClassifier.capabilities(null)
        assertFalse(caps.anyNetwork)
        assertEquals("未发现桥接相关接口", caps.summary)
    }
}
