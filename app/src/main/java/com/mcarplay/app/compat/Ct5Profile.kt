package com.mcarplay.app.compat

import kotlin.math.roundToInt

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

    /** 34% 以内分辨率缩放：实车建议 80% 以缓解高德地图低帧率卡顿。 */
    const val RECOMMENDED_VIDEO_SCALE_PERCENT = 80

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
            "建议使用高德地图车机版，并把视频分辨率调到 80%（1896x554 → 1516x444）。",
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
