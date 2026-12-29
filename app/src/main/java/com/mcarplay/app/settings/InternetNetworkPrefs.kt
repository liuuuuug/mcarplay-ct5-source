package com.mcarplay.app.settings

import android.content.Context

/** Which network may carry Internet traffic while the car hotspot is in use. */
enum class InternetNetwork(
    val storageValue: String,
) {
    PHONE("phone"),
    CAR("car"),
}

/**
 * Internet routing preference for the next connection.
 *
 * `PHONE` (default) requests app-private Wi-Fi. Android independently chooses
 * the default Internet network for other apps. `CAR` keeps the system-level Wi-Fi join, so Android may use the car
 * hotspot as its default network. It cannot change routing of an
 * already-established session, hence "next connection".
 */
object InternetNetworkPrefs {
    val DEFAULT = InternetNetwork.PHONE

    private const val PREFS_NAME = "settings"
    private const val KEY_NETWORK = "internet_network"

    fun get(context: Context): InternetNetwork =
        parse(
            context
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_NETWORK, null),
        )

    fun set(
        context: Context,
        network: InternetNetwork,
    ) {
        context
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_NETWORK, network.storageValue)
            .apply()
    }

    internal fun parse(value: String?): InternetNetwork = InternetNetwork.entries.firstOrNull { it.storageValue == value } ?: DEFAULT
}

/**
 * 无 Shizuku 时代的入网策略（纯函数，可单测）。
 *
 * **车机热点没有外网，绝不能让它成为系统默认网络**：HyperOS 在连上无互联网 Wi-Fi 后
 * 会把默认路由切过去（或由「WLAN 助理」直接拆链），表现就是用户看到的
 * 「手机连车机热点后自己也没网了」。因此默认 PHONE 模式强制走
 * `WifiNetworkSpecifier` 应用专属网络——该网络只对本进程可见、不保存、
 * 不成为默认网络，手机 4G/5G 与其它 App 完全不受影响。
 *
 * 只有用户显式开启「车机热点自动入网」(CAR) 时才注册
 * [com.mcarplay.app.net.CarWifiSuggestion] 系统网络建议：换取免弹窗自动重连，
 * 代价是系统可能把无外网热点当默认网络。两种模式都移除
 * `NET_CAPABILITY_INTERNET`，投屏本身都不需要车机有流量。
 */
object InternetNetworkPolicy {
    /** 不再存在 `cmd wifi` shell 静默路径，恒为 false。 */
    fun useSystemWifi(
        network: InternetNetwork,
        shizukuReady: Boolean,
    ): Boolean = false

    /** 仅 CAR 模式允许采纳系统级 Wi-Fi；PHONE 模式必须走应用专属网络，否则手机会断网。 */
    fun allowExistingSystemWifi(network: InternetNetwork): Boolean = network == InternetNetwork.CAR

    /** 无 shell 兜底可用，恒为 false。 */
    fun allowSystemFallback(network: InternetNetwork): Boolean = false

    /** 是否注册系统网络建议（免弹窗自动重连）；PHONE 模式必须清除，避免系统继续自动连无网热点。 */
    fun shouldRegisterSuggestion(network: InternetNetwork): Boolean = network == InternetNetwork.CAR
}
