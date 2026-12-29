package com.mcarplay.app.transport

import com.mcarplay.app.iap2.Iap2LinkEngine
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Iap2LinkChannelRestartTest {
    @Test(timeout = 5_000)
    fun bluetoothResponderClosesWhenPeerLeavesBeforeSyn() {
        val pair = InMemoryStreamPair()
        Iap2LinkChannel(pair.sideA, role = Iap2LinkChannel.Role.RESPONDER).use { phone ->
            val marker = Iap2LinkEngine.MARKER
            pair.sideB.write(marker)
            val reply = ByteArray(128)
            val size = pair.sideB.read(reply)
            assertEquals(marker.size, size)
            assertArrayEquals(marker, reply.copyOf(size))
            assertFalse(phone.awaitReady(0))

            pair.sideB.close()
            assertTrue(phone.awaitTerminated(1_000))
            assertFalse(phone.awaitReady(0))
        }
    }

    @Test
    fun newSynRebuildsTheLinkInsteadOfClosingIt() {
        val pair = InMemoryStreamPair()
        val phoneChannel = Iap2LinkChannel(pair.sideA, name = "phone-restart")
        val accessoryChannel = Iap2LinkChannel(pair.sideB, name = "accessory-restart")
        try {
            assertTrue(phoneChannel.awaitReady(5_000))
            assertTrue(accessoryChannel.awaitReady(5_000))
            // 链路先承载一条控制消息：此后的新 SYN 不再可能只是协商期重试。
            assertTrue(phoneChannel.sendControl(byteArrayOf(9, 9, 9)))
            assertNotNull("控制消息应先送达", accessoryChannel.recvControl(2_000))

            // 2026-12-29 实车复测后 redesign：车机用新 SYN 重开链路时一律重建闭环，
            // 不再关闭旧链路——CT5 die 会使 0x4301 永不到达。对齐 DroidCar。
            pair.sideB.write(synFrame(peerSequence = 161))

            assertFalse("新 SYN 不得关闭链路", phoneChannel.awaitTerminated(300))
            assertTrue("重建后链路仍可发送", phoneChannel.sendControl(byteArrayOf(1, 2, 3)))
        } finally {
            phoneChannel.close()
            accessoryChannel.close()
        }
    }

    /** Construct a marker + SYN frame with a changed sequence and repaired header checksum. */
    private fun synFrame(peerSequence: Int): ByteArray {
        val template = Iap2LinkEngine()
        template.start(0)
        val raw = template.takeOutput()
        val synOffset = Iap2LinkEngine.MARKER.size
        raw[synOffset + 5] = peerSequence.toByte()
        var sum = 0
        for (index in synOffset until synOffset + 8) sum += raw[index].toInt() and 0xFF
        raw[synOffset + 8] = (-sum and 0xFF).toByte()
        return raw
    }
}
