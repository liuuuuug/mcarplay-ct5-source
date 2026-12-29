package com.mcarplay.app.compat

import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 凯迪拉克 CT5（2024/2025 全新款，33 英寸 9K 环幕屏，通用 A2LL / SA8155 / Cinemo 平台）专属适配参数。
 *
 * 事实来源（已交叉核对，见工程内说明）：
 * - DroidCar `HeadUnitProfile.CADILLAC_A2LL` 与 issue #4 的 CT5 2025 实车日志；
 * - CarPToCarL 对通用 Cinemo 车机（别克等）的 iAP2 消息兼容性结论；
 * - mcarplay 的 CarWith 内容源桥接与 HyperOS 公告生命周期。
 *
 * 本文件只放纯函数与常量，不依赖 Android SDK，便于 JVM 单元测试。
 */
object Ct5Profile {
    const val MANUFACTURER = "General Motors"
    const val MODEL = "A2LL"
    const val LABEL = "凯迪拉克 CT5 · 33英寸 (A2LL)"

    /** `/info displays[0]` 上报的 CarPlay 画布尺寸与显示类型。 */
    const val DISPLAY_WIDTH = 1896
    const val DISPLAY_HEIGHT = 554
    const val DISPLAY_TYPE = 110

    /** CT5 车机 HID 触摸描述符上报的 X 逻辑上限（屏幕仅 1896 像素，必须归一化而非当像素用）。 */
    const val TOUCH_LOGICAL_MAX_X = 3600

    /** 车机建议的 safeArea 左侧留白；CT5 声明 drawUIOutsideSafeArea=true，可铺满左侧。 */
    const val ADVISORY_SAFE_LEFT = 178
    const val ADVISORY_SAFE_TOP = 74
    const val ADVISORY_SAFE_WIDTH = 1344
    const val ADVISORY_SAFE_HEIGHT = 474

    /** 手动降负载时可用的缩放档位；不再是 CT5 默认建议（默认全流 1896×554 铺满）。 */
    const val RECOMMENDED_VIDEO_SCALE_PERCENT = 80

    /**
     * 超采样请求的安全门控，与 [CarLifeProtocol.vehicleResolutionRequestFor] 同口径：
     * 单边不超过 4096、像素总量不超过 3840×2160，避免畸形放大把 CarWith 编码器撑爆。
     */
    const val SUPERSAMPLE_MAX_DIMENSION = 4_096
    const val SUPERSAMPLE_MAX_PIXELS = 8_294_400L

    /**
     * 按整数倍放大车机精确几何，保持宽高比不变（H.264 偶数对齐）。
     * 用于 CT5 画质超采样：请求 CarWith 高分辨率编码，手机端 GL 线性缩放回
     * 1896×554 再高质量编码。越界或 factor<=1 时返回 null，调用方回退原始几何。
     */
    fun supersampledRequest(
        width: Int,
        height: Int,
        factor: Int,
    ): Pair<Int, Int>? {
        if (factor <= 1 || width <= 0 || height <= 0) return null
        val scaledW = width * factor
        val scaledH = height * factor
        if (scaledW !in 2..SUPERSAMPLE_MAX_DIMENSION || scaledH !in 2..SUPERSAMPLE_MAX_DIMENSION) return null
        if (scaledW.toLong() * scaledH.toLong() > SUPERSAMPLE_MAX_PIXELS) return null
        val evenW = (scaledW / 2) * 2
        val evenH = (scaledH / 2) * 2
        return if (evenW >= 2 && evenH >= 2) evenW to evenH else null
    }

    /**
     * GM Cinemo（CT5 / 别克同平台）未声明即不耐受的 iAP2 初始突发消息。
     * 收到其中一条后车机会在约 0.1 秒内要求重连，表现为出画约 20 秒后断连。
     */
    val UNDECLARED_BURST_BLOCKLIST: Set<Int> = setOf(0xA100, 0xFFFA, 0xFFF0)

    private val A2LL_MODEL = Regex("^A2[A-Z0-9]{2}$")

    /** 只认车机自报身份，不按蓝牙显示名猜测，避免误伤其他通用车机。 */
    fun isCadillacA2LL(
        manufacturer: String?,
        model: String?,
    ): Boolean {
        val maker = manufacturer?.trim()?.uppercase().orEmpty()
        val unit = model?.trim()?.uppercase().orEmpty()
        return maker == MANUFACTURER.uppercase() && A2LL_MODEL.matches(unit)
    }

    /** 从 iAP2 0x1D01 拼接的 "General Motors A2LL" 身份识别。 */
    fun isCadillacA2LLIdentity(identity: String?): Boolean {
        val text = identity?.trim() ?: return false
        val parts = text.split("\\s+".toRegex())
        if (parts.size < 2) return false
        return isCadillacA2LL(parts.dropLast(1).joinToString(" "), parts.last())
    }

    /** 屏幕安全区（像素内缩）。null 表示非 CT5 几何或不是建议型安全区，沿用通用逻辑。 */
    data class SafeAreaInsets(
        val left: Int = 0,
        val top: Int = 0,
        val right: Int = 0,
        val bottom: Int = 0,
    )

    /**
     * 解析 CT5 的 `safeArea`：
     * 车机对 1896x554 主屏上报 `viewAreas[0]` 铺满、`safeArea` 为 (178,74,1344,474)
     * 且 `drawUIOutsideSafeArea=true`。右侧 374px 是 33 英寸曲面斜边，必须避让；
     * 左/上/下只是建议性装饰区，可以铺满，否则左侧会出现 178px 黑条。
     */
    fun safeAreaFor(
        info: Map<*, *>?,
        display: Map<*, *>?,
    ): SafeAreaInsets? {
        if (display == null) return null
        val width = number(display, "widthPixels")
        val height = number(display, "heightPixels")
        if (width != DISPLAY_WIDTH || height != DISPLAY_HEIGHT) return null
        if (number(display, "type") != DISPLAY_TYPE) return null
        val viewAreas = display["viewAreas"] as? List<*> ?: return null
        val area = viewAreas.singleOrNull() as? Map<*, *> ?: return null
        if (number(area, "originXPixels") != 0 ||
            number(area, "originYPixels") != 0 ||
            number(area, "widthPixels") != DISPLAY_WIDTH ||
            number(area, "heightPixels") != DISPLAY_HEIGHT
        ) {
            return null
        }
        val safe = area["safeArea"] as? Map<*, *> ?: return null
        if (safe["drawUIOutsideSafeArea"] != true) return null
        val sx = number(safe, "originXPixels") ?: return null
        val sy = number(safe, "originYPixels") ?: return null
        val sw = number(safe, "widthPixels") ?: return null
        val sh = number(safe, "heightPixels") ?: return null
        if (sx != ADVISORY_SAFE_LEFT ||
            sy != ADVISORY_SAFE_TOP ||
            sw != ADVISORY_SAFE_WIDTH ||
            sh != ADVISORY_SAFE_HEIGHT
        ) {
            return null
        }
        val left = sx.coerceAtLeast(0)
        val top = sy.coerceAtLeast(0)
        val right = (DISPLAY_WIDTH - sx - sw).coerceAtLeast(0)
        val bottom = (DISPLAY_HEIGHT - sy - sh).coerceAtLeast(0)
        // 只保留右侧曲面避让；左、上、下铺满。
        return SafeAreaInsets(left = 0, top = 0, right = right, bottom = 0)
    }

    /**
     * CT5 33 英寸环幕屏的异形屏几何模型。
     *
     * 与 DroidCar 桌面同口径：
     * - 投屏画布 = 车机通告的全流 `1896×554`，不是 `safeArea` 的 `1344×474`；
     * - `safeArea` 只是车机建议的 UI 区（`drawUIOutsideSafeArea=true`），左 / 上 / 下是直边可铺满，
     *   只有右侧 374px 是曲面斜边，需要逐行避让；
     * - 桌布 / 地图等背景仍铺满整块画布，只有控件与卡片避开右侧曲面。
     */
    data class Ct5CurvedDisplay(
        val width: Int = DISPLAY_WIDTH,
        val height: Int = DISPLAY_HEIGHT,
        val advisoryTop: Int = ADVISORY_SAFE_TOP,
        val curveMaximum: Int = DISPLAY_WIDTH - ADVISORY_SAFE_LEFT - ADVISORY_SAFE_WIDTH,
    ) {
        /** 控件可用内缩：仅右侧，左 / 上 / 下均为 0。 */
        val controlInsets: SafeAreaInsets
            get() = SafeAreaInsets(right = curveMaximum)

        /**
         * 第 [y] 行右侧曲面不可用的宽度（流像素）。
         * 顶部肩部按四分之一椭圆与斜边混合估计，与 DroidCar `SlopedEdge.rightAt` 同口径；
         * 顶部为最宽 [curveMaximum]，沿行向下单调收窄，底部约 14% 最大内缩。
         */
        fun rightInsetAt(y: Int): Int {
            val t = ((y - advisoryTop).toDouble() / (height - advisoryTop).coerceAtLeast(1)).coerceIn(0.0, 1.0)
            val arc = sqrt(t * (2 - t))
            return ceil(curveMaximum * (1.0 - 0.86 * (0.56 * arc + 0.44 * t))).toInt()
        }

        /** 给定行与提示高度范围内，右侧曲面所需的最大避让宽度。 */
        fun rightInsetOver(
            fromY: Int,
            toY: Int,
        ): Int = maxOf(rightInsetAt(fromY), rightInsetAt(toY.coerceAtLeast(fromY)))
    }

    /**
     * 仅当 `/info displays[0]` 精确匹配 CT5 主屏与建议 safeArea 时返回异形屏几何；
     * 其余车型或几何不匹配返回 null，沿用通用逻辑。
     */
    fun curvedDisplayFor(
        info: Map<*, *>?,
        display: Map<*, *>?,
    ): Ct5CurvedDisplay? {
        val insets = safeAreaFor(info, display) ?: return null
        return Ct5CurvedDisplay(
            width = DISPLAY_WIDTH,
            height = DISPLAY_HEIGHT,
            advisoryTop = ADVISORY_SAFE_TOP,
            curveMaximum = insets.right,
        )
    }

    /** 按偶数像素缩放画布，供高德地图卡顿/编码码率偏高时降低手机端负载。 */
    fun scaledVideoSize(
        width: Int,
        height: Int,
        percent: Int = RECOMMENDED_VIDEO_SCALE_PERCENT,
    ): Pair<Int, Int> {
        require(width > 0 && height > 0 && percent in 10..100)

        fun evenRound(value: Double): Int = ((value / 2.0).roundToInt() * 2).coerceAtLeast(2)
        return evenRound(width * percent / 100.0) to evenRound(height * percent / 100.0)
    }

    /** 是否为 CT5 需抑制的未声明 iAP2 初始消息。 */
    fun isForbiddenBurstMessage(messageId: Int): Boolean = messageId in UNDECLARED_BURST_BLOCKLIST

    /** 是否应当启用「仅发车机声明可接收消息」白名单策略。 */
    fun shouldSuppressUndeclaredBurst(
        manufacturer: String?,
        model: String?,
    ): Boolean = isCadillacA2LL(manufacturer, model)

    /** 从日志行识别 CT5 典型故障，给出可执行的处置建议。 */
    enum class Fault(
        val title: String,
        val hint: String,
    ) {
        SETUP_500(
            "AirPlay SETUP 500",
            "车机宣告 CarPlay 后重建了蓝牙链路，需重新识别认证；请忘记手机 WLAN 里的车机热点、不要手动连接，再重连。",
        ),
        SESSION_20S_DROP(
            "出画约 20 秒后断连",
            "通用 Cinemo 不耐受未声明的 iAP2 初始消息（0xA100/0xFFF0/0xFFFA）。请确认已启用 CT5 车型适配，并重新配对蓝牙。",
        ),
        TOUCH_OFFSET(
            "触控坐标偏移",
            "CT5 触摸逻辑范围 X 到 3600 而屏幕仅 1896 像素，须由 HID 描述符范围归一化，请勿手写像素坐标。",
        ),
        LEFT_BLANK(
            "左侧 178px 空白",
            "车机 safeArea 的左侧为装饰性建议（drawUIOutsideSafeArea=true），CT5 可铺满左/上/下，仅避让右侧曲面。",
        ),
        PHONE_NO_INTERNET(
            "连车机热点后手机自己没网",
            "车机热点没有外网，被系统当成默认网络会挤掉手机 4G/5G。请关闭主页「车机热点自动入网」改用应用专属网络，忘记 WLAN 里的车机热点，并关闭 HyperOS「WLAN 助理 → 智能切换移动数据」；弹无互联网时选「保持连接」。",
        ),
        LOW_FPS(
            "地图帧率偏低 / 卡顿",
            "画布保持 1896x554 全流铺满；若超采样导致卡顿，可把 ct5_video_supersample 设回 1 走原生透传，再按需在显示面板手动降低缩放。",
        ),
    }

    fun diagnose(logLine: String): Fault? {
        val lower = logLine.lowercase()
        return when {
            "setup" in lower && "500" in lower -> Fault.SETUP_500
            "无互联网" in logLine ||
                "无法访问互联网" in logLine ||
                "没有网" in logLine ||
                "no internet" in lower ||
                "wifi_join_failed" in lower ||
                "unvalidated" in lower -> Fault.PHONE_NO_INTERNET
            "20s" in lower || "20 秒" in logLine || "重新连接" in logLine && "0.1" in logLine -> Fault.SESSION_20S_DROP
            "3600" in lower || "touch" in lower && "range" in lower -> Fault.TOUCH_OFFSET
            "178" in lower && "safearea" in lower -> Fault.LEFT_BLANK
            "fps" in lower && ("1" in lower || "低" in logLine) -> Fault.LOW_FPS
            else -> null
        }
    }

    private fun number(
        map: Map<*, *>,
        key: String,
    ): Int? = (map[key] as? Number)?.toInt()
}
