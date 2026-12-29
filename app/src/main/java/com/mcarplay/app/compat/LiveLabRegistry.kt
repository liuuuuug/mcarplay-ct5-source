package com.mcarplay.app.compat

import android.content.Context

/**
 * 实时实验台的单变量注册表（默认全部等于当前已验证行为）。
 *
 * 只由 remote/debug 的桥接命令写入；standard 构建永远保持默认值，
 * 因此现场联调不会改变普通用户安装包的行为。所有改动同时落盘，
 * 进程重启后继续生效，导出日志的 ENVIRONMENT 段也会记录当前值。
 */
object LiveLabRegistry {
    const val PREFS = "live_lab"

    @Volatile
    var markerRenegotiate: Boolean = true
        private set

    @Volatile
    var gmDualGroup: Boolean = true
        private set

    @Volatile
    var startSessionWaitMs: Int = 8_000
        private set

    /**
     * MFi 严格认证实验开关（默认 false = 维持既有已验证行为）。
     * 打开后，0xAA02 挑战必须收到车机 0xAA03 签名才允许发送 0xAA05，
     * 用于现场单变量验证「CT5 约 21s 断链是否由 MFi 未认证触发」。
     */
    @Volatile
    var mfiRequireResponse: Boolean = false
        private set

    /**
     * CT5/A2LL 会话内 marker 重识别（DroidCar 机制融合，默认 true）。
     * 车机在一次完整控制会话后以 1 Hz 重发 marker 要求重开链并重识别；
     * 关闭后回退到「只计不答」的旧行为，用于现场单变量 A/B 对照。
     */
    @Volatile
    var sessionRestartOnMarker: Boolean = true
        private set

    /**
     * CT5/A2LL 画质超采样倍率（默认 2，范围 1..3；1 = 保持精确几何透传）。
     *
     * CT5 车机 `/info displays[0]` 为 1896×554@30，CarWith 以 Baseline/CAVLC
     * 低复杂度档编码并直接透传给车机，文字与图标边缘略糊。倍率 >1 时请求 CarWith
     * 按更高分辨率编码（×2 = 3792×1108），再由手机端 GL 线性缩放回 1896×554
     * 高质量编码；若 CarWith 不接受而回退原尺寸，则自动沿用透传，零风险。
     */
    @Volatile
    var ct5VideoSupersample: Int = 2
        private set

    private val supportedKeys =
        setOf(
            "ct5_marker_renegotiate",
            "ct5_gm_dual_group",
            "ct5_start_session_wait_ms",
            "ct5_video_only_setup",
            "ct5_mfi_require_response",
            "ct5_session_restart_on_marker",
            "ct5_video_supersample",
        )

    fun keys(): Set<String> = supportedKeys

    fun load(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        markerRenegotiate = prefs.getBoolean("ct5_marker_renegotiate", true)
        gmDualGroup = prefs.getBoolean("ct5_gm_dual_group", true)
        startSessionWaitMs = prefs.getInt("ct5_start_session_wait_ms", 8_000).coerceIn(500, 60_000)
        mfiRequireResponse = prefs.getBoolean("ct5_mfi_require_response", false)
        sessionRestartOnMarker = prefs.getBoolean("ct5_session_restart_on_marker", true)
        ct5VideoSupersample = prefs.getInt("ct5_video_supersample", 2).coerceIn(1, 3)
        CompatibilityPrefs.loadRuntime(context)
    }

    /** 应用一个单变量；返回写入后的规范化值，未知键返回 null。 */
    fun apply(
        context: Context,
        key: String,
        value: String,
    ): String? {
        if (key !in supportedKeys) return null
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val normalized =
            when (key) {
                "ct5_marker_renegotiate" -> {
                    val parsed = value.toBooleanStrictOrNull() ?: return null
                    markerRenegotiate = parsed
                    prefs.edit().putBoolean(key, parsed).apply()
                    parsed.toString()
                }

                "ct5_gm_dual_group" -> {
                    val parsed = value.toBooleanStrictOrNull() ?: return null
                    gmDualGroup = parsed
                    prefs.edit().putBoolean(key, parsed).apply()
                    parsed.toString()
                }

                "ct5_start_session_wait_ms" -> {
                    val parsed = value.toIntOrNull()?.coerceIn(500, 60_000) ?: return null
                    startSessionWaitMs = parsed
                    prefs.edit().putInt(key, parsed).apply()
                    parsed.toString()
                }

                "ct5_video_only_setup" -> {
                    val parsed = value.toBooleanStrictOrNull() ?: return null
                    CompatibilityPrefs.setCt5VideoOnlySetup(context, parsed)
                    parsed.toString()
                }

                "ct5_mfi_require_response" -> {
                    val parsed = value.toBooleanStrictOrNull() ?: return null
                    mfiRequireResponse = parsed
                    prefs.edit().putBoolean(key, parsed).apply()
                    parsed.toString()
                }

                "ct5_session_restart_on_marker" -> {
                    val parsed = value.toBooleanStrictOrNull() ?: return null
                    sessionRestartOnMarker = parsed
                    prefs.edit().putBoolean(key, parsed).apply()
                    parsed.toString()
                }

                "ct5_video_supersample" -> {
                    val parsed = value.toIntOrNull()?.coerceIn(1, 3) ?: return null
                    ct5VideoSupersample = parsed
                    prefs.edit().putInt(key, parsed).apply()
                    parsed.toString()
                }

                else -> return null
            }
        return normalized
    }

    fun snapshot(context: Context): Map<String, String> =
        linkedMapOf(
            "ct5_marker_renegotiate" to markerRenegotiate.toString(),
            "ct5_gm_dual_group" to gmDualGroup.toString(),
            "ct5_start_session_wait_ms" to startSessionWaitMs.toString(),
            "ct5_video_only_setup" to CompatibilityPrefs.ct5VideoOnlySetup(context).toString(),
            "ct5_mfi_require_response" to mfiRequireResponse.toString(),
            "ct5_session_restart_on_marker" to sessionRestartOnMarker.toString(),
            "ct5_video_supersample" to ct5VideoSupersample.toString(),
        )
}
