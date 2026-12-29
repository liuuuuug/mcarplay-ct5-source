package com.mcarplay.app.input

import org.junit.Assert.assertEquals
import org.junit.Test

class TouchDomainMappingTest {
    @Test
    fun disabledNeverMaps() {
        assertEquals(1896, TouchDomainMapping.domainFor(1896, 3600, enabled = false))
        assertEquals(3600, TouchDomainMapping.map(3600, 1896, TouchDomainMapping.domainFor(1896, 3600, false)))
    }

    @Test
    fun smallOverflowFromClosedIntervalIsIgnored() {
        // 有的车机把 [0, w] 当闭区间，最大值正好等于 w；几个像素的溢出不该触发映射。
        assertEquals(1896, TouchDomainMapping.domainFor(1896, 1896, enabled = true))
        assertEquals(1896, TouchDomainMapping.domainFor(1896, 1904, enabled = true))
        assertEquals(1905, TouchDomainMapping.domainFor(1896, 1905, enabled = true))
    }

    @Test
    fun largerReportedDomainIsUsed() {
        // 24 款 CT5：回退域 1896，HID 实际报到 X=3600。
        assertEquals(3600, TouchDomainMapping.domainFor(1896, 3600, enabled = true))
    }

    @Test
    fun absurdDomainIsRejected() {
        // 超过 4 倍基本是坏帧/解析错位，宁可放弃映射也不把整块屏压成一条缝。
        assertEquals(100, TouchDomainMapping.domainFor(100, 401, enabled = true))
        assertEquals(400, TouchDomainMapping.domainFor(100, 400, enabled = true))
        assertEquals(100, TouchDomainMapping.domainFor(100, 0, enabled = true))
        assertEquals(0, TouchDomainMapping.domainFor(0, 200, enabled = true))
    }

    @Test
    fun mapScalesOntoLastPixelAndIsIdentityWithoutDomain() {
        assertEquals(1895, TouchDomainMapping.map(3600, 1896, 3600))
        assertEquals(0, TouchDomainMapping.map(0, 1896, 3600))
        assertEquals(947, TouchDomainMapping.map(1800, 1896, 3600))
        assertEquals(3600, TouchDomainMapping.map(3600, 1896, 1896))
        assertEquals(1895, TouchDomainMapping.map(9999, 1896, 3600))
    }
}
