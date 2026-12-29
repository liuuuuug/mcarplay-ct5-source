package com.mcarplay.app.compat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Ct5ProfileTest {
    @Test
    fun identifiesGeneralMotorsA2llOnly() {
        assertTrue(Ct5Profile.isCadillacA2LL("General Motors", "A2LL"))
        assertTrue(Ct5Profile.isCadillacA2LL(" general motors ", "a2ll"))
        assertTrue(Ct5Profile.isCadillacA2LLIdentity("General Motors A2LL"))
        assertFalse(Ct5Profile.isCadillacA2LL("General Motors", "A1LL"))
        assertFalse(Ct5Profile.isCadillacA2LL("BMW Group", "A2LL"))
        assertFalse(Ct5Profile.isCadillacA2LLIdentity("A2LL"))
    }

    @Test
    fun keepsOnlyRightCurveSafeArea() {
        val info =
            mapOf(
                "manufacturer" to "General Motors",
                "model" to "A2LL",
                "displays" to listOf(ct5Display(drawOutside = true)),
            )
        val insets = Ct5Profile.safeAreaFor(info, ct5Display(drawOutside = true))
        assertNotNull(insets)
        assertEquals(0, insets!!.left)
        assertEquals(0, insets.top)
        assertEquals(0, insets.bottom)
        assertEquals(374, insets.right)
    }

    @Test
    fun rejectsAdvisorySafeAreaWhenNotDrawOutside() {
        assertNull(Ct5Profile.safeAreaFor(null, ct5Display(drawOutside = false)))
    }

    @Test
    fun rejectsOtherDisplayGeometry() {
        val display = ct5Display(drawOutside = true).toMutableMap()
        display["widthPixels"] = 1920L
        assertNull(Ct5Profile.safeAreaFor(null, display))
    }

    @Test
    fun scalesToEvenDimensions() {
        assertEquals(1516 to 444, Ct5Profile.scaledVideoSize(1896, 554, 80))
        assertEquals(948 to 278, Ct5Profile.scaledVideoSize(1896, 554, 50))
    }

    @Test
    fun blocksOnlyUndeclaredBurstMessages() {
        assertTrue(Ct5Profile.shouldSuppressUndeclaredBurst("General Motors", "A2LL"))
        assertFalse(Ct5Profile.shouldSuppressUndeclaredBurst("BMW Group", "A2LL"))
        assertTrue(Ct5Profile.isForbiddenBurstMessage(0xA100))
        assertTrue(Ct5Profile.isForbiddenBurstMessage(0xFFFA))
        assertTrue(Ct5Profile.isForbiddenBurstMessage(0xFFF0))
        assertFalse(Ct5Profile.isForbiddenBurstMessage(0x1D01))
    }

    @Test
    fun diagnosesKnownCt5Faults() {
        assertEquals(Ct5Profile.Fault.SETUP_500, Ct5Profile.diagnose("AIRPLAY: /setup answered HTTP 500"))
        assertEquals(Ct5Profile.Fault.SESSION_20S_DROP, Ct5Profile.diagnose(" CONNECT 20s after picture"))
        assertEquals(Ct5Profile.Fault.TOUCH_OFFSET, Ct5Profile.diagnose("EVENT: touch range x=0..3600"))
        assertEquals(Ct5Profile.Fault.LEFT_BLANK, Ct5Profile.diagnose("safeArea originXPixels=178"))
        assertEquals(Ct5Profile.Fault.PHONE_NO_INTERNET, Ct5Profile.diagnose("WiFi: 车机热点无互联网，手机没网了"))
        assertEquals(Ct5Profile.Fault.PHONE_NO_INTERNET, Ct5Profile.diagnose("WIFI_JOIN_FAILED / NETWORK unvalidated"))
        assertNull(Ct5Profile.diagnose("Shizuku service no response"))
    }

    private fun ct5Display(drawOutside: Boolean): Map<*, *> =
        mapOf(
            "type" to 110L,
            "widthPixels" to 1896L,
            "heightPixels" to 554L,
            "viewAreas" to
                listOf(
                    mapOf(
                        "originXPixels" to 0L,
                        "originYPixels" to 0L,
                        "widthPixels" to 1896L,
                        "heightPixels" to 554L,
                        "safeArea" to
                            mapOf(
                                "originXPixels" to 178L,
                                "originYPixels" to 74L,
                                "widthPixels" to 1344L,
                                "heightPixels" to 474L,
                                "drawUIOutsideSafeArea" to drawOutside,
                            ),
                    ),
                ),
        )
}
