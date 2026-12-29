package com.mcarplay.app.usb.probe

import com.mcarplay.app.input.TouchReports

/**
 * 从 AirPlay `/info` 的（已由 BinaryPlist 解析出的）根 Map 里提取桥接摘要。
 *
 * 只保留结构化的数字/布尔字段，不落 plist 原文、uuid、密钥或设备标识；
 * HID 描述符只用来算一次 [TouchReports.coordinateRange]，不写 hex。
 */
object AirPlayInfoProbe {
    private val HID_KEYS = listOf("hidDevices", "hids", "hid")

    fun fromMap(root: Map<*, *>?): AirPlayInfoFacts? {
        if (root == null) return null
        val display = (root["displays"] as? List<*>)?.firstOrNull() as? Map<*, *>
        val area = (display?.get("viewAreas") as? List<*>)?.firstOrNull() as? Map<*, *>
        var hidDevices = 0
        var descriptors = 0
        var maxX: Int? = null
        var maxY: Int? = null
        for (key in HID_KEYS) {
            val entries = root[key] as? List<*> ?: continue
            for (entry in entries) {
                val hid = entry as? Map<*, *> ?: continue
                hidDevices++
                val descriptor = hid["hidDescriptor"] as? ByteArray ?: continue
                descriptors++
                val range = runCatching { TouchReports.coordinateRange(descriptor) }.getOrNull() ?: continue
                if (range.isValid) {
                    maxX = maxOf(maxX ?: 0, range.maxX)
                    maxY = maxOf(maxY ?: 0, range.maxY)
                }
            }
        }
        return AirPlayInfoFacts(
            displayWidth = number(display, "widthPixels"),
            displayHeight = number(display, "heightPixels"),
            displayType = number(display, "type"),
            hasSafeArea = area?.get("safeArea") is Map<*, *> || display?.get("safeArea") is Map<*, *>,
            hasViewAreas = display?.get("viewAreas") is List<*>,
            hidDeviceCount = hidDevices,
            hidDescriptorCount = descriptors,
            hidCoordinateMaxX = maxX,
            hidCoordinateMaxY = maxY,
            topLevelKeys = root.keys.mapNotNull { it as? String }.sorted(),
        )
    }

    private fun number(
        map: Map<*, *>?,
        key: String,
    ): Int? = (map?.get(key) as? Number)?.toInt()
}
