package com.mcarplay.app.usb.probe

import com.mcarplay.app.iap2.Iap2Csm
import com.mcarplay.app.iap2.Iap2MessageIds
import com.mcarplay.app.iap2.asString

/**
 * 从 USB bulk（或回放字节）里解出 iAP2 CSM 帧，并只提取桥接真正需要的字段。
 *
 * 帧格式沿用 [Iap2Csm]：`0x4040 | u16 总长 | u16 消息ID | TLV 参数体`。
 * 这里不做任何认证/会话推进，只是只读解析器；参数值一律不落报告，只记形状。
 */
object Iap2ProbeDecoder {
    /** 单帧参数体上限，防止畸形长度把报告撑爆。 */
    private const val MAX_FRAMES = 512

    fun decode(chunks: Iterable<ByteArray>): List<Iap2ProbeFrame> {
        val parser = Iap2Csm.Parser()
        val out = ArrayList<Iap2ProbeFrame>()
        for (chunk in chunks) {
            for (frame in parser.offer(chunk)) {
                if (out.size >= MAX_FRAMES) return out
                out +=
                    Iap2ProbeFrame(
                        messageId = frame.messageId,
                        name = Iap2MessageIds.nameOf(frame.messageId),
                        bodySize = frame.body.size,
                        paramShape = shape(frame.body),
                        body = frame.body,
                    )
            }
        }
        return out
    }

    fun decode(bytes: ByteArray): List<Iap2ProbeFrame> = decode(listOf(bytes))

    /** 参数形状，例如 `#0(6B) #1(2B) #6(24B)`；不含参数值。 */
    fun shape(body: ByteArray): String = Iap2Csm.parseParams(body).joinToString(" ") { "#${it.id}(${it.value.size}B)" }

    fun messageIds(frames: List<Iap2ProbeFrame>): Set<Int> = frames.map { it.messageId }.toSet()

    /** 从 0x1D01 提车机身份与两份消息清单（参 6 可发 / 参 7 可收）。 */
    fun identification(frames: List<Iap2ProbeFrame>): ProbeIdentification? {
        val body =
            frames.lastOrNull { it.messageId == Iap2MessageIds.IDENTIFICATION_INFORMATION }?.body
                ?: return null
        val params = Iap2Csm.parseParams(body).associateBy { it.id }
        return ProbeIdentification(
            name = params[0]?.value?.text(),
            model = params[1]?.value?.text(),
            manufacturer = params[2]?.value?.text(),
            serialNumber = params[3]?.value?.text(),
            accessorySendIds =
                params[6]
                    ?.value
                    ?.u16List()
                    ?.toSet()
                    .orEmpty(),
            accessoryReceiveIds =
                params[7]
                    ?.value
                    ?.u16List()
                    ?.toSet()
                    .orEmpty(),
            sendListDeclared = params[6] != null,
            receiveListDeclared = params[7] != null,
        )
    }

    /**
     * 凭据帧（0x5703 明文热点 / 0x4301 无线参数）只记录「携带了哪些字段」，
     * 不把 SSID、密码、MAC、密钥写进任何可导出文本。
     */
    fun credentials(frames: List<Iap2ProbeFrame>): ProbeCredentials? {
        val frame =
            frames.lastOrNull {
                it.messageId == Iap2MessageIds.ACCESSORY_WIFI_CONFIGURATION ||
                    it.messageId == Iap2MessageIds.CARPLAY_START_SESSION
            } ?: return null
        val params = Iap2Csm.parseParams(frame.body).associateBy { it.id }
        if (frame.messageId == Iap2MessageIds.ACCESSORY_WIFI_CONFIGURATION) {
            return ProbeCredentials(
                sourceMessageId = frame.messageId,
                ssidPresent = params[1]?.value?.text()?.isNotEmpty() == true,
                passphrasePresent = (params[2]?.value?.size ?: 0) > 1,
                channelPresent = params.containsKey(4),
                fieldShapes = frame.paramShape,
            )
        }
        // 0x4301 的无线配置在参 1 的嵌套组里；展开一层只记形状。
        val group = params[1]?.value
        val nested = if (group != null) Iap2Csm.parseParams(group) else emptyList()
        return ProbeCredentials(
            sourceMessageId = frame.messageId,
            ssidPresent = nested.any { it.value.text()?.isNotEmpty() == true },
            passphrasePresent = nested.size >= 3,
            channelPresent = nested.size >= 4,
            fieldShapes = frame.paramShape + " [group1:" + nested.joinToString(" ") { "#${it.id}(${it.value.size}B)" } + "]",
        )
    }

    /** 把消息 ID 清单格式化成可读的十六进制串（不含身份/密钥信息）。 */
    fun hexIds(ids: Set<Int>): String = ids.sorted().joinToString(" ") { "0x%04X".format(it) }

    private fun ByteArray.text(): String? = runCatching { Iap2Csm.Param(0, this).asString() }.getOrNull()

    /** u16 大端序列；长度非法时返回空而不是抛异常（畸形描述符不该让探针崩）。 */
    private fun ByteArray.u16List(): List<Int> {
        if (size < 2 || size % 2 != 0) return emptyList()
        return (0 until size step 2).map {
            ((this[it].toInt() and 0xFF) shl 8) or (this[it + 1].toInt() and 0xFF)
        }
    }
}
