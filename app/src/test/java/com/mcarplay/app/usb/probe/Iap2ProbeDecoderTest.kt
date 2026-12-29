package com.mcarplay.app.usb.probe

import com.mcarplay.app.iap2.Iap2Csm
import com.mcarplay.app.iap2.Iap2MessageIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Iap2ProbeDecoderTest {
    private fun identificationFrame(): ByteArray =
        Iap2Csm.encode(
            Iap2MessageIds.IDENTIFICATION_INFORMATION,
            Iap2Csm.string(0, "CT5") +
                Iap2Csm.string(1, "A2LL") +
                Iap2Csm.string(2, "General Motors") +
                Iap2Csm.string(3, "SERIAL-123") +
                Iap2Csm.u16List(6, intArrayOf(0x4301, 0x6800, 0x5703)) +
                Iap2Csm.u16List(7, intArrayOf(0x4300, 0x5702, 0x4E0D)),
        )

    private fun credentialFrame(): ByteArray =
        Iap2Csm.encode(
            Iap2MessageIds.ACCESSORY_WIFI_CONFIGURATION,
            Iap2Csm.string(1, "GM-CAR-HOTSPOT") +
                Iap2Csm.string(2, "super-secret-psk") +
                Iap2Csm.u8(4, 36),
        )

    @Test
    fun decodeHandlesFragmentedAndConcatenatedFrames() {
        val a = identificationFrame()
        val b = credentialFrame()
        val frames = Iap2ProbeDecoder.decode(listOf(a.copyOfRange(0, 5), a.copyOfRange(5, a.size) + b))
        assertEquals(2, frames.size)
        assertEquals(Iap2MessageIds.IDENTIFICATION_INFORMATION, frames[0].messageId)
        assertEquals("IdentificationInformation", frames[0].name)
        assertEquals("AccessoryWiFiConfiguration", frames[1].name)
    }

    @Test
    fun shapeNeverCarriesParameterValues() {
        val frame = identificationFrame()
        val shape = Iap2ProbeDecoder.shape(frame.copyOfRange(6, frame.size))
        assertTrue(shape.startsWith("#0("))
        assertFalse(shape.contains("General Motors"))
        assertFalse(shape.contains("A2LL"))
    }

    @Test
    fun identificationExtractsIdentityAndBothMessageLists() {
        val id = Iap2ProbeDecoder.identification(Iap2ProbeDecoder.decode(identificationFrame()))
        assertNotNull(id)
        assertEquals("CT5", id!!.name)
        assertEquals("A2LL", id.model)
        assertEquals("General Motors", id.manufacturer)
        assertTrue(id.sendListDeclared)
        assertTrue(id.receiveListDeclared)
        assertEquals(setOf(0x4301, 0x6800, 0x5703), id.accessorySendIds)
        assertEquals(setOf(0x4300, 0x5702, 0x4E0D), id.accessoryReceiveIds)
        assertEquals("0x4300 0x4E0D 0x5702", Iap2ProbeDecoder.hexIds(id.accessoryReceiveIds))
        assertTrue(id.identityText.contains("General Motors"))
    }

    @Test
    fun identificationIsNullWithoutTheMessage() {
        assertNull(Iap2ProbeDecoder.identification(emptyList()))
        val noList = Iap2ProbeDecoder.decode(Iap2Csm.encode(Iap2MessageIds.IDENTIFICATION_INFORMATION, Iap2Csm.string(0, "X")))
        val id = Iap2ProbeDecoder.identification(noList)
        assertFalse(id!!.sendListDeclared)
        assertFalse(id.receiveListDeclared)
        assertTrue(id.accessorySendIds.isEmpty())
    }

    @Test
    fun credentialsRecordPresenceOnlyNeverTheSecret() {
        val credentials = Iap2ProbeDecoder.credentials(Iap2ProbeDecoder.decode(credentialFrame()))
        assertNotNull(credentials)
        assertEquals(Iap2MessageIds.ACCESSORY_WIFI_CONFIGURATION, credentials!!.sourceMessageId)
        assertTrue(credentials.ssidPresent)
        assertTrue(credentials.passphrasePresent)
        assertTrue(credentials.channelPresent)
        assertFalse(credentials.fieldShapes.contains("super-secret-psk"))
        assertFalse(credentials.fieldShapes.contains("GM-CAR-HOTSPOT"))
    }

    @Test
    fun startSessionGroupIsExpandedOneLevelWithoutValues() {
        val body =
            Iap2Csm.param(
                1,
                Iap2Csm.string(0, "GM-CAR-HOTSPOT") + Iap2Csm.string(1, "psk-value") + Iap2Csm.u16(2, 7000),
            ) + Iap2Csm.u16(2, 7000)
        val credentials = Iap2ProbeDecoder.credentials(Iap2ProbeDecoder.decode(Iap2Csm.encode(Iap2MessageIds.CARPLAY_START_SESSION, body)))
        assertNotNull(credentials)
        assertEquals(Iap2MessageIds.CARPLAY_START_SESSION, credentials!!.sourceMessageId)
        assertTrue(credentials.fieldShapes.contains("[group1:"))
        assertFalse(credentials.fieldShapes.contains("GM-CAR-HOTSPOT"))
    }

    @Test
    fun malformedParamsDoNotThrow() {
        val frames = Iap2ProbeDecoder.decode(Iap2Csm.encode(0x1D01, byteArrayOf(0x00, 0x03, 0x00, 0x06, 0x01)))
        assertEquals(1, frames.size)
        assertNotNull(Iap2ProbeDecoder.identification(frames))
    }

    @Test
    fun messageIdsAreCollected() {
        val frames = Iap2ProbeDecoder.decode(identificationFrame() + credentialFrame())
        assertEquals(setOf(0x1D01, 0x5703), Iap2ProbeDecoder.messageIds(frames))
    }
}
