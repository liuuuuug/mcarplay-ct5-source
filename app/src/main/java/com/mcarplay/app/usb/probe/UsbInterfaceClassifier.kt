package com.mcarplay.app.usb.probe

/**
 * 把 USB 描述符翻译成「车机暴露了什么协议接口 / 对桥接意味着什么」。
 *
 * 分类依据是 USB-IF 的 bInterfaceClass/SubClass/Protocol 与常见车机实现惯例：
 *  - Apple 有线 CarPlay：厂商类 0xFF/0xF0 的 iAP2 bulk 通道 + CDC-NCM（0x02/0x0D + 0x0A）；
 *  - CarLife 有线 / 亿连：Google AOA（18D1:2D00/2D01）或 RNDIS 网卡；
 *  - Cinemo HIDRemote 可能以 HID 类（0x03）暴露旋钮/触摸。
 *
 * 注意：这是「接口语义」推断，不是抓包实证；报告里会明确标注推断等级。
 */
enum class InterfaceRole(
    val label: String,
    val bridgeMeaning: String,
) {
    IAP2_OVER_USB("iAP2 over USB（厂商类 bulk）", "有线 CarPlay 的控制通道；可在 bulk IN 上抓 0x1D01/0x4301 等识别与凭据帧"),
    AOA_ACCESSORY("AOA 配件接口", "车机已切 Android Open Accessory；该 bulk 对常用于 CarLife/亿连有线通道"),
    CDC_NCM_CONTROL("CDC-NCM 控制接口", "USB 网卡的控制面；有线 CarPlay 的 AirPlay/RTSP 跑在它承载的 IP 网络上"),
    CDC_NCM_DATA("CDC-NCM 数据接口", "USB 网卡的数据面（bulk IN/OUT 对），可据此确认 USB 网络通道存在"),
    CDC_ECM("CDC-ECM 控制接口", "另一种 USB 以太网形态，同样可为 AirPlay 提供 IP 承载"),
    CDC_ACM("CDC-ACM 串口", "虚拟串口，部分车机用它承载诊断/AT 通道，不是投屏主通道"),
    RNDIS("RNDIS / 微软兼容类", "Windows 风格 USB 网卡；Android 侧常对应 USB 网络共享"),
    HID("HID 类接口", "车机输入设备描述符；若带 Report 描述符可读出触摸坐标逻辑范围（桥接触控归一化必需）"),
    AUDIO("USB Audio", "有线音频通道，与无线 CarPlay 的 AirPlay 音频不是同一条"),
    VIDEO("USB Video", "摄像头类，通常为车内 DMS/行车记录，不是投屏通道"),
    MTP("MTP / 静止图像", "文件传输模式；插线只被识别为媒体设备时说明车机没进 CarPlay/CarLife 模式"),
    MASS_STORAGE("大容量存储", "U 盘模式；同样说明车机没进投屏模式"),
    VENDOR_UNKNOWN("未识别的厂商自定义接口", "需要结合 bulk 端点与原始描述符 hex 判断，可能是私有投屏/诊断通道"),
    UNKNOWN("其它标准接口", "与桥接无直接关系，仅作完备性记录"),
    ;

    val isBridgeRelevant: Boolean
        get() = this in BRIDGE_RELEVANT

    companion object {
        private val BRIDGE_RELEVANT =
            setOf(
                IAP2_OVER_USB,
                AOA_ACCESSORY,
                CDC_NCM_CONTROL,
                CDC_NCM_DATA,
                CDC_ECM,
                RNDIS,
                HID,
            )
    }
}

data class UsbProbeCapabilities(
    val iap2OverUsb: Boolean = false,
    val ncmNetwork: Boolean = false,
    val rndisNetwork: Boolean = false,
    val aoaAccessory: Boolean = false,
    val hidInterface: Boolean = false,
    val mediaOnly: Boolean = false,
    val appleIdentity: Boolean = false,
) {
    val anyNetwork: Boolean get() = ncmNetwork || rndisNetwork

    val summary: String
        get() =
            buildList {
                if (iap2OverUsb) add("iAP2 over USB")
                if (ncmNetwork) add("CDC-NCM")
                if (rndisNetwork) add("RNDIS")
                if (aoaAccessory) add("AOA 配件")
                if (hidInterface) add("HID")
                if (appleIdentity) add("Apple VID")
                if (isEmpty()) add("未发现桥接相关接口")
            }.joinToString(" / ")
}

object UsbInterfaceClassifier {
    const val APPLE_VENDOR_ID = 0x05AC
    const val GOOGLE_VENDOR_ID = 0x18D1
    const val AOA_PRODUCT_ID = 0x2D00
    const val AOA_ADB_PRODUCT_ID = 0x2D01

    private const val CLASS_AUDIO = 0x01
    private const val CLASS_CDC_CONTROL = 0x02
    private const val CLASS_HID = 0x03
    private const val CLASS_IMAGE = 0x06
    private const val CLASS_MASS_STORAGE = 0x08
    private const val CLASS_CDC_DATA = 0x0A
    private const val CLASS_VIDEO = 0x0E
    private const val CLASS_MISC = 0xEF
    private const val CLASS_VENDOR = 0xFF

    private const val SUBCLASS_NCM = 0x0D
    private const val SUBCLASS_ECM = 0x06
    private const val SUBCLASS_ACM = 0x02
    private const val SUBCLASS_IAP = 0xF0
    private const val SUBCLASS_AOA = 0xFF

    fun isAccessoryProduct(
        vendorId: Int,
        productId: Int,
    ): Boolean = vendorId == GOOGLE_VENDOR_ID && (productId == AOA_PRODUCT_ID || productId == AOA_ADB_PRODUCT_ID)

    fun vendorName(vendorId: Int): String? =
        when (vendorId) {
            APPLE_VENDOR_ID -> "Apple Inc.（有线 CarPlay 设备身份）"
            GOOGLE_VENDOR_ID -> "Google Inc.（AOA 配件模式）"
            0x0483 -> "STMicroelectronics"
            0x1D6B -> "Linux Foundation"
            0x2C7C -> "Quectel"
            0x05C6 -> "Qualcomm"
            else -> null
        }

    /** 单个接口的语义分类。AOA 判定需要结合 VID/PID，故单独给 [accessoryMode] 参数。 */
    fun classify(
        iface: UsbInterfaceFacts,
        accessoryMode: Boolean = false,
    ): InterfaceRole {
        val cls = iface.interfaceClass
        val sub = iface.interfaceSubclass
        val proto = iface.interfaceProtocol
        return when {
            cls == CLASS_VENDOR && sub == SUBCLASS_IAP && iface.hasBulkPair -> InterfaceRole.IAP2_OVER_USB
            accessoryMode && cls == CLASS_VENDOR && sub == SUBCLASS_AOA -> InterfaceRole.AOA_ACCESSORY
            cls == CLASS_CDC_CONTROL && sub == SUBCLASS_NCM -> InterfaceRole.CDC_NCM_CONTROL
            cls == CLASS_CDC_CONTROL && sub == SUBCLASS_ECM -> InterfaceRole.CDC_ECM
            cls == CLASS_CDC_CONTROL && sub == SUBCLASS_ACM -> InterfaceRole.CDC_ACM
            cls == CLASS_CDC_DATA && iface.hasBulkPair -> InterfaceRole.CDC_NCM_DATA
            cls == CLASS_MISC && sub == 0x01 && (proto == 0x01 || proto == 0x02) -> InterfaceRole.RNDIS
            cls == CLASS_VENDOR && sub == 0xFF && proto == 0xFF && iface.hasBulkPair -> InterfaceRole.RNDIS
            cls == CLASS_HID -> InterfaceRole.HID
            cls == CLASS_AUDIO -> InterfaceRole.AUDIO
            cls == CLASS_VIDEO -> InterfaceRole.VIDEO
            cls == CLASS_IMAGE -> InterfaceRole.MTP
            cls == CLASS_MASS_STORAGE -> InterfaceRole.MASS_STORAGE
            // 兜底：厂商类 + 恰好一对 bulk，很可能是私有 iAP2/投屏通道，但不能当成实证。
            cls == CLASS_VENDOR && iface.hasBulkPair -> InterfaceRole.VENDOR_UNKNOWN
            else -> InterfaceRole.UNKNOWN
        }
    }

    fun classifyAll(device: UsbDeviceFacts): List<Pair<InterfaceRole, UsbInterfaceFacts>> {
        val accessoryMode =
            device.role == UsbLinkRole.ACCESSORY_MODE || isAccessoryProduct(device.vendorId, device.productId)
        return device.interfaces.map { classify(it, accessoryMode) to it }
    }

    fun capabilities(device: UsbDeviceFacts?): UsbProbeCapabilities {
        if (device == null) return UsbProbeCapabilities()
        val roles = classifyAll(device).map { it.first }.toSet()
        return UsbProbeCapabilities(
            iap2OverUsb = InterfaceRole.IAP2_OVER_USB in roles,
            ncmNetwork =
                InterfaceRole.CDC_NCM_CONTROL in roles ||
                    InterfaceRole.CDC_NCM_DATA in roles ||
                    InterfaceRole.CDC_ECM in roles,
            rndisNetwork = InterfaceRole.RNDIS in roles,
            aoaAccessory =
                InterfaceRole.AOA_ACCESSORY in roles ||
                    device.role == UsbLinkRole.ACCESSORY_MODE ||
                    isAccessoryProduct(device.vendorId, device.productId),
            hidInterface = InterfaceRole.HID in roles,
            mediaOnly = roles.all { it == InterfaceRole.MTP || it == InterfaceRole.MASS_STORAGE || it == InterfaceRole.UNKNOWN },
            appleIdentity = device.vendorId == APPLE_VENDOR_ID,
        )
    }

    /** 描述符行的可读摘要（不含任何序列号等标识）。 */
    fun describeInterface(
        role: InterfaceRole,
        iface: UsbInterfaceFacts,
    ): String {
        val endpoints =
            iface.endpoints.joinToString(" ") { ep ->
                "%s-%s(%d)".format(if (ep.isIn) "IN" else "OUT", ep.typeName, ep.maxPacketSize)
            }
        val name =
            iface.name
                ?.takeIf { it.isNotBlank() }
                ?.let { " name=$it" }
                .orEmpty()
        return "iface#${iface.id} ${iface.classLabel} [${role.label}] $endpoints$name"
    }
}
