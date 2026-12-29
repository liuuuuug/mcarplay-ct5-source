package com.mcarplay.app.compat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * CT5 异形屏几何：全流 1896×554 画布与 DroidCar 桌面一致；
 * safeArea (178,74,1344,474) 只是建议 UI 区，只避让右侧 374px 曲面。
 */
class Ct5CurvedDisplayTest {
    private fun display(
        width: Int = 1896,
        height: Int = 554,
        type: Int = 110,
        safeX: Int = 178,
        safeY: Int = 74,
        safeW: Int = 1344,
        safeH: Int = 474,
        drawOutside: Boolean = true,
    ): Map<String, Any?> =
        mapOf(
            "widthPixels" to width.toLong(),
            "heightPixels" to height.toLong(),
            "type" to type.toLong(),
            "viewAreas" to
                listOf(
                    mapOf(
                        "originXPixels" to 0L,
                        "originYPixels" to 0L,
                        "widthPixels" to width.toLong(),
                        "heightPixels" to height.toLong(),
                        "safeArea" to
                            mapOf(
                                "originXPixels" to safeX.toLong(),
                                "originYPixels" to safeY.toLong(),
                                "widthPixels" to safeW.toLong(),
                                "heightPixels" to safeH.toLong(),
                                "drawUIOutsideSafeArea" to drawOutside,
                            ),
                    ),
                ),
        )

    @Test
    fun ct5InfoProducesFullCanvasWithRightCurveOnly() {
        val curve = Ct5Profile.curvedDisplayFor(mapOf("manufacturer" to "General Motors"), display())
        assertEquals(1896, curve?.width)
        assertEquals(554, curve?.height)
        assertEquals(Ct5Profile.SafeAreaInsets(right = 374), curve?.controlInsets)
        assertEquals(0, curve?.controlInsets?.left)
        assertEquals(0, curve?.controlInsets?.top)
        assertEquals(0, curve?.controlInsets?.bottom)
    }

    @Test
    fun rightInsetIsWidestAtTopAndMonotonicallyNarrowsDownward() {
        val curve = Ct5Profile.curvedDisplayFor(null, display())!!
        assertEquals(374, curve.rightInsetAt(0))
        assertEquals(374, curve.rightInsetAt(74))
        assertEquals(374, curve.rightInsetOver(0, 554))
        assertTrue(curve.rightInsetAt(554) in 50..56)
        var previous = Int.MAX_VALUE
        for (y in 0..554) {
            val inset = curve.rightInsetAt(y)
            assertTrue(inset <= previous)
            assertTrue(inset >= 0)
            previous = inset
        }
    }

    @Test
    fun nonCt5GeometryOrMissingSafeAreaReturnsNull() {
        assertNull(Ct5Profile.curvedDisplayFor(null, null))
        assertNull(Ct5Profile.curvedDisplayFor(null, display(width = 1920)))
        assertNull(Ct5Profile.curvedDisplayFor(null, display(type = 111)))
        assertNull(Ct5Profile.curvedDisplayFor(null, display(drawOutside = false)))
        assertNull(Ct5Profile.curvedDisplayFor(null, display(safeX = 0, safeW = 1896)))
    }
}
