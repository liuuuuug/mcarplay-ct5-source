package com.mcarplay.app.ct5

import com.mcarplay.app.compat.ReceiverCompatibility
import com.mcarplay.app.compat.VehiclePreset
import com.mcarplay.app.iap2.ReceiverProfile
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Ct5CompatibilityTest {
    private val ct5Signals =
        ReceiverProfile.Signals(
            name = "CADILLAC_4911",
            manufacturer = "General Motors",
            model = "A2LL",
            srcvers = "365.10.2",
        )

    @Test
    fun autoDetectsCt5AndAppliesCinemoPolicy() {
        val policy = ReceiverCompatibility.resolve(ct5Signals, preset = VehiclePreset.AUTO)
        assertTrue("gm.a2ll.ct5.no-undeclared-burst" in policy.rules)
        assertTrue("gm.a2ll.ct5.right-curve-only" in policy.rules)
        assertTrue(policy.skipIapTunnel)
        assertTrue(policy.reportWifiMacInSetup)
        assertTrue(policy.preferVehicleResolution)
    }

    @Test
    fun manualCt5PresetAppliesToUnknownIdentity() {
        val empty = ReceiverProfile.Signals()
        val policy = ReceiverCompatibility.resolve(empty, preset = VehiclePreset.CADILLAC_CT5_A2LL)
        assertTrue("manual.cadillac-ct5-a2ll.no-undeclared-burst" in policy.rules)
        assertTrue(policy.skipIapTunnel)
        assertTrue(policy.reportWifiMacInSetup)
    }

    @Test
    fun manualCt5PresetIsBlockedForOtherManufacturer() {
        val bmw = ReceiverProfile.Signals(manufacturer = "BMW Group", model = "MGU-35-P")
        val policy = ReceiverCompatibility.resolve(bmw, preset = VehiclePreset.CADILLAC_CT5_A2LL)
        assertTrue("manual.cadillac-ct5-a2ll-blocked" in policy.rules)
        assertFalse(policy.skipIapTunnel)
    }
}
