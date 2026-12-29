package com.mcarplay.app.util

import android.content.Context
import android.provider.Settings

/**
 * 本机身份的**唯一权威数据源**（CT5 / GM A2LL 排障定谳，2026-12-29）。
 *
 * 三条铁律：
 *
 * 1. **单一来源**：蓝牙 MAC 同时用于 iAP2 `0x4300` group 1、`0x4E0E`、
 *    Bonjour `_carplay-ctrl._tcp` 的 TXT `id`、AirPlay SETUP 的 `deviceID`。
 *    四处必须同源，不允许任何一处自行猜测或回退到写死值。
 * 2. **占位永不覆盖已确认值**：Android 11+ 的 `BluetoothAdapter.getAddress()`
 *    与 `Settings.Secure.bluetooth_address` 都只返回 `02:00:00:00:00:00`。
 *    这种占位值一律丢弃，绝不允许覆盖已确认的真实 MAC。
 * 3. **字段不混填**：蓝牙 MAC ≠ Wi-Fi MAC ≠ CarPlay deviceIdentifier。
 *    本对象只负责蓝牙 MAC；Wi-Fi / AirPlay 参数不属于这里。
 *
 * 解析优先级（高 → 低）：手动填写 > 已确认真实地址 > 系统实时读取（仅非占位）
 * > 此前保存的实时结果 > 占位。
 */
object PhoneIdentity {
    const val PLACEHOLDER_MAC = "02:00:00:00:00:00"

    /**
     * 现场已交叉确认的真实蓝牙 MAC（与 RFCOMM 对端核对过）。
     *
     * 这是默认值，换机时可调用 [setConfirmedMac] 改写；任何来源的系统占位值
     * 都不能覆盖它。
     */
    const val CONFIRMED_BLUETOOTH_MAC = "88:2F:92:C8:AE:4E"

    private val MAC_REGEX = Regex("([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}")

    enum class Source { CONFIRMED, SETTINGS, MANUAL, REMEMBERED, NONE }

    data class Resolved(
        val mac: String,
        val source: Source,
    )

    @Volatile
    private var cached: Resolved? = null

    /** 是否是被 Android 用作占位的本地管理地址。 */
    fun isPlaceholder(mac: String?): Boolean =
        mac == null || mac.equals(PLACEHOLDER_MAC, ignoreCase = true)

    fun bluetoothMac(
        context: Context,
        forceRetry: Boolean = false,
    ): String = resolve(context, forceRetry).mac

    fun resolve(
        context: Context,
        forceRetry: Boolean = false,
    ): Resolved {
        cached?.takeIf { it.source != Source.NONE }?.let { return it }
        synchronized(this) {
            cached?.takeIf { it.source != Source.NONE }?.let { return it }

            // ① 用户主动填写的值最优先（换机 / 特殊机型的逃生口）。
            manualMac(context)?.let { return Resolved(it, Source.MANUAL).also { cached = it } }

            // ② 已确认的真实地址：系统占位值永远不能越过它。
            confirmedMac(context)?.let { return Resolved(it, Source.CONFIRMED).also { cached = it } }

            // ③ 只有在没有任何已确认值时才采信系统实时读取，且必须非占位。
            resolveViaSettings(context)?.let {
                runCatching { prefs(context).edit().putString(KEY_REMEMBERED, it).apply() }
                return Resolved(it, Source.SETTINGS).also { cached = it }
            }

            // ④ 上一次保存的实时结果。
            rememberedMac(context)?.let { return Resolved(it, Source.REMEMBERED).also { cached = it } }

            // ⑤ 兜底占位。注意它只是日志/诊断用的信号，绝不能被当成真实身份下发。
            return Resolved(PLACEHOLDER_MAC, Source.NONE)
        }
    }

    /** 已解析且缓存的地址；尚未解析返回 null（不触发任何系统查询）。 */
    fun cachedBluetoothMac(): String? = cached?.takeIf { it.source != Source.NONE }?.mac

    fun cachedResolution(): Resolved? = cached

    fun manualMac(context: Context): String? =
        runCatching { prefs(context).getString(KEY_MANUAL, null) }.getOrNull()?.let(::normalizeMac)

    /**
     * 已确认真实地址。未被改写过时返回内置默认值；被显式清除后返回 null，
     * 此时才允许 [resolve] 回退到系统实时读取。
     */
    fun confirmedMac(context: Context): String? {
        val stored = runCatching { prefs(context).getString(KEY_CONFIRMED, null) }.getOrNull()
        return if (stored == null) CONFIRMED_BLUETOOTH_MAC else normalizeMac(stored)
    }

    /** 改写已确认真实地址（换机）；传 null 清除，使系统实时读取重新生效。 */
    fun setConfirmedMac(
        context: Context,
        input: String?,
    ): String? {
        val normalized = input?.let(::normalizeMac)
        if (input != null && normalized == null) return null
        prefs(context)
            .edit()
            .apply {
                if (normalized == null) remove(KEY_CONFIRMED) else putString(KEY_CONFIRMED, normalized)
            }.apply()
        resetCache()
        return normalized
    }

    fun setManualMac(
        context: Context,
        input: String?,
    ): String? {
        val normalized = input?.let(::normalizeMac)
        if (input != null && normalized == null) return null
        prefs(context)
            .edit()
            .apply {
                if (normalized == null) remove(KEY_MANUAL) else putString(KEY_MANUAL, normalized)
            }.apply()
        resetCache()
        return normalized
    }

    fun resetCache() {
        synchronized(this) { cached = null }
    }

    /**
     * 接受 `AA:BB:CC:DD:EE:FF`、`aa-bb-…`、空格分隔或 12 位连续十六进制，
     * 输出大写冒号格式。拒绝占位值、全 0/全 F、组播位或本地管理位置位的地址。
     */
    fun normalizeMac(input: String): String? {
        val hex = input.trim().replace(Regex("[:\\-\\s.]"), "")
        if (!Regex("[0-9A-Fa-f]{12}").matches(hex)) return null
        val mac = hex.uppercase().chunked(2).joinToString(":")
        val first = mac.substring(0, 2).toInt(16)
        if (first and 0x01 != 0 || first and 0x02 != 0) return null
        if (mac == "00:00:00:00:00:00") return null
        return mac
    }

    private fun rememberedMac(context: Context): String? =
        runCatching { prefs(context).getString(KEY_REMEMBERED, null) }.getOrNull()?.let(::normalizeMac)

    private fun resolveViaSettings(context: Context): String? =
        try {
            Settings.Secure
                .getString(context.contentResolver, "bluetooth_address")
                ?.takeIf { MAC_REGEX.matches(it) }
                ?.let(::normalizeMac)
        } catch (_: Exception) {
            null
        }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private const val PREFS = "device_identity"
    private const val KEY_MANUAL = "manual_bluetooth_mac"
    private const val KEY_CONFIRMED = "confirmed_bluetooth_mac"
    private const val KEY_REMEMBERED = "resolved_bluetooth_mac"
}
