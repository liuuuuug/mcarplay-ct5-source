package com.mcarplay.app.compat

/**
 * CT5 A2LL 专用 iAP2 / AirPlay 时序与诊断策略。
 *
 * 仅对 0x1D01 明确识别为 `General Motors / A2LL` 的车机生效，其他车型完全沿用通用路径。
 * 本对象是纯函数与常量集合，便于 JVM 单测逐条钉住时序与阶段划分；不含任何 Android 依赖。
 *
 * 实测语境（不能当作所有 CT5 固件的通用协议保证）：
 *  - 2026-12-24 20:31：0xAA05 → 0x4E0D → 设备问候 → 0x4300 → 135ms 收到 0x4301
 *    （带 SSID/PSK/channel=153/airPlayPort=7000/srcvers=450.14.1/IP/公钥）。
 *    该轮仍等了 2s 的 0x6800 StartHID 超时，因此 StartHID 不是 0x4301 出现的充分条件。
 *  - 2026-12-25 17:46/17:50：抑制 0x4E0D 后 0x4301 未到。
 *  - 2026-12-26 07:46/07:47/07:50：装修复版发出 0x4E0D 后 0x4301 仍未到。
 *    故 0x4E0D 是必要非充分条件，真正阻塞仍未在实车定位。
 */
internal object Ct5Iap2Timing {
    /** 需要与诊断报告严格区分的连接阶段（与 ConnectionTimeline 的阶段码对齐）。 */
    enum class Phase {
        ENDPOINT_PENDING,
        WIFI_CONNECTING,
        AIRPLAY_DISCOVERING,
        PAIRING,
        SETUP_FAILED,
        STREAMING,
    }

    /**
     * RTSP SETUP 500 的单变量实验顺序：每次只改一个变量，避免多变量同时变化无法归因。
     * 默认停在 [VIDEO_ONLY]，需实车确认后再推进，不自动跳步。
     */
    enum class SetupProbeStep {
        /** 仅提议视频相关 features，暂不提议任何音频能力。 */
        VIDEO_ONLY,

        /** 保持视频单流，仅把 macAddress 从占位值换成真实 Wi-Fi MAC。 */
        REAL_WIFI_MAC,

        /** 保持前两步，收窄 features 到最小集合，逐项排除能力协商冲突。 */
        FEATURE_NARROWING,

        /** 已获得 200，无需继续实验。 */
        DONE,
    }

    /** 视频单流阶段允许的 features；其余（含 mainBuffered / audio 相关）暂不提议。 */
    val VIDEO_ONLY_FEATURES: Set<String> =
        setOf(
            "uiContext",
            "viewAreas",
            "cornerMasks",
            "focusTransfer",
            "h.264Level5.1",
            "videoPlayback",
            "sessionManagement",
        )

    /** 最小 feature 集合：仅保留建立视频流所必需的能力。 */
    val MINIMAL_VIDEO_FEATURES: Set<String> = setOf("videoPlayback", "uiContext", "viewAreas")

    fun isCt5A2LL(
        manufacturer: String?,
        model: String?,
    ): Boolean = Ct5Profile.isCadillacA2LL(manufacturer, model)

    /**
     * CT5 A2LL 是否跳过 0x6800 StartHID 等待。
     *
     * 0x1D01 声明会发 StartHID，但历次 CT5 日志都没有该帧；等待 2s 只把 0x4300
     * 推迟 2s。CT5 独立时序为 `0xAA05 → 0x4E0D → 0x4300 → 等 0x4301`，因此跳过。
     * 其他车型返回 false，保持原有 2s 可选等待。
     */
    fun skipStartHidWait(
        manufacturer: String?,
        model: String?,
    ): Boolean = isCt5A2LL(manufacturer, model)

    /**
     * 0x4E0D 是否发送：恒为 true。
     *
     * 0x1D01 的「可收清单」未列出 0x4E0D 时不能据此抑制——该消息是 iAP2 设备状态
     * 问候的一部分，CT5 A2LL 实测清单同样未列它但曾 135ms 回 0x4301。保留此函数
     * 是为了让「不按清单过滤 0x4E0D」成为可测试的策略，而非散落的注释。
     */
    fun sendWirelessCarPlayUpdate(
        manufacturer: String?,
        model: String?,
        accessoryReceives: Set<Int>?,
    ): Boolean = true

    /** 带统一前缀的阶段日志；不同阶段不得互相覆盖成 SETUP_FAILED。 */
    fun phaseLine(
        phase: Phase,
        detail: String,
    ): String = "CT5-PHASE: ${phase.name} $detail"

    /** 网关 7000 兜底永远不是已验证的车机 AirPlay 端点。 */
    fun isUnverifiedGatewayFallback(
        portIsFallback: Boolean,
        airPlayPort: Int,
    ): Boolean = portIsFallback && airPlayPort == 7000

    /** 视频单流：按白名单过滤 features，保留原有顺序。 */
    fun videoOnlyFeatures(features: List<String>): List<String> = features.filter { it in VIDEO_ONLY_FEATURES }

    /** 最小 feature 集合：按白名单过滤，保留原有顺序。 */
    fun minimalVideoFeatures(features: List<String>): List<String> = features.filter { it in MINIMAL_VIDEO_FEATURES }

    /** 从 RTSP 状态行提取三位状态码；解析失败返回 -1。 */
    fun statusCodeOf(statusLine: String): Int =
        Regex("\\b(\\d{3})\\b")
            .find(statusLine)
            ?.groupValues
            ?.get(1)
            ?.toIntOrNull() ?: -1

    /**
     * 根据本次 SETUP 实际使用的变量推导当前所处的单变量实验步骤。
     *
     * 诊断日志不能用固定起点代替当前步骤：否则即使 VIDEO_ONLY 尚未开启、或真实 Wi-Fi MAC
     * 已经解析成功，500 时也会始终提示 `REAL_WIFI_MAC`，把排查引向已满足的条件。
     */
    fun currentSetupProbe(
        videoOnly: Boolean,
        wifiMacResolved: Boolean,
    ): SetupProbeStep =
        when {
            !videoOnly -> SetupProbeStep.VIDEO_ONLY
            !wifiMacResolved -> SetupProbeStep.REAL_WIFI_MAC
            else -> SetupProbeStep.FEATURE_NARROWING
        }

    /**
     * 单变量实验推进：仅在收到 200 时结束；500 时按固定顺序推进到下一步。
     * 任一步都不修改 Pair-Setup / Pair-Verify。
     */
    fun nextSetupProbe(
        current: SetupProbeStep,
        setupStatus: Int,
    ): SetupProbeStep =
        if (setupStatus == 200) {
            SetupProbeStep.DONE
        } else {
            when (current) {
                SetupProbeStep.VIDEO_ONLY -> SetupProbeStep.REAL_WIFI_MAC
                SetupProbeStep.REAL_WIFI_MAC -> SetupProbeStep.FEATURE_NARROWING
                SetupProbeStep.FEATURE_NARROWING -> SetupProbeStep.FEATURE_NARROWING
                SetupProbeStep.DONE -> SetupProbeStep.VIDEO_ONLY
            }
        }
}
