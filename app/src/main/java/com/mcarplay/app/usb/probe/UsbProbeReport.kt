package com.mcarplay.app.usb.probe

import com.mcarplay.app.diagnostics.DiagnosticRedactor

/** 一次探针运行的全部证据；不持有 Android 对象，可直接渲染与单测。 */
data class UsbProbeSnapshot(
    val device: UsbDeviceFacts? = null,
    val frames: List<Iap2ProbeFrame> = emptyList(),
    val info: AirPlayInfoFacts? = null,
    /** 扫描过程中的可读运行日志（已由调用方避免写入敏感值）。 */
    val runLog: List<String> = emptyList(),
    val timestampLabel: String = "",
)

/**
 * 把探针证据渲染成一份可导出的文本报告。
 *
 * 与主工程诊断报告一样走 [DiagnosticRedactor]：SSID、密码、MAC、IP、长 hex 都会被折叠。
 * 报告刻意不写「猜测连接参数」，只回答两个问题：车机暴露了哪些协议接口、桥接需要的信息齐不齐。
 */
object UsbProbeReport {
    private const val MAX_HEX_CHARS = 1024
    private const val MAX_LOG_LINES = 200

    fun render(snapshot: UsbProbeSnapshot): String {
        val device = snapshot.device
        val caps = UsbInterfaceClassifier.capabilities(device)
        val items = BridgeRequirementChecklist.build(device, snapshot.frames, snapshot.info)
        val identification = Iap2ProbeDecoder.identification(snapshot.frames)
        val credentials = Iap2ProbeDecoder.credentials(snapshot.frames)
        val classified = device?.let { UsbInterfaceClassifier.classifyAll(it) }.orEmpty()

        val text =
            buildString {
                appendLine("CT5 CarWith 桥接 · USB 数据线协议探针报告")
                appendLine("生成时间: ${snapshot.timestampLabel}")
                appendLine("用途: 无线连接失败时，用数据线直连车机，确认车机暴露的协议接口与桥接所需信息")
                appendLine()

                appendLine("===== 一、USB 连接角色与设备 =====")
                appendLine("角色: ${device?.role?.label ?: UsbLinkRole.NONE.label}")
                if (device == null) {
                    appendLine("未枚举到 USB 设备（getDeviceList / getAccessoryList 均为空）")
                } else {
                    appendLine("VID:PID = ${device.idLabel}")
                    UsbInterfaceClassifier.vendorName(device.vendorId)?.let { appendLine("厂商: $it") }
                    appendLine("设备类: 0x%02X/0x%02X/0x%02X".format(device.deviceClass, device.deviceSubclass, device.deviceProtocol))
                    appendLine(
                        "描述符字符串: manufacturer=${device.manufacturer.orEmpty()} product=${device.product.orEmpty()} serial=<omitted>",
                    )
                    appendLine("接口数: ${device.interfaces.size}")
                    appendLine("AOA GET_PROTOCOL: ${device.aoaProtocolVersion?.let { "版本 $it（车机支持配件模式）" } ?: "无响应/未启用"}")
                    if (device.role == UsbLinkRole.ACCESSORY_MODE) {
                        appendLine("配件描述: manufacturer=${device.accessoryManufacturer.orEmpty()} model=${device.accessoryModel.orEmpty()}")
                    }
                }
                appendLine()

                appendLine("===== 二、接口语义：车机暴露了什么协议接口 =====")
                appendLine("能力摘要: ${caps.summary}")
                if (classified.isEmpty()) {
                    appendLine("（无接口描述符可读）")
                } else {
                    for ((role, iface) in classified) {
                        appendLine(UsbInterfaceClassifier.describeInterface(role, iface))
                        appendLine("  桥接意义: ${role.bridgeMeaning}")
                    }
                }
                if (caps.mediaOnly) appendLine("结论: 当前只是媒体/存储模式，车机没进入 CarPlay 或 CarLife 投屏模式。")
                appendLine()

                appendLine("===== 三、iAP2 抓帧（0x4040 CSM）=====")
                appendLine("抓到帧数: ${snapshot.frames.size}")
                if (snapshot.frames.isEmpty()) {
                    appendLine("未抓到 iAP2 应用帧：车机作为 USB 主机时不会把 0x1D01/0x4301 发到手机侧 bulk 端点。")
                } else {
                    for (frame in snapshot.frames) {
                        appendLine(
                            "0x%04X %-34s body=%dB params=%s".format(frame.messageId, frame.name, frame.bodySize, frame.paramShape),
                        )
                    }
                }
                identification?.let {
                    appendLine("识别: name=${it.name.orEmpty()} model=${it.model.orEmpty()} manufacturer=${it.manufacturer.orEmpty()}")
                    appendLine("可发清单(参6, ${if (it.sendListDeclared) "已声明" else "缺席"}): ${Iap2ProbeDecoder.hexIds(it.accessorySendIds)}")
                    appendLine(
                        "可收清单(参7, ${if (it.receiveListDeclared) "已声明" else "缺席"}): ${Iap2ProbeDecoder.hexIds(it.accessoryReceiveIds)}",
                    )
                }
                credentials?.let {
                    appendLine(
                        "凭据: 来自 0x%04X SSID=%s 密码=%s 信道参数=%s 形状=%s".format(
                            it.sourceMessageId,
                            if (it.ssidPresent) "有" else "无",
                            if (it.passphrasePresent) "有" else "无/开放",
                            if (it.channelPresent) "有" else "无",
                            it.fieldShapes,
                        ),
                    )
                }
                appendLine()

                appendLine("===== 四、/info（AirPlay）摘要 =====")
                val info = snapshot.info
                if (info == null) {
                    appendLine("未取得 /info（USB 上未建立到车机 AirPlay 端口的 IP 通道，或未填写车机 IP）")
                } else {
                    appendLine(
                        "显示: ${info.displayWidth ?: "?"}×${info.displayHeight ?: "?"} type=${info.displayType ?: "?"} safeArea=${info.hasSafeArea} viewAreas=${info.hasViewAreas}",
                    )
                    appendLine(
                        "HID: hidDevices=${info.hidDeviceCount} 描述符=${info.hidDescriptorCount} " +
                            "X上限=${info.hidCoordinateMaxX ?: "未给"} Y上限=${info.hidCoordinateMaxY ?: "未给"}",
                    )
                    appendLine("顶层键: ${info.topLevelKeys.joinToString(" ")}")
                }
                appendLine()

                appendLine("===== 五、桥接需要的信息核对表 =====")
                for (item in items) {
                    appendLine("[${item.status.label}] ${item.key} · ${item.title}")
                    if (item.value.isNotEmpty()) appendLine("  值: ${item.value}")
                    appendLine("  消费方: ${item.usedBy}")
                    appendLine("  来源: ${item.source}")
                    if (item.status != RequirementStatus.CAPTURED) {
                        appendLine("  缺失兜底: ${item.fallback}")
                        appendLine("  缺失影响: ${item.riskIfMissing}")
                    }
                }
                appendLine(
                    "统计: 已抓到 ${BridgeRequirementChecklist.capturedCount(items)} / " +
                        "推断 ${items.count { it.status == RequirementStatus.INFERRED }} / " +
                        "缺失 ${BridgeRequirementChecklist.missingCount(items)}（共 ${items.size} 项）",
                )
                appendLine()

                appendLine("===== 六、下一步 =====")
                BridgeRequirementChecklist.nextSteps(device, snapshot.frames, snapshot.info).forEachIndexed { index, step ->
                    appendLine("${index + 1}. $step")
                }
                appendLine()

                appendLine("===== 七、原始证据 =====")
                device?.rawDeviceDescriptorHex?.let { appendLine("DEVICE-DESC ${it.take(MAX_HEX_CHARS)}") }
                device?.rawConfigDescriptorHex?.let { appendLine("CONFIG-DESC ${it.take(MAX_HEX_CHARS)}") }
                for ((role, iface) in classified) {
                    if (role == InterfaceRole.HID) {
                        iface.extraDescriptor?.let {
                            appendLine(
                                "HID-DESC iface#${iface.id} " +
                                    it.take(64).joinToString(" ") { b -> "%02x".format(b) },
                            )
                        }
                    }
                }
                snapshot.runLog.take(MAX_LOG_LINES).forEach { appendLine("RUN: $it") }
                appendLine()

                appendLine("===== 局限与边界 =====")
                appendLine("• 普通 Android App 只能以 USB 主机身份读设备描述符与 bulk 数据；车机是主机（有线 CarPlay 形态）时读不到它发出的 ep0 控制请求，需要 root/USB gadget 或外接对照设备。")
                appendLine("• 探针只发只读的 AOA GET_PROTOCOL，不发 START_ACCESSORY，不改变车机状态、不申请 Shizuku。")
                appendLine("• 接口语义由 USB class/subclass 推断，不是抓包实证；报告里以「推断」标注，实证以 iAP2 帧表为准。")
                appendLine("• 无线 CarPlay 仍必须有 Wi-Fi 直连；数据线探针只用于诊断与补齐桥接信息，不替代无线连接。")
            }
        return DiagnosticRedactor().redact(text)
    }
}
