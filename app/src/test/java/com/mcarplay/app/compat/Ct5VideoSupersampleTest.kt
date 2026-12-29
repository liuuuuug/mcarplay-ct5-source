package com.mcarplay.app.compat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * CT5 画质超采样请求的安全门控：保持车机精确几何宽高比，放大 CarWith 编码分辨率，
 * 由手机端 GL 线性缩放回 CarPlay 画布。越界时必须回退，绝不把畸形尺寸交给 CarWith 编码器。
 */
class Ct5VideoSupersampleTest {
    @Test
    fun ct5DisplayDoublesTo3792x1108KeepingAspect() {
        assertEquals(3792 to 1108, Ct5Profile.supersampledRequest(1896, 554, 2))
    }

    @Test
    fun factorOneOrInvalidReturnsNull() {
        assertNull(Ct5Profile.supersampledRequest(1896, 554, 1))
        assertNull(Ct5Profile.supersampledRequest(1896, 554, 0))
        assertNull(Ct5Profile.supersampledRequest(1896, 554, -1))
        assertNull(Ct5Profile.supersampledRequest(0, 554, 2))
        assertNull(Ct5Profile.supersampledRequest(1896, -1, 2))
    }

    @Test
    fun dimensionAndPixelBudgetRejectOversizedRequests() {
        // ×3 单边超过 4096（1896×3=5688）
        assertNull(Ct5Profile.supersampledRequest(1896, 554, 3))
        // 单边在 4096 内但像素总量 4096×2048 > 3840×2160
        assertNull(Ct5Profile.supersampledRequest(2048, 1024, 2))
        // 边界内通过
        assertEquals(3840 to 1080, Ct5Profile.supersampledRequest(1920, 540, 2))
    }
}
