package com.mcarplay.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceIdentityTest {
    @Test
    fun normalizesCommonSeparatorsToUpperColonForm() {
        listOf("ac:c1:ee:12:34:56", "AC-C1-EE-12-34-56", "acc1ee123456", " AC C1 EE 12 34 56 ").forEach {
            assertEquals("AC:C1:EE:12:34:56", DeviceIdentity.normalizeMac(it))
        }
    }

    @Test
    fun rejectsPlaceholderRandomMulticastAndMalformedAddresses() {
        listOf(
            DeviceIdentity.PLACEHOLDER_MAC,
            "00:00:00:00:00:00",
            "FF:FF:FF:FF:FF:FF",
            "01:11:22:33:44:55",
            "C6:11:22:33:44:55",
            "AC:C1:EE:12:34",
            "AC:C1:EE:12:34:5G",
            "",
        ).forEach { assertNull(it, DeviceIdentity.normalizeMac(it)) }
    }

    @Test
    fun confirmedRealMacIsFixedAndNeverThePlaceholder() {
        assertEquals("88:2F:92:C8:AE:4E", PhoneIdentity.CONFIRMED_BLUETOOTH_MAC)
        assertNull(PhoneIdentity.normalizeMac(PhoneIdentity.PLACEHOLDER_MAC))
        assertTrue(PhoneIdentity.isPlaceholder(PhoneIdentity.PLACEHOLDER_MAC))
    }

    @Test
    fun manualWinsThenLiveThenRememberedAndPlaceholderNeverWins() {
        val live = DeviceIdentity.Resolved("AC:C1:EE:00:00:01", DeviceIdentity.Source.SETTINGS)
        // 手动填写优先于系统实时读取
        assertEquals(
            DeviceIdentity.Resolved("AC:C1:EE:00:00:02", DeviceIdentity.Source.MANUAL),
            DeviceIdentity.choose(live, "AC:C1:EE:00:00:02", "AC:C1:EE:00:00:03"),
        )
        // 无手动填写时采信系统实时读取
        assertEquals(live, DeviceIdentity.choose(live, null, "AC:C1:EE:00:00:03"))
        // 无实时读取时回退到此前保存
        assertEquals(
            DeviceIdentity.Resolved("AC:C1:EE:00:00:03", DeviceIdentity.Source.REMEMBERED),
            DeviceIdentity.choose(null, null, "AC:C1:EE:00:00:03"),
        )
        // 占位永远不能作为已确认身份胜出
        val placeholderLive =
            DeviceIdentity.Resolved(DeviceIdentity.PLACEHOLDER_MAC, DeviceIdentity.Source.SETTINGS)
        assertEquals(
            DeviceIdentity.Resolved(DeviceIdentity.PLACEHOLDER_MAC, DeviceIdentity.Source.NONE),
            DeviceIdentity.choose(placeholderLive, null, null),
        )
    }
}
