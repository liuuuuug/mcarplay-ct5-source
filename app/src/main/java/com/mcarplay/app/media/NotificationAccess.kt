package com.mcarplay.app.media

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings

/**
 * 通知使用权的查询与设置页入口（音乐卡与 CarWith 入口阶段诊断的共同前置条件）。
 *
 * 免 Shizuku 版本不做静默授权：用户需要在系统「通知使用权」页手动开启一次，
 * [isGrantedInSettings] 负责显示当前状态，[openSettings] 负责给出入口。
 */
object NotificationAccess {
    /** 进程内上一次确认到的授权状态（服务 onListenerConnected 也会更新它）。 */
    @Volatile
    var granted: Boolean = false
        private set

    /** 服务连接回调里调用：系统已认可授权。 */
    internal fun markGranted() {
        granted = true
    }

    /** 本应用监听器组件（`包/类` 形式）。 */
    fun componentSpec(context: Context): String = ComponentName(context, MediaListenerService::class.java).flattenToString()

    /**
     * 从系统设置串判断本应用是否已在授权列表里。
     *
     * 系统把多个监听器用 `:` 拼成一个字符串（`包/类:包/类:…`），
     * **必须按条目精确比对**——用 `contains(包名)` 会误判（别的应用名恰好包含同一前缀时）。
     */
    internal fun isGrantedIn(
        enabledListeners: String?,
        componentSpec: String,
    ): Boolean =
        enabledListeners
            ?.split(':')
            ?.any { it.trim().equals(componentSpec, ignoreCase = true) } == true

    /**
     * 直接从系统安全设置读取授权状态；不需要 Shizuku，也不会触发 shell。
     *
     * 界面用它显示当前状态。这里只回答「在不在授权列表里」，监听器是否已绑定
     * 由 [MediaListenerService] 的连接回调决定。
     */
    fun isGrantedInSettings(context: Context): Boolean =
        isGrantedIn(
            Settings.Secure.getString(context.contentResolver, ENABLED_NOTIFICATION_LISTENERS),
            componentSpec(context),
        )

    /**
     * 打开系统「通知使用权」页，优先直达本应用，ROM 不认时回退到监听器列表页。
     *
     * 免 Shizuku 版本无法静默授予，界面需要给出明确的设置入口（issue #51）。
     *
     * @return true = 至少有一个设置页成功启动
     */
    fun openSettings(context: Context): Boolean {
        val spec = componentSpec(context)
        return listenerSettingsTargets(spec).any { (action, componentExtra) ->
            val intent =
                Intent(action)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .apply {
                        if (componentExtra != null) {
                            // AOSP Settings 用 getStringExtra 读取，必须传扁平化字符串而不是 ComponentName。
                            putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, componentExtra)
                        }
                    }
            runCatching { context.startActivity(intent) }.isSuccess
        }
    }

    /**
     * 设置页目标：先直达本应用（附带扁平化组件名），再回退到监听器列表（无 extra）。
     *
     * extra 的值必须是 `包/类` 字符串——传 [ComponentName] 时 AOSP Settings 读不到，
     * 详情页无法定位监听器，而且 startActivity 仍然成功，列表页回退不会触发。
     */
    internal fun listenerSettingsTargets(componentSpec: String): List<Pair<String, String?>> =
        listOf(
            Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS to componentSpec,
            Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS to null,
        )

    /** 服务连接状态（[MediaListenerService.onListenerConnected] 调用）。 */
    @Volatile
    private var serviceConnected: Boolean = false

    internal fun markConnected() {
        serviceConnected = true
    }

    internal fun markDisconnected() {
        serviceConnected = false
    }

    /** `Settings.Secure` 中保存通知监听器授权列表的键。 */
    private const val ENABLED_NOTIFICATION_LISTENERS = "enabled_notification_listeners"
}
