package com.mcarplay.app.net

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarWifiSuggestionTest {
    @Test
    fun wepIsTheOnlyUnsupportedSecurityType() {
        assertTrue(CarWifiSuggestion.securitySupported(0)) // 开放
        assertFalse(CarWifiSuggestion.securitySupported(1)) // WEP
        assertTrue(CarWifiSuggestion.securitySupported(2)) // WPA/WPA2
        assertTrue(CarWifiSuggestion.securitySupported(3)) // WPA3 过渡
        assertTrue(CarWifiSuggestion.securitySupported(4)) // WPA3 仅
        assertTrue(CarWifiSuggestion.securitySupported(99)) // 未知按 WPA2 兜底
    }
}
