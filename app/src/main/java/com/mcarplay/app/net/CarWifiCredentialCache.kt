package com.mcarplay.app.net

import android.content.Context
import com.mcarplay.app.iap2.Iap2SenderSession

/**
 * 最近一次 0x4301/0x5703 下发的车机热点凭据缓存（仅本应用私有目录）。
 *
 * 用途：车机热点被断开（熄火/离开范围/蓝牙先断）后，下一轮蓝牙 ACL 连上时
 * 不需要等车机重新跑完 iAP2 才能入网——先用缓存向系统注册
 * [CarWifiSuggestion]，系统自动关联热点，实现「断开热点也能自愈重连」。
 * 一旦新一轮收到完整凭据就覆盖；凭据失效时由入网失败路径 [clear] 清掉。
 */
object CarWifiCredentialCache {
    private const val PREFS = "ct5_car_wifi_cache"
    private const val KEY_SSID = "ssid"
    private const val KEY_PASS = "passphrase"
    private const val KEY_SECURITY = "security"
    private const val KEY_CHANNEL = "channel"

    fun save(
        context: Context,
        wifi: Iap2SenderSession.WifiConfiguration,
    ) {
        if (wifi.ssid.isBlank()) return
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SSID, wifi.ssid)
            .putString(KEY_PASS, wifi.passphrase)
            .putInt(KEY_SECURITY, wifi.securityType)
            .putInt(KEY_CHANNEL, wifi.channel)
            .apply()
    }

    fun load(context: Context): Iap2SenderSession.WifiConfiguration? {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ssid = prefs.getString(KEY_SSID, null)?.takeIf { it.isNotBlank() } ?: return null
        return Iap2SenderSession.WifiConfiguration(
            ssid = ssid,
            passphrase = prefs.getString(KEY_PASS, "").orEmpty(),
            channel = prefs.getInt(KEY_CHANNEL, 0),
            securityType = prefs.getInt(KEY_SECURITY, 2),
        )
    }

    fun clear(context: Context) {
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .apply()
    }
}
