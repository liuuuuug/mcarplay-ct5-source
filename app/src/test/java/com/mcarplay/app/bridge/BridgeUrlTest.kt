package com.mcarplay.app.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 手机端「端口解析失败」回归：三种输入都必须归一化为可连接的 WS 地址。 */
class BridgeUrlTest {
    @Test
    fun browserConsoleHttpsAddressBecomesConnectableWsUrl() {
        val out =
            BridgeUrl.normalize(
                "https://aa50ace8062f96511.app.workbuddy.host/?sharecode=VC4AW44F4C",
            )
        assertEquals(
            "wss://aa50ace8062f96511.app.workbuddy.host/ws?sharecode=VC4AW44F4C&role=phone",
            out,
        )
    }

    @Test
    fun plainWsAddressGetsRoleAndWsPath() {
        assertEquals(
            "ws://192.168.1.2:8787/ws?role=phone",
            BridgeUrl.normalize("ws://192.168.1.2:8787"),
        )
    }

    @Test
    fun missingSchemeDefaultsToSecureWs() {
        assertEquals(
            "wss://host.example.com/ws?role=phone",
            BridgeUrl.normalize("host.example.com"),
        )
    }

    @Test
    fun sharecodeIsCopiedFromPresetWhenMissing() {
        assertEquals(
            "wss://host.example.com/ws?role=phone&sharecode=VC4AW44F4C",
            BridgeUrl.normalize(
                "wss://host.example.com",
                "wss://host.example.com/ws?role=phone&sharecode=VC4AW44F4C",
            ),
        )
    }

    @Test
    fun explicitSharecodeIsKeptAndNotOverwritten() {
        assertEquals(
            "wss://host.example.com/ws?sharecode=MYCODE&role=phone",
            BridgeUrl.normalize(
                "wss://host.example.com/ws?sharecode=MYCODE",
                "wss://other.example/ws?sharecode=PRESET",
            ),
        )
    }

    @Test
    fun sharecodeExtractionHandlesQueryOrdering() {
        assertEquals("VC4AW44F4C", BridgeUrl.sharecodeOf("https://x/?sharecode=VC4AW44F4C&a=1"))
        assertEquals("VC4AW44F4C", BridgeUrl.sharecodeOf("https://x/?a=1&sharecode=VC4AW44F4C"))
        assertNull(BridgeUrl.sharecodeOf("https://x/?role=phone"))
    }
}
