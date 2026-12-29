package com.mcarplay.app.util

import android.bluetooth.BluetoothManager
import android.content.Context
import com.mcarplay.app.R

/**
 * 兼容层：历史调用点仍走这里，真实数据源已统一到 [PhoneIdentity]。
 *
 * 保留本文件的目的只是不一次性改动所有调用点；新增代码请直接使用
 * [PhoneIdentity]。这里不再持有任何独立的身份解析逻辑与占位兜底策略。
 */
object DeviceIdentity {
    const val PLACEHOLDER_MAC = PhoneIdentity.PLACEHOLDER_MAC

    enum class Source { SETTINGS, MANUAL, REMEMBERED, CONFIRMED, NONE }

    data class Resolved(
        val mac: String,
        val source: Source,
    )

    fun bluetoothMac(
        context: Context,
        forceRetry: Boolean = false,
    ): String = PhoneIdentity.bluetoothMac(context, forceRetry).also { resetIfPlaceholder() }

    fun resolve(
        context: Context,
        forceRetry: Boolean = false,
    ): Resolved {
        val resolved = PhoneIdentity.resolve(context, forceRetry)
        return Resolved(resolved.mac, resolved.source.toLegacy())
    }

    fun cachedBluetoothMac(): String? = PhoneIdentity.cachedBluetoothMac()

    fun cachedResolution(): Resolved? = PhoneIdentity.cachedResolution()?.let { Resolved(it.mac, it.source.toLegacy()) }

    fun manualMac(context: Context): String? = PhoneIdentity.manualMac(context)

    fun setManualMac(
        context: Context,
        input: String?,
    ): String? = PhoneIdentity.setManualMac(context, input)

    /** 界面用（随界面语言）；日志继续用不带 Context 的中文版本。 */
    fun sourceLabel(
        context: Context,
        source: Source,
    ): String =
        context.getString(
            when (source) {
                Source.SETTINGS -> R.string.id_source_settings
                Source.MANUAL -> R.string.id_source_manual
                Source.REMEMBERED -> R.string.id_source_remembered
                Source.CONFIRMED -> R.string.id_source_confirmed
                Source.NONE -> R.string.id_source_none
            },
        )

    fun sourceLabel(source: Source): String =
        when (source) {
            Source.SETTINGS -> "系统设置读取"
            Source.MANUAL -> "手动填写"
            Source.REMEMBERED -> "此前读取并保存"
            Source.CONFIRMED -> "已确认真实地址"
            Source.NONE -> "未获取"
        }

    fun normalizeMac(input: String): String? = PhoneIdentity.normalizeMac(input)

    /**
     * 兼容旧调用的纯函数优先级判定。
     *
     * 新铁律：手动填写 > 系统实时（仅非占位）> 此前保存 > 占位。
     * 已确认真实地址由 [PhoneIdentity.resolve] 在更外层保证不会被占位覆盖。
     */
    internal fun choose(
        live: Resolved?,
        manual: String?,
        remembered: String?,
    ): Resolved =
        manual?.let { normalizeMac(it) }?.let { Resolved(it, Source.MANUAL) }
            ?: live?.takeIf { normalizeMac(it.mac) != null }
            ?: remembered?.let { normalizeMac(it) }?.let { Resolved(it, Source.REMEMBERED) }
            ?: Resolved(PLACEHOLDER_MAC, Source.NONE)

    fun peek(context: Context): Resolved =
        PhoneIdentity.cachedResolution()
            ?.let { Resolved(it.mac, it.source.toLegacy()) }
            ?: Resolved(PLACEHOLDER_MAC, Source.NONE)

    /** 设备名（0x4E09 DeviceInformationUpdate 用；对齐真机发的是本机蓝牙名）。 */
    fun deviceName(context: Context): String =
        try {
            context
                .getSystemService(BluetoothManager::class.java)
                ?.adapter
                ?.name
                ?.takeIf { it.isNotBlank() }
                ?: "iPhone"
        } catch (_: Exception) {
            "iPhone"
        }

    private fun resetIfPlaceholder() {
        // 占位结果不缓存：下次调用应重新尝试核实真实身份。
        if (PhoneIdentity.cachedResolution()?.source == PhoneIdentity.Source.NONE) {
            PhoneIdentity.resetCache()
        }
    }

    private fun PhoneIdentity.Source.toLegacy(): Source =
        when (this) {
            PhoneIdentity.Source.SETTINGS -> Source.SETTINGS
            PhoneIdentity.Source.MANUAL -> Source.MANUAL
            PhoneIdentity.Source.REMEMBERED -> Source.REMEMBERED
            PhoneIdentity.Source.CONFIRMED -> Source.CONFIRMED
            PhoneIdentity.Source.NONE -> Source.NONE
        }
}
