package com.mcarplay.app.input

import com.mcarplay.app.carlife.mapCarLifeTouch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TouchDomainTrackerTest {
    private val ct5Fallback = TouchReports.CoordinateRange(0, 1895, 0, 553)

    @Test
    fun observedDomainExpandsFallbackRangeOnGestureDown() {
        val tracker = TouchDomainTracker()
        val range = tracker.resolve(ct5Fallback, listOf(TouchReports.Contact(0, 3600, 300, true)))
        assertEquals(TouchReports.CoordinateRange(0, 3600, 0, 553), range)
        // 右半屏不再被钳到最右缘：3600 正好落在目标最后一个像素。
        assertEquals(1895 to 300, mapCarLifeTouch(3600, 300, range, 1896, 554))
        assertNotNull(tracker.consumeDomainChangeLog())
        assertNull(tracker.consumeDomainChangeLog())
    }

    @Test
    fun domainIsLockedForWholeGesture() {
        val tracker = TouchDomainTracker()
        tracker.resolve(ct5Fallback, listOf(TouchReports.Contact(0, 3600, 300, true)))
        // 手指移动到更远处会推高观测上限，但同一笔手势不能中途改比例。
        val midGesture = tracker.resolve(ct5Fallback, listOf(TouchReports.Contact(0, 7200, 300, true)))
        assertEquals(3600, midGesture.maxX)
        tracker.consumeDomainChangeLog()

        // 抬起后新手势才重新锁域。
        tracker.resolve(ct5Fallback, listOf(TouchReports.Contact(0, 7200, 300, false)))
        val nextGesture = tracker.resolve(ct5Fallback, listOf(TouchReports.Contact(0, 7200, 300, true)))
        assertEquals(7200, nextGesture.maxX)
        assertNotNull(tracker.consumeDomainChangeLog())
    }

    @Test
    fun smallerReportedDomainNeverExpands() {
        val tracker = TouchDomainTracker()
        val range = tracker.resolve(ct5Fallback, listOf(TouchReports.Contact(0, 400, 100, true)))
        assertEquals(ct5Fallback, range)
        assertNotNull(tracker.consumeDomainChangeLog())
    }

    @Test
    fun disabledSwitchKeepsFallbackRange() {
        val previous = TouchDomainMapping.enabled
        try {
            TouchDomainMapping.enabled = false
            val tracker = TouchDomainTracker()
            assertEquals(
                ct5Fallback,
                tracker.resolve(ct5Fallback, listOf(TouchReports.Contact(0, 3600, 300, true))),
            )
        } finally {
            TouchDomainMapping.enabled = previous
        }
    }

    @Test
    fun resetClearsObservationAndGesture() {
        val tracker = TouchDomainTracker()
        tracker.resolve(ct5Fallback, listOf(TouchReports.Contact(0, 3600, 300, true)))
        tracker.reset()
        assertEquals(
            ct5Fallback,
            tracker.resolve(ct5Fallback, listOf(TouchReports.Contact(0, 400, 100, true))),
        )
    }
}
