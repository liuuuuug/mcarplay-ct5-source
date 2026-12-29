package com.mcarplay.app.ct5

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.mcarplay.app.carlife.CarLifeLauncher
import com.mcarplay.app.net.CarWifiSuggestion
import com.mcarplay.app.settings.InternetNetwork
import com.mcarplay.app.settings.InternetNetworkPrefs
import com.mcarplay.app.util.DeviceIdentity

/**
 * 小米手机（HyperOS / MIUI）运行 CT5 CarWith 桥接的环境自检与操作指引。
 *
 * 免 Shizuku 版的两个关键前置：
 *  1. 手动填写本机蓝牙 MAC（免无线调试拿不到系统蓝牙地址，CT5 需要真实 MAC 才下发 0x4301）；
 *  2. 默认走「应用专属网络」：车机热点没有外网，只对本应用可见，手机 4G/5G 保持默认路由。
 *
 * **「手机连车机热点后自己没网」的根因**：车机热点一旦成为系统级 Wi-Fi，HyperOS 会把
 * 默认路由切过去（或由「WLAN 助理」判定无互联网后自动断开），导致全机断网/投屏中断。
 * 默认关掉主页「车机热点自动入网」即可避免；只有需要免弹窗自动重连时才开启它，
 * 并按下方步骤关闭 HyperOS 的智能切网。
 *
 * HyperOS 的后台冻结仍是该类投屏最常见的失败原因：未加入电池优化白名单时
 * 锁屏约 9 秒冻结进程并切断网络，车机随即退出 CarPlay。
 */
object XiaomiHyperOsGuide {
    data class Check(
        val id: String,
        val label: String,
        val ok: Boolean,
        val action: String,
    )

    fun isXiaomi(): Boolean {
        val maker = Build.MANUFACTURER.orEmpty().lowercase()
        return maker.contains("xiaomi") || maker.contains("redmi") || maker.contains("poico")
    }

    fun checks(context: Context): List<Check> {
        val pm = context.packageManager
        val power = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val ignoringBattery = power?.isIgnoringBatteryOptimizations(context.packageName) == true
        val listeners = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
        val notificationAccess = listeners.contains(context.packageName)
        val hasCarWith = runCatching { pm.getPackageInfo(CarLifeLauncher.CARWITH_PACKAGE, 0) }.isSuccess
        val btPermission =
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        val wifiPermission =
            if (Build.VERSION.SDK_INT >= 33) {
                ContextCompat.checkSelfPermission(context, Manifest.permission.NEARBY_WIFI_DEVICES) == PackageManager.PERMISSION_GRANTED
            } else {
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
            }
        val audioPermission =
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val manualMac = DeviceIdentity.manualMac(context)
        val autoJoin = InternetNetworkPrefs.get(context) == InternetNetwork.CAR
        val suggestionAuthorized = CarWifiSuggestion.isAuthorized(context)

        return listOf(
            Check(
                id = "bt_mac",
                label = "本机蓝牙地址（免 Shizuku 必填）",
                ok = manualMac != null,
                action =
                    if (manualMac != null) {
                        "已填写：$manualMac（CT5 用它下发 0x4301 热点凭据）"
                    } else {
                        "主页「本机蓝牙地址」点一次填写：手机蓝牙设置里查看，或从路由器/车机已配对设备里查"
                    },
            ),
            Check(
                id = "hotspot_scope",
                label =
                    if (autoJoin) {
                        "车机热点自动入网（系统级，可能影响手机上网）"
                    } else {
                        "投屏热点作用域：仅本应用（推荐，手机不断网）"
                    },
                ok = if (autoJoin) suggestionAuthorized else true,
                action =
                    if (autoJoin) {
                        if (suggestionAuthorized) {
                            "已授权自动重连；注意车机无外网时系统可能把它当默认网络——若手机断网，请关闭主页「车机热点自动入网」并关闭 WLAN 助理"
                        } else {
                            "第一次连接时在系统通知里点「允许 / 添加网络」一次；之后自动重连"
                        }
                    } else {
                        "车机 Wi-Fi 只绑定本应用投屏，手机 4G/5G 仍是默认网络；首次加入需点一次系统确认框，提示无互联网时选「保持连接」"
                    },
            ),
            Check(
                id = "carwith",
                label = "小米 CarWith（${CarLifeLauncher.CARWITH_PACKAGE}）",
                ok = hasCarWith,
                action = if (hasCarWith) "已安装" else "在小米应用商店安装/启用 CarWith 并更新到最新版",
            ),
            Check(
                id = "battery",
                label = "HyperOS 电池优化豁免",
                ok = ignoringBattery,
                action = if (ignoringBattery) "已豁免" else "设置 → 应用设置 → 本应用 → 省电策略 → 无限制",
            ),
            Check(
                id = "bluetooth",
                label = "蓝牙连接权限",
                ok = btPermission,
                action = if (btPermission) "已授权" else "首次启动时允许蓝牙权限",
            ),
            Check(
                id = "wifi",
                label = "附近 Wi-Fi 设备权限",
                ok = wifiPermission,
                action = if (wifiPermission) "已授权" else "Android 13+ 授权「附近 Wi-Fi 设备」，Android 12 授权「位置信息」",
            ),
            Check(
                id = "audio",
                label = "录音 / 音频捕获权限",
                ok = audioPermission,
                action = if (audioPermission) "已授权" else "允许录音权限以把导航和媒体声音送到车机",
            ),
            Check(
                id = "notifications",
                label = "通知使用权（媒体信息，可选）",
                ok = notificationAccess,
                action = if (notificationAccess) "已授权" else "设置 → 通知 → 通知使用权 → 开启本应用（用于歌名/歌词）",
            ),
        )
    }

    /** 停车状态下的连接步骤，针对 CT5 33 英寸车机与小米 HyperOS（全程免 Shizuku、车机无外网）整理。 */
    fun connectionSteps(): List<String> =
        listOf(
            "1. 手机系统蓝牙与 CT5 完成配对；在本应用「本机蓝牙地址」填写真实 MAC（免无线调试必须填一次）。",
            "2. 在手机 WLAN 里「忘记」CT5 热点，切勿手动连接；保持蓝牙与 WLAN 开启，电池优化设为「无限制」。",
            "3. 【关键】主页保持「车机热点自动入网」关闭（默认）：车机 Wi-Fi 只对本应用可见，手机 4G/5G 仍是默认网络，连热点不会让手机断网。",
            "4. HyperOS 进 设置 → WLAN → WLAN 助理（或「智能网络连接/网络切换」），关闭「智能切换移动数据」「自动避开无网 Wi-Fi」类选项；开发者选项里可开「移动数据始终开启」。",
            "5. 车机进入「移动设备 → 添加新设备 → Apple CarPlay（无线）」配对模式；打开小米 CarWith 停在「无线连接 / 正在连接」页面。",
            "6. 回到本应用，车型适配选「凯迪拉克 CT5 · 33英寸 (A2LL)」，点「启动连接」；首次会弹一次系统「加入网络」确认框，点允许，提示「无互联网」时选「保持连接」。",
            "7. 车机热点没有流量完全不影响投屏：AirPlay 视频/音频/触控都在手机与车机的局域网内跑；若此时全机断网，说明系统把无网热点当成了默认网络——回第 3/4 步关闭自动入网与 WLAN 助理。",
            "8. 出画后在 CarWith 设置里把帧率调到 60 帧、分辨率保持默认；若卡顿，在本应用「画面与编码」把分辨率调到 80%（1516x444），左侧铺满、只避让右侧曲面。",
            "9. 断开后无需删配对：0x4301 凭据已缓存，蓝牙重连会自动恢复；若仍失败，检查「本机蓝牙地址」、电池优化白名单，以及是否误开了「车机热点自动入网」。",
        )

    /** 「手机连车机热点后自己没网」的定点排障清单。 */
    fun noInternetTroubleshooting(): List<String> =
        listOf(
            "· 首选：关闭主页「车机热点自动入网」，改用应用专属网络（只绑定本应用投屏，系统默认网络仍是手机 4G/5G）。",
            "· 若已自动入网：手机 WLAN 里「忘记」CT5 热点，并在系统通知/网络建议里撤销本应用添加的网络。",
            "· HyperOS 关闭 WLAN 助理 →「智能切换移动数据」「自动选择最佳 WLAN」「避开无互联网网络」；开发者选项开「移动数据始终开启」。",
            "· 弹「此网络无法访问互联网」时选「保持连接 / 仍要连接」，不要选「切换到移动数据」。",
            "· 开启自动入网只为了免弹窗自动重连，代价是系统可能把无外网热点当默认网络；车机无流量时建议保持关闭。",
        )
}
