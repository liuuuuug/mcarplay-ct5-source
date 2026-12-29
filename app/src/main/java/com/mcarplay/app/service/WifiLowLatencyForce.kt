package com.mcarplay.app.service

import android.content.Context

/**
 * 免 Shizuku 版本：不再执行 `cmd wifi force-low-latency-mode` shell 命令。
 *
 * 低延迟由系统 Wi-Fi 自行管理；AirPlay 视频与触控走车机热点局域网直连，
 * 不需要 shell 权限维持低延迟。保留入口签名供既有调用点使用。
 */
object WifiLowLatencyForce {
    internal val supportedForBuild: Boolean get() = false

    fun enable(context: Context) = Unit

    fun disable() = Unit

    fun restoreAfterCrash(context: Context) = Unit
}
