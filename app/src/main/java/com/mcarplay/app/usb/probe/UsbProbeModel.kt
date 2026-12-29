package com.mcarplay.app.usb.probe

/**
 * USB 数据线探针的纯数据模型（不依赖 Android SDK，便于 JVM 单测）。
 *
 * 目的：无线连接失败时，改用数据线直连车机，把「车机到底暴露了哪些协议接口」
 * 与「桥接需要哪些信息」抓成一份可导出的报告。字段刻意与 android.hardware.usb
 * 的 UsbDevice / UsbInterface / UsbEndpoint 一一对应，扫描器只做搬运。
 */
enum class UsbLinkRole {
    /** 手机是 USB host，UsbManager.getDeviceList() 看到车机（或车机切到 AOA 后重枚举的设备）。 */
    HOST_SEES_DEVICE,

    /** 车机已切到 Android Open Accessory，手机通过 UsbManager.getAccessoryList() 看到配件。 */
    ACCESSORY_MODE,

    /** 手机只是 USB device（CarPlay 有线时车机是 host）；普通 App 读不到对端的 ep0 请求。 */
    DEVICE_ONLY,

    /** 没插线 / 没有可用 USB 角色。 */
    NONE,
    ;

    val label: String
        get() =
            when (this) {
                HOST_SEES_DEVICE -> "手机为 USB 主机，可枚举车机接口"
                ACCESSORY_MODE -> "车机已切 AOA 配件模式"
                DEVICE_ONLY -> "手机为 USB 设备（车机是主机）"
                NONE -> "未检测到 USB 连接"
            }
}

/** 端点传输类型：与 USB 规范 bEndpointAddress/bmAttributes 一致。 */
data class UsbEndpointFacts(
    val address: Int,
    val type: Int,
    val maxPacketSize: Int = 0,
    val interval: Int = 0,
) {
    val isIn: Boolean get() = address and 0x80 != 0
    val isBulk: Boolean get() = type == 2
    val isInterrupt: Boolean get() = type == 3

    val typeName: String
        get() =
            when (type) {
                0 -> "控制"
                1 -> "同步"
                2 -> "批量"
                3 -> "中断"
                else -> "未知($type)"
            }
}

data class UsbInterfaceFacts(
    val id: Int,
    val interfaceClass: Int,
    val interfaceSubclass: Int,
    val interfaceProtocol: Int = 0,
    val name: String? = null,
    val alternateSetting: Int = 0,
    val endpoints: List<UsbEndpointFacts> = emptyList(),
    /** HID 类描述符（0x21 HID / 0x22 Report）等接口额外描述符的原始字节。 */
    val extraDescriptor: ByteArray? = null,
) {
    val classLabel: String get() = "0x%02X/0x%02X/0x%02X".format(interfaceClass, interfaceSubclass, interfaceProtocol)

    val bulkIn: UsbEndpointFacts? get() = endpoints.firstOrNull { it.isBulk && it.isIn }
    val bulkOut: UsbEndpointFacts? get() = endpoints.firstOrNull { it.isBulk && !it.isIn }
    val hasBulkPair: Boolean get() = bulkIn != null && bulkOut != null
}

data class UsbDeviceFacts(
    val vendorId: Int,
    val productId: Int,
    val deviceClass: Int = 0,
    val deviceSubclass: Int = 0,
    val deviceProtocol: Int = 0,
    val manufacturer: String? = null,
    val product: String? = null,
    val serialNumber: String? = null,
    val interfaces: List<UsbInterfaceFacts> = emptyList(),
    val role: UsbLinkRole = UsbLinkRole.HOST_SEES_DEVICE,
    /** AOA GET_PROTOCOL（0xC0, bRequest=51）返回的协议版本；null = 不响应/非 AOA 设备。 */
    val aoaProtocolVersion: Int? = null,
    /** UsbAccessory 的描述字段（仅 ACCESSORY_MODE 有效）。 */
    val accessoryManufacturer: String? = null,
    val accessoryModel: String? = null,
    val accessoryDescription: String? = null,
    /** 原始设备/配置描述符 hex，供报告里排除「描述符解析猜错」。 */
    val rawDeviceDescriptorHex: String? = null,
    val rawConfigDescriptorHex: String? = null,
) {
    val idLabel: String get() = "%04X:%04X".format(vendorId and 0xFFFF, productId and 0xFFFF)
}

/** 从 iAP2 bulk 通道（或蓝牙 RFCOMM 回放字节）抓到的帧摘要。 */
data class Iap2ProbeFrame(
    val messageId: Int,
    val name: String,
    val bodySize: Int,
    /** 参数形状 e.g. `#0(6B) #1(2B)`，不含敏感值。 */
    val paramShape: String,
    val body: ByteArray,
)

/** 0x1D01 识别帧里桥接真正依赖的结构化字段。 */
data class ProbeIdentification(
    val name: String?,
    val model: String?,
    val manufacturer: String?,
    val serialNumber: String?,
    /** 参数 6：车机声明可发送的消息 ID。 */
    val accessorySendIds: Set<Int>,
    /** 参数 7：车机声明可接收的消息 ID。 */
    val accessoryReceiveIds: Set<Int>,
    val sendListDeclared: Boolean,
    val receiveListDeclared: Boolean,
) {
    val identityText: String get() = listOfNotNull(name, model, manufacturer).joinToString(" ")
}

/** 凭据只记录「有没有/几个字段」，绝不把 SSID、密码、MAC 写进报告。 */
data class ProbeCredentials(
    val sourceMessageId: Int,
    val ssidPresent: Boolean,
    val passphrasePresent: Boolean,
    val channelPresent: Boolean,
    val fieldShapes: String,
)

/** 车机 /info（AirPlay）里桥接依赖的摘要；值来自本机解析后的 Map，不落原始 plist。 */
data class AirPlayInfoFacts(
    val displayWidth: Int? = null,
    val displayHeight: Int? = null,
    val displayType: Int? = null,
    val hasSafeArea: Boolean = false,
    val hasViewAreas: Boolean = false,
    val hidDeviceCount: Int = 0,
    val hidDescriptorCount: Int = 0,
    val hidCoordinateMaxX: Int? = null,
    val hidCoordinateMaxY: Int? = null,
    val topLevelKeys: List<String> = emptyList(),
) {
    val hasHidDescriptor: Boolean get() = hidDescriptorCount > 0 || hidCoordinateMaxX != null
}
