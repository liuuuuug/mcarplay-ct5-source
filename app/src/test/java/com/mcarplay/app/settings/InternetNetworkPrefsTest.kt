package com.mcarplay.app.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InternetNetworkPrefsTest {
    @Test
    fun missingOrUnknownValueDefaultsToPhone() {
        assertEquals(InternetNetwork.PHONE, InternetNetworkPrefs.DEFAULT)
        assertEquals(InternetNetwork.PHONE, InternetNetworkPrefs.parse(null))
        assertEquals(InternetNetwork.PHONE, InternetNetworkPrefs.parse(""))
        assertEquals(InternetNetwork.PHONE, InternetNetworkPrefs.parse("unexpected"))
    }

    @Test
    fun parsesStoredValues() {
        assertEquals(InternetNetwork.PHONE, InternetNetworkPrefs.parse("phone"))
        assertEquals(InternetNetwork.CAR, InternetNetworkPrefs.parse("car"))
    }

    @Test
    fun noShellSilentJoinPathExists() {
        assertFalse(InternetNetworkPolicy.useSystemWifi(InternetNetwork.CAR, shizukuReady = true))
        assertFalse(InternetNetworkPolicy.useSystemWifi(InternetNetwork.CAR, shizukuReady = false))
        assertFalse(InternetNetworkPolicy.useSystemWifi(InternetNetwork.PHONE, shizukuReady = true))
    }

    @Test
    fun phoneModeNeverAdoptsSystemWifiOrShellFallback() {
        // 车机热点没有外网；PHONE 模式若采纳系统级 Wi-Fi，HyperOS 会把默认路由切过去，
        // 表现为「手机连车机热点后自己也没网」。必须走 WifiNetworkSpecifier 应用专属网络。
        assertFalse(InternetNetworkPolicy.allowExistingSystemWifi(InternetNetwork.PHONE))
        assertTrue(InternetNetworkPolicy.allowExistingSystemWifi(InternetNetwork.CAR))
        assertFalse(InternetNetworkPolicy.allowSystemFallback(InternetNetwork.PHONE))
        assertFalse(InternetNetworkPolicy.allowSystemFallback(InternetNetwork.CAR))
    }

    @Test
    fun systemNetworkSuggestionOnlyInCarMode() {
        assertFalse(InternetNetworkPolicy.shouldRegisterSuggestion(InternetNetwork.PHONE))
        assertTrue(InternetNetworkPolicy.shouldRegisterSuggestion(InternetNetwork.CAR))
    }
}
