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

    private val supportedKeys =
        setOf(
            "ct5_marker_renegotiate",
            "ct5_gm_dual_group",
            "ct5_start_session_wait_ms",
            "ct5_video_only_setup",
            "ct5_mfi_require_response",
        )

    fun keys(): Set<String> = supportedKeys

    fun load(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        markerRenegotiate = prefs.getBoolean("ct5_marker_renegotiate", true)
        gmDualGroup = prefs.getBoolean("ct5_gm_dual_group", true)
        startSessionWaitMs = prefs.getInt("ct5_start_session_wait_ms", 8_000).coerceIn(500, 60_000)
        mfiRequireResponse = prefs.getBoolean("ct5_mfi_require_response", false)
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
        )
}
