package com.mcarplay.app.usb.probe

import android.content.Context
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager

/**
 * 普通权限下的 USB 只读扫描器：枚举描述符、读 AOA 协议版本、在 bulk IN 上限时抓 iAP2 帧。
 *
 * 严格只读：不申请 Shizuku、不发 START_ACCESSORY（0x34）、不 claim 后写 OUT 端点。
 * 这样即使车机处于敏感状态，插线扫描也不会改变它的投屏模式。
 */
class UsbProbeScanner(
    private val context: Context,
) {
    data class ScanResult(
        val device: UsbDeviceFacts?,
        val chunks: List<ByteArray>,
        val runLog: List<String>,
        /** 需要 UI 调用 requestPermission 后重试。 */
        val permissionDevice: UsbDevice?,
    )

    companion object {
        /** 与 Android USB accessory 协议一致：0xC0 / bRequest=51 / wValue=0 / wIndex=0 / 2 字节。 */
        const val AOA_REQUEST_GET_PROTOCOL = 51

        private const val REQ_GET_DESCRIPTOR = 0x06
        private const val RT_DEVICE_IN = 0x80
        private const val RT_VENDOR_DEVICE_IN = 0xC0
        private const val RT_INTERFACE_IN = 0x81
        private const val DESC_DEVICE = 0x01
        private const val DESC_STRING = 0x03
        private const val DESC_HID_REPORT = 0x22
        private const val CONTROL_TIMEOUT_MS = 400
        private const val BULK_TIMEOUT_MS = 180
        private const val BULK_WINDOW_MS = 3_000L
        private const val BULK_BUFFER_SIZE = 4096
        private const val MAX_CHUNKS = 128
    }

    private val manager: UsbManager? get() = context.getSystemService(Context.USB_SERVICE) as? UsbManager

    /** 没有任何设备时也让 UI 拿到「手机是 device」的结论，而不是空白。 */
    fun scan(): ScanResult {
        val log = ArrayList<String>()
        val usb = manager
        if (usb == null) {
            log += "USB_SERVICE 不可用（设备不支持 USB host）"
            return ScanResult(null, emptyList(), log, null)
        }
        val accessories = runCatching { usb.accessoryList }.getOrNull().orEmpty()
        if (accessories.isNotEmpty()) {
            val accessory = accessories.first()
            log += "检测到 AOA 配件（getAccessoryList 非空），手机为配件主机"
            return ScanResult(
                UsbDeviceFacts(
                    vendorId = UsbInterfaceClassifier.GOOGLE_VENDOR_ID,
                    productId = UsbInterfaceClassifier.AOA_PRODUCT_ID,
                    role = UsbLinkRole.ACCESSORY_MODE,
                    accessoryManufacturer = accessory.manufacturer,
                    accessoryModel = accessory.model,
                    accessoryDescription = accessory.description,
                ),
                emptyList(),
                log,
                null,
            )
        }
        val devices = runCatching { usb.deviceList?.values?.toList() }.getOrNull().orEmpty()
        if (devices.isEmpty()) {
            log += "getDeviceList 为空：手机当前是 USB 设备侧或未插数据线"
            log += "普通 App 无法读取 USB 主机（车机）发出的 ep0 控制请求"
            return ScanResult(null, emptyList(), log, null)
        }
        log += "getDeviceList 返回 ${devices.size} 个设备"
        val device = devices.first()
        if (!usb.hasPermission(device)) {
            log += "设备 ${"%04X:%04X".format(device.vendorId, device.productId)} 尚无 USB 权限，等待用户授权"
            return ScanResult(null, emptyList(), log, device)
        }
        val connection = runCatching { usb.openDevice(device) }.getOrNull()
        if (connection == null) {
            log += "openDevice 失败（可能被系统占用）"
            return ScanResult(basicFacts(device, emptyList(), null), emptyList(), log, null)
        }
        return try {
            val interfaces = readInterfaces(device, connection, log)
            val aoa = readAoaProtocol(connection, log)
            val facts =
                basicFacts(device, interfaces, aoa).copy(
                    rawDeviceDescriptorHex = readDeviceDescriptor(connection, log),
                    rawConfigDescriptorHex = readRawConfigDescriptor(connection, log),
                )
            val chunks = captureBulk(connection, device, interfaces, log)
            ScanResult(facts, chunks, log, null)
        } finally {
            runCatching { connection.close() }
        }
    }

    private fun basicFacts(
        device: UsbDevice,
        interfaces: List<UsbInterfaceFacts>,
        aoa: Int?,
    ): UsbDeviceFacts =
        UsbDeviceFacts(
            vendorId = device.vendorId,
            productId = device.productId,
            deviceClass = device.deviceClass,
            deviceSubclass = device.deviceSubclass,
            deviceProtocol = device.deviceProtocol,
            manufacturer = runCatching { device.manufacturerName }.getOrNull(),
            product = runCatching { device.productName }.getOrNull(),
            serialNumber = runCatching { device.serialNumber }.getOrNull(),
            interfaces = interfaces,
            role = UsbLinkRole.HOST_SEES_DEVICE,
            aoaProtocolVersion = aoa,
        )

    private fun readInterfaces(
        device: UsbDevice,
        connection: UsbDeviceConnection,
        log: MutableList<String>,
    ): List<UsbInterfaceFacts> {
        val out = ArrayList<UsbInterfaceFacts>()
        for (i in 0 until device.interfaceCount) {
            val iface: UsbInterface = device.getInterface(i)
            val endpoints = ArrayList<UsbEndpointFacts>()
            for (j in 0 until iface.endpointCount) {
                val ep: UsbEndpoint = iface.getEndpoint(j)
                endpoints +=
                    UsbEndpointFacts(
                        address = ep.address,
                        type = ep.type,
                        maxPacketSize = ep.maxPacketSize,
                        interval = ep.interval,
                    )
            }
            val extra = if (iface.interfaceClass == UsbConstants.USB_CLASS_HID) readHidReportDescriptor(connection, iface.id, log) else null
            out +=
                UsbInterfaceFacts(
                    id = iface.id,
                    interfaceClass = iface.interfaceClass,
                    interfaceSubclass = iface.interfaceSubclass,
                    interfaceProtocol = iface.interfaceProtocol,
                    name = runCatching { iface.name }.getOrNull(),
                    alternateSetting = runCatching { iface.alternateSetting }.getOrNull() ?: 0,
                    endpoints = endpoints,
                    extraDescriptor = extra,
                )
        }
        log += "读取 ${out.size} 个接口描述符"
        return out
    }

    /** AOA GET_PROTOCOL：有响应说明车机愿意走配件模式；只读，不触发 START_ACCESSORY。 */
    private fun readAoaProtocol(
        connection: UsbDeviceConnection,
        log: MutableList<String>,
    ): Int? {
        val buffer = ByteArray(2)
        val read =
            runCatching {
                connection.controlTransfer(RT_VENDOR_DEVICE_IN, AOA_REQUEST_GET_PROTOCOL, 0, 0, buffer, buffer.size, CONTROL_TIMEOUT_MS)
            }.getOrDefault(-1)
        if (read != 2) {
            log += "AOA GET_PROTOCOL 无响应（ret=$read）"
            return null
        }
        val version = ((buffer[1].toInt() and 0xFF) shl 8) or (buffer[0].toInt() and 0xFF)
        log += "AOA GET_PROTOCOL 版本=$version（仅探测，未发送 START_ACCESSORY）"
        return version
    }

    private fun readDeviceDescriptor(
        connection: UsbDeviceConnection,
        log: MutableList<String>,
    ): String? {
        val buffer = ByteArray(18)
        val read =
            runCatching {
                connection.controlTransfer(RT_DEVICE_IN, REQ_GET_DESCRIPTOR, DESC_DEVICE shl 8, 0, buffer, buffer.size, CONTROL_TIMEOUT_MS)
            }.getOrDefault(-1)
        if (read <= 0) return null
        log += "设备描述符 ${read}B 已读取"
        return buffer.take(read).joinToString(" ") { "%02x".format(it) }
    }

    private fun readRawConfigDescriptor(
        connection: UsbDeviceConnection,
        log: MutableList<String>,
    ): String? {
        val bytes = runCatching { connection.rawDescriptors }.getOrNull() ?: return null
        log += "配置描述符 ${bytes.size}B 已读取"
        return bytes.take(512).joinToString(" ") { "%02x".format(it) }
    }

    private fun readHidReportDescriptor(
        connection: UsbDeviceConnection,
        interfaceId: Int,
        log: MutableList<String>,
    ): ByteArray? {
        val buffer = ByteArray(256)
        val read =
            runCatching {
                connection.controlTransfer(
                    RT_INTERFACE_IN,
                    REQ_GET_DESCRIPTOR,
                    (DESC_HID_REPORT shl 8) or interfaceId,
                    interfaceId,
                    buffer,
                    buffer.size,
                    CONTROL_TIMEOUT_MS,
                )
            }.getOrDefault(-1)
        if (read <= 0) return null
        log += "HID Report 描述符 iface#$interfaceId ${read}B 已读取"
        return buffer.copyOf(read)
    }

    /** 在最有希望的接口上限时读 bulk IN；只读，不 claim 独占、不写 OUT。 */
    private fun captureBulk(
        connection: UsbDeviceConnection,
        device: UsbDevice,
        interfaces: List<UsbInterfaceFacts>,
        log: MutableList<String>,
    ): List<ByteArray> {
        val candidate =
            interfaces.firstOrNull {
                UsbInterfaceClassifier.classify(it, accessoryMode = false) == InterfaceRole.IAP2_OVER_USB
            } ?: interfaces.firstOrNull { it.bulkIn != null && it.interfaceClass == UsbConstants.USB_CLASS_VENDOR_SPEC }
                ?: interfaces.firstOrNull { it.bulkIn != null } ?: return emptyList()
        val address = candidate.bulkIn?.address ?: return emptyList()
        val endpoint = findEndpoint(device, candidate.id, address)
        if (endpoint == null) {
            log += "iface#${candidate.id} 找不到 bulk IN 端点对象，跳过抓帧"
            return emptyList()
        }
        log += "尝试在 iface#${candidate.id} EP 0x%02X 上只读抓帧 ${BULK_WINDOW_MS}ms".format(address)
        val chunks = ArrayList<ByteArray>()
        val buffer = ByteArray(BULK_BUFFER_SIZE)
        val deadline = System.currentTimeMillis() + BULK_WINDOW_MS
        while (System.currentTimeMillis() < deadline && chunks.size < MAX_CHUNKS) {
            val read = runCatching { connection.bulkTransfer(endpoint, buffer, buffer.size, BULK_TIMEOUT_MS) }.getOrDefault(-1)
            if (read > 0) chunks += buffer.copyOf(read)
            if (read <= 0 && System.currentTimeMillis() >= deadline) break
        }
        log += "抓到 ${chunks.size} 段 bulk 数据（共 ${chunks.sumOf { it.size }}B）"
        return chunks
    }

    private fun findEndpoint(
        device: UsbDevice,
        interfaceId: Int,
        address: Int,
    ): UsbEndpoint? {
        for (i in 0 until device.interfaceCount) {
            val iface = device.getInterface(i)
            if (iface.id != interfaceId) continue
            for (j in 0 until iface.endpointCount) {
                val ep = iface.getEndpoint(j)
                if (ep.address == address) return ep
            }
        }
        return null
    }
}
