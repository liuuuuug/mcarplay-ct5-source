package com.mcarplay.app.net

import android.content.Context
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSuggestion
import android.os.Build
import com.mcarplay.app.iap2.Iap2SenderSession

/**
 * 免 Shizuku、免 shell 的车机热点自动入网引擎。
 *
 * 设计目标（CT5 / HyperOS、车机热点无互联网）：
 *  - 用 Android 公共 API [WifiNetworkSuggestion] 替代 `cmd wifi connect-network`：
 *    用户只需要在系统首次通知里确认一次「添加网络」，之后蓝牙连上车机时系统
 *    自动关联热点，**0 弹窗、0 无线调试、0 root**；
 *  - 建议只声明 SSID/PSK，不声明 `NET_CAPABILITY_INTERNET`——车机热点没有流量
 *    不影响投屏，也不抢手机自己的 4G/5G 默认路由；
 *  - 会话结束后**不移除**建议与凭据缓存，使车机热点断开后下次蓝牙重连可自动恢复，
 *    解决「断开热点就断、必须删配对重配」的问题。
 */
object CarWifiSuggestion {
    enum class Status {
        /** 建议已在系统中生效，等待/已自动关联。 */
        REGISTERED,

        /** 已提交，但用户尚未在系统通知中确认（一次性）。 */
        NEEDS_USER_APPROVAL,

        /** 系统不支持或 SSID/密码不可表达，交还给 WifiNetworkSpecifier 路径。 */
        UNSUPPORTED,

        /** 提交失败。 */
        FAILED,
    }

    /** WEP（1）无法用 WifiNetworkSuggestion 表达，其余安全类型均可。 */
    fun securitySupported(securityType: Int): Boolean = securityType != 1

    /** 把 iAP2 0x4301/0x5703 下发的凭据转成系统网络建议；开放/WPA2/WPA3 均可表达，WEP 返回 null。 */
    fun buildSuggestion(wifi: Iap2SenderSession.WifiConfiguration): WifiNetworkSuggestion? {
        if (!securitySupported(wifi.securityType)) return null
        return runCatching {
            val builder = WifiNetworkSuggestion.Builder().setSsid(wifi.ssid)
            val open = wifi.passphrase.isEmpty() || wifi.securityType == 0
            when {
                open -> Unit
                wifi.securityType == 4 -> builder.setWpa3Passphrase(wifi.passphrase)
                else -> builder.setWpa2Passphrase(wifi.passphrase)
            }
            // 不强制交互：系统可在后台自动连接，避免每次弹确认框。
            builder.setIsAppInteractionRequired(false)
            builder.build()
        }.getOrNull()
    }

    /** 注册建议；重复注册同一 SSID 是幂等的，不会叠加弹窗。 */
    fun register(
        context: Context,
        wifi: Iap2SenderSession.WifiConfiguration,
    ): Status {
        val manager = wifiManager(context) ?: return Status.UNSUPPORTED
        val suggestion = buildSuggestion(wifi) ?: return Status.UNSUPPORTED
        val code =
            runCatching {
                manager.addNetworkSuggestions(listOf(suggestion))
            }.getOrElse { return Status.FAILED }
        return when (code) {
            WifiManager.STATUS_NETWORK_SUGGESTIONS_SUCCESS -> {
                if (hasSuggestion(context, wifi.ssid)) Status.REGISTERED else Status.NEEDS_USER_APPROVAL
            }
            WifiManager.STATUS_NETWORK_SUGGESTIONS_ERROR_ADD_DUPLICATE -> Status.REGISTERED
            else -> Status.FAILED
        }
    }

    /** 系统里是否已经存在我方提交的建议（用于区分「已授权」与「等用户点确认」）。 */
    fun hasSuggestion(
        context: Context,
        ssid: String,
    ): Boolean {
        // getNetworkSuggestions()/getWifiSsid() 都是 API 33；API 31/32 上只能走
        // WifiNetworkSpecifier 应用专属网络路径，不做系统级建议查询。
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        val manager = wifiManager(context) ?: return false
        return runCatching {
            manager.networkSuggestions.any { it.wifiSsid?.toString()?.trim('"') == ssid }
        }.getOrDefault(false)
    }

    /** 用户是否已在系统通知里批准过网络建议（只要存在任意一条我方建议即视为已授权）。 */
    fun isAuthorized(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        val manager = wifiManager(context) ?: return false
        return runCatching { manager.networkSuggestions.isNotEmpty() }.getOrDefault(false)
    }

    /** 仅在用户明确要求「忘记车机」时调用，正常会话结束不清除。 */
    fun remove(
        context: Context,
        ssid: String,
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val manager = wifiManager(context) ?: return
        runCatching {
            val target =
                manager.networkSuggestions.firstOrNull {
                    it.wifiSsid?.toString()?.trim('"') == ssid
                } ?: return@runCatching
            manager.removeNetworkSuggestions(listOf(target))
        }
    }

    private fun wifiManager(context: Context): WifiManager? =
        runCatching {
            context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        }.getOrNull()
}
