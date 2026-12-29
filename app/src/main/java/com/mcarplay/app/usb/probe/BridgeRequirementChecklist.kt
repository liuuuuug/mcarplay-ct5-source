package com.mcarplay.app.usb.probe

import com.mcarplay.app.carlife.CarLifeChannel
import com.mcarplay.app.compat.Ct5Profile
import com.mcarplay.app.iap2.Iap2MessageIds

/**
 * 「桥接需要的信息」核对表：把探针抓到的事实映射到主工程实际消费这些字段的地方。
 *
 * 无线连接失败时最难的从来不是「再试一次」，而是不知道车机到底要什么：
 * 身份、两份消息清单、热点凭据、AirPlay 端点、HID 描述符、显示几何、CarLife 触摸端口……
 * 本表逐项标注「抓到 / 推断 / 缺失」+ 缺失兜底 + 实际影响，导出后可直接比对主工程日志。
 */
enum class RequirementStatus(
    val label: String,
) {
    CAPTURED("已抓到"),
    INFERRED("按规则推断"),
    MISSING("缺失"),
}

data class RequirementItem(
    val key: String,
    val title: String,
    /** 主工程里消费这个字段的模块/文件。 */
    val usedBy: String,
    val status: RequirementStatus,
    /** 脱敏后的可读值；不含 SSID/密码/MAC/密钥原文。 */
    val value: String,
    val source: String,
    val fallback: String,
    val riskIfMissing: String,
)

object BridgeRequirementChecklist {
    fun build(
        device: UsbDeviceFacts?,
        frames: List<Iap2ProbeFrame>,
        info: AirPlayInfoFacts?,
    ): List<RequirementItem> {
        val identification = Iap2ProbeDecoder.identification(frames)
        val credentials = Iap2ProbeDecoder.credentials(frames)
        val ids = Iap2ProbeDecoder.messageIds(frames)
        val caps = UsbInterfaceClassifier.capabilities(device)
        val isCt5 =
            Ct5Profile.isCadillacA2LL(identification?.manufacturer, identification?.model) ||
                Ct5Profile.isCadillacA2LLIdentity(identification?.identityText)
        val items = ArrayList<RequirementItem>()

        items +=
            item(
                key = "IDENTITY",
                title = "车机身份 manufacturer / model",
                usedBy = "compat/ReceiverCompatibility.kt、compat/Ct5Profile.kt",
                status =
                    if (identification?.model !=
                        null
                    ) {
                        RequirementStatus.CAPTURED
                    } else if (isCt5) {
                        RequirementStatus.INFERRED
                    } else {
                        RequirementStatus.MISSING
                    },
                value =
                    if (identification != null) {
                        "manufacturer=${identification.manufacturer.orEmpty()} model=${identification.model.orEmpty()} name=${identification.name.orEmpty()}"
                    } else if (isCt5) {
                        "${Ct5Profile.MANUFACTURER} / ${Ct5Profile.MODEL}（按桌面适配推断）"
                    } else {
                        ""
                    },
                source = "iAP2 0x1D01 参数 0/1/2",
                fallback = "主工程按 0x1D01 自报身份自动判定；无线会话里仍会拿到，探针抓不到不影响连接",
                riskIfMissing = "拿不到就无法启用 CT5 专属白名单（抑制 0xA100/0xFFFA/0xFFF0），可能出现出画约 20 秒断连",
            )

        items +=
            item(
                key = "IAP2_SEND_LIST",
                title = "0x1D01 参数 6「车机可发送」消息清单",
                usedBy = "iap2/Iap2SenderSession.kt（是否等 0x4301 / 0x6800）",
                status = if (identification?.sendListDeclared == true) RequirementStatus.CAPTURED else RequirementStatus.MISSING,
                value = Iap2ProbeDecoder.hexIds(identification?.accessorySendIds.orEmpty()),
                source = "iAP2 0x1D01 参数 6",
                fallback = "清单缺席时按固定窗口等待（旧行为），不会阻断连接，只是多等 6~10 秒",
                riskIfMissing = "无法判断车机是否会发 0x4301 / 0x6800，可能空等到超时",
            )

        items +=
            item(
                key = "IAP2_RECV_LIST",
                title = "0x1D01 参数 7「车机可接收」消息清单",
                usedBy = "iap2/Iap2SenderSession.kt（0x4E0D/0x4E0C 声明裁剪、0x4300 时序）",
                status = if (identification?.receiveListDeclared == true) RequirementStatus.CAPTURED else RequirementStatus.MISSING,
                value = Iap2ProbeDecoder.hexIds(identification?.accessoryReceiveIds.orEmpty()),
                source = "iAP2 0x1D01 参数 7",
                fallback = "缺席时不启用白名单裁剪；CT5 会按 Ct5Profile.shouldSuppressUndeclaredBurst 兜底",
                riskIfMissing = "通用 Cinemo 车机对未声明的通知类消息敏感，未裁剪可能导致 0.1 秒内请求重连",
            )

        items +=
            item(
                key = "WIFI_CREDENTIALS",
                title = "车机热点 SSID / 密码 / 信道",
                usedBy = "net/CarWifiCredentialCache.kt、net/CarWifiSuggestion.kt（WifiNetworkSpecifier）",
                status = if (credentials != null) RequirementStatus.CAPTURED else RequirementStatus.MISSING,
                value =
                    if (credentials != null) {
                        "来自 0x%04X；SSID=%s 密码=%s 信道参数=%s；字段形状 %s".format(
                            credentials.sourceMessageId,
                            if (credentials.ssidPresent) "有" else "无",
                            if (credentials.passphrasePresent) "有" else "无/开放热点",
                            if (credentials.channelPresent) "有" else "无",
                            credentials.fieldShapes,
                        )
                    } else {
                        ""
                    },
                source = "iAP2 0x5703 或 0x4301 参数组 1",
                fallback = "无线链路里由 0x4300→0x4301 缓存自愈；免 Shizuku 模式默认走应用专属网络，不会把无外网热点设为默认网络",
                riskIfMissing = "手机无法加入车机 Wi-Fi；无线 CarPlay 必须有 Wi-Fi 直连，热点只能无感化不能完全去掉",
            )

        items +=
            item(
                key = "AIRPLAY_ENDPOINT",
                title = "0x4301 AirPlay 端口 / 地址 / 源版本",
                usedBy = "airplay/AirPlayClient.kt（/info、SETUP、视频流）",
                status =
                    if (Iap2MessageIds.CARPLAY_START_SESSION in ids) {
                        RequirementStatus.CAPTURED
                    } else if (caps.anyNetwork) {
                        RequirementStatus.INFERRED
                    } else {
                        RequirementStatus.MISSING
                    },
                value = if (Iap2MessageIds.CARPLAY_START_SESSION in ids) "0x4301 已抓到（参数形状见帧表）" else "按 USB 网卡推断存在 AirPlay 承载",
                source = "iAP2 0x4301；或 CDC-NCM/RNDIS 接口",
                fallback = "无线会话里由 0x4301 直接下发；探针阶段可不做此步",
                riskIfMissing = "无法建立 AirPlay 主会话，出画失败",
            )

        items +=
            item(
                key = "BT_MAC",
                title = "本机真实蓝牙 MAC（0x4300 的传输标识）",
                usedBy = "iap2/Iap2SenderSession.sendCarPlayAvailability()、_carplay-ctrl 广播 id",
                status = RequirementStatus.INFERRED,
                value = "免 Shizuku 后无法由 App 静默读取，需在主页手动填写一次（真实地址，非随机化地址）",
                source = "车机侧通过 0x4300 group1 校验；探针不读取也不导出本机 MAC",
                fallback = "主工程已提供一次性手动填写入口（CT5 指引页）",
                riskIfMissing = "真车会校验传输标识，填错或随机地址会导致 0x4301 不来",
            )

        items +=
            item(
                key = "HID_DESCRIPTOR",
                title = "/info HID 描述符与触摸坐标逻辑范围",
                usedBy = "input/TouchReports.coordinateRange()、input/TouchDomainMapping.kt",
                status =
                    if (info?.hasHidDescriptor ==
                        true
                    ) {
                        RequirementStatus.CAPTURED
                    } else if (isCt5) {
                        RequirementStatus.INFERRED
                    } else {
                        RequirementStatus.MISSING
                    },
                value =
                    if (info != null && info.hasHidDescriptor) {
                        "hidDevices=${info.hidDeviceCount} 描述符=${info.hidDescriptorCount} X上限=${info.hidCoordinateMaxX ?: "未给"} Y上限=${info.hidCoordinateMaxY ?: "未给"}"
                    } else if (isCt5) {
                        "CT5 已知 X 逻辑上限 ${Ct5Profile.TOUCH_LOGICAL_MAX_X}（屏幕仅 ${Ct5Profile.DISPLAY_WIDTH} 像素，须归一化）"
                    } else {
                        ""
                    },
                source = "AirPlay /info 的 hidDevices/hids/hid",
                fallback = "描述符缺失时 TouchDomainMapping 用观测域兜底；但回退域可能停在 1895，右半屏坐标会被钳到最右缘",
                riskIfMissing = "触控偏移/右半屏点不到；且双指取决于 /info 是否上报两槽 HID 描述符，App 侧无解",
            )

        items +=
            item(
                key = "DISPLAY_GEOMETRY",
                title = "/info displays 画布尺寸、type、safeArea",
                usedBy = "compat/Ct5Profile.safeAreaFor()、scaledVideoSize()、airplay/VideoSender.kt",
                status =
                    if (info?.displayWidth !=
                        null
                    ) {
                        RequirementStatus.CAPTURED
                    } else if (isCt5) {
                        RequirementStatus.INFERRED
                    } else {
                        RequirementStatus.MISSING
                    },
                value =
                    if (info?.displayWidth != null) {
                        "${info.displayWidth}×${info.displayHeight ?: "?"} type=${info.displayType ?: "?"} safeArea=${info.hasSafeArea} viewAreas=${info.hasViewAreas}"
                    } else if (isCt5) {
                        "${Ct5Profile.DISPLAY_WIDTH}×${Ct5Profile.DISPLAY_HEIGHT} 全流铺满；仅避让右侧 374px 曲面"
                    } else {
                        ""
                    },
                source = "AirPlay /info displays[0]",
                fallback = "主工程按手机分辨率兜底；CT5 已固化安全区规则（左/上/下铺满，不产生 178px 黑边）",
                riskIfMissing = "编码分辨率与车机不匹配，可能出现黑边、裁切或低帧率",
            )

        items +=
            item(
                key = "CARLIFE_TOUCH",
                title = "CarLife 触摸通道端口与双指支持",
                usedBy = "carlife/CarLifeTouch.kt、CarLifeProtocol.TOUCH_ACTION(425985)、session/EventCommandRouter.kt",
                status = RequirementStatus.INFERRED,
                value = "TOUCH=${CarLifeChannel.TOUCH.port}（其余通道 ${CarLifeChannel.entries.joinToString(
                    " ",
                ) { "${it.name}=${it.port}" }}）；TOUCH_ACTION(425985) / 0x68001 复合动作已接入",
                source = "主工程协议常量（车机侧 7 路监听全连才出画）",
                fallback = "单指路径保持旧行为；无第二槽时全槽派发只发槽 0",
                riskIfMissing = "车机点击/缩放失效；导出日志搜 `EVENT: 触摸 #1` 可确认第二槽是否到达",
            )

        items +=
            item(
                key = "USB_IAP2",
                title = "USB 上的 iAP2 bulk 控制接口",
                usedBy = "usb/probe/UsbProbeScanner.kt（抓 0x1D01/0x4301 帧）",
                status = if (caps.iap2OverUsb) RequirementStatus.CAPTURED else RequirementStatus.MISSING,
                value = if (caps.iap2OverUsb) "厂商类 0xFF/0xF0 + bulk IN/OUT 对已枚举" else InterfaceRole.IAP2_OVER_USB.bridgeMeaning,
                source = "USB 接口描述符 bInterfaceClass/SubClass + 端点",
                fallback = "若车机是 USB 主机（CarPlay 有线形态），普通 App 只能看到自身设备侧，读不到车机发的 ep0 请求；需 root/USB gadget 或对照真 iPhone/有线转无线盒子",
                riskIfMissing = "数据线只能拿到描述符，拿不到 iAP2 应用帧；此时报告仍有接口枚举与结论价值",
            )

        items +=
            item(
                key = "USB_NETWORK",
                title = "USB 网卡（CDC-NCM / RNDIS）",
                usedBy = "airplay/AirPlayClient.kt（IP 承载）、可选 /info HTTP 探测",
                status = if (caps.anyNetwork) RequirementStatus.CAPTURED else RequirementStatus.MISSING,
                value = caps.summary,
                source = "USB 接口描述符",
                fallback = "无线路径由车机 Wi-Fi 热点承载，USB 网卡不是必需项",
                riskIfMissing = "无法通过数据线直连去 GET /info 补 HID 描述符，只能等无线会话的 /info",
            )

        items +=
            item(
                key = "USB_AOA",
                title = "AOA 配件模式 / CarLife 有线接口",
                usedBy = "usb/probe/UsbProbeScanner.kt（AOA GET_PROTOCOL）、carlife 通道",
                status =
                    if (caps.aoaAccessory ||
                        device?.aoaProtocolVersion != null
                    ) {
                        RequirementStatus.CAPTURED
                    } else {
                        RequirementStatus.MISSING
                    },
                value =
                    buildList {
                        device?.aoaProtocolVersion?.let { add("GET_PROTOCOL 版本=$it") }
                        if (caps.aoaAccessory) add("AOA 配件接口已枚举")
                    }.joinToString("; "),
                source = "AOA 控制请求 0xC0/51 与 18D1:2D00/2D01",
                fallback = "探针只发只读的 GET_PROTOCOL，不触发 START_ACCESSORY（避免改变车机状态）",
                riskIfMissing = "车机没进配件模式，数据线可能只被识别成充电/MTP",
            )

        items +=
            item(
                key = "CT5_BURST_POLICY",
                title = "CT5 未声明突发消息抑制规则",
                usedBy = "compat/Ct5Profile.kt、airplay/VirtualIap2Link.suppressUndeclaredBurst",
                status = if (isCt5) RequirementStatus.INFERRED else RequirementStatus.MISSING,
                value =
                    if (isCt5) {
                        "抑制 " + Ct5Profile.UNDECLARED_BURST_BLOCKLIST.joinToString(" ") { "0x%04X".format(it) } +
                            "；按 0x1D01 可收清单裁剪 0x4E0D/0x4E0C"
                    } else {
                        ""
                    },
                source = "车型规则（未依赖探针抓包）",
                fallback = "非 CT5 车机不启用该规则，不影响连接",
                riskIfMissing = "CT5 上未抑制会出现出画约 20 秒断连",
            )

        return items
    }

    /** 按当前抓到的东西给出可执行的下一步，而不是泛泛的「请重试」。 */
    fun nextSteps(
        device: UsbDeviceFacts?,
        frames: List<Iap2ProbeFrame>,
        info: AirPlayInfoFacts?,
    ): List<String> {
        val caps = UsbInterfaceClassifier.capabilities(device)
        val steps = ArrayList<String>()
        when {
            device == null ->
                steps += "未枚举到 USB 设备：确认数据线支持数据（不是纯充电线）、手机 USB 为「传输文件」模式；小米机型通常需 OTG 开关，必要时换 OTG 转接头让手机做主机。"
            caps.mediaOnly ->
                steps += "车机只暴露 MTP/大容量存储接口：说明它没进 CarPlay/CarLife 模式。在车机屏上切到 CarPlay 或 CarLife/亿连有线入口后再插线重扫。"
            device.role == UsbLinkRole.DEVICE_ONLY ->
                steps += "当前手机是 USB 设备、车机是主机：普通 App 读不到车机发出的 ep0 控制请求（需 root/USB gadget）。这是权限边界，不是探针故障。"
        }
        if (frames.isEmpty()) {
            steps += "未抓到 iAP2 应用帧：车机作为主机时不会把 0x1D01/0x4301 发给手机侧 bulk；可改用主工程无线连接的诊断日志（含完整 0x1D01 双清单）比对，或用有线转无线盒子/真 iPhone 做对照抓包。"
        }
        if (info == null || !info.hasHidDescriptor) {
            steps += "HID 描述符仍未取得：若 USB 网卡已建立 IP 网络，可在探针页填车机 IP 做一次 /info 探测；否则等无线会话的 /info，导出日志搜 TOUCH-DOMAIN 看观测域兜底是否生效。"
        }
        steps += "把本页导出的报告与主工程「诊断报告」一起发回对照：重点看两份 0x1D01 清单、0x4301 是否到达、WIFI_JOIN_FAILED 与 SETUP 500。"
        return steps
    }

    fun capturedCount(items: List<RequirementItem>): Int = items.count { it.status == RequirementStatus.CAPTURED }

    fun missingCount(items: List<RequirementItem>): Int = items.count { it.status == RequirementStatus.MISSING }

    private fun item(
        key: String,
        title: String,
        usedBy: String,
        status: RequirementStatus,
        value: String,
        source: String,
        fallback: String,
        riskIfMissing: String,
    ) = RequirementItem(key, title, usedBy, status, value, source, fallback, riskIfMissing)
}
