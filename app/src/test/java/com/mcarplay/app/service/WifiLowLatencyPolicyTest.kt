package com.mcarplay.app.service

import com.mcarplay.app.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WifiLowLatencyPolicyTest {
    @Test
    fun onlyStandardVariantMayControlDeviceWideMode() {
        assertTrue(WifiLowLatencyPolicy.supportsForce("standard"))
        assertFalse(WifiLowLatencyPolicy.supportsForce("remote"))
        assertFalse(WifiLowLatencyPolicy.supportsForce("other"))
        // 该测试位于公共测试源集，会被 standard/remote 两种 flavor 各自编译运行；
        // 断言需按当前 flavor 自适应，否则 remote 下必然失败（remote 明确不允许控制系统级 Wi-Fi 模式）。
        assertEquals(BuildConfig.FLAVOR == "standard", WifiLowLatencyPolicy.supportsForce(BuildConfig.FLAVOR))
    }

    @Test
    fun zeroExitCodeDoesNotMaskAospFailureOutput() {
        assertTrue(WifiLowLatencyPolicy.commandSucceeded(0, ""))
        assertFalse(WifiLowLatencyPolicy.commandSucceeded(1, ""))
        assertFalse(WifiLowLatencyPolicy.commandSucceeded(0, "Command execution failed"))
        assertFalse(WifiLowLatencyPolicy.commandSucceeded(0, "command execution failed\n"))
    }
}
