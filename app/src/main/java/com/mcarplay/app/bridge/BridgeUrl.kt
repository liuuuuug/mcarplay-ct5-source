package com.mcarplay.app.bridge

import java.net.URI
import java.net.URLDecoder

/**
 * 调试桥服务器地址归一化（纯 JVM，无 Android 依赖，便于单测）。
 *
 * 背景（2026-12-29 真机实测）：用户在手机端直接粘贴浏览器控制台地址
 * `https://host/?sharecode=xxx`，底层 [WsClient] 只认 ws:// / wss://，
 * `substring(5)` 把它切成 `s://host/...`，端口解析必然抛「端口解析失败」。
 * 同时 WorkBuddy 公网网关对**所有**路径强制校验 sharecode，缺了会被拦成
 * 「链接不完整」HTML，根本到不了服务端 /ws。
 *
 * 这里把「手填 / 复制粘贴 / 构建预置」三种输入统一成可直接连接的形式：
 *   https:// → wss://，http:// → ws://，无 scheme 默认 wss://
 *   根路径补 /ws（服务端 WebSocket 端点）
 *   保留原有查询参数，补 role=phone 与 sharecode（优先预置、其次原地址）
 */
object BridgeUrl {
    /** 归一化为可直接交给 WsClient.connect() 的 WebSocket 地址。 */
    fun normalize(
        raw: String,
        presetUrl: String = "",
    ): String {
        var s = raw.trim()
        if (s.isEmpty()) return s

        // 1. 协议归一化：浏览器地址 → WebSocket 地址（大小写不敏感）
        s =
            when {
                s.startsWith("https://", ignoreCase = true) -> "wss://" + s.substring(8)
                s.startsWith("http://", ignoreCase = true) -> "ws://" + s.substring(7)
                s.startsWith("ws://", ignoreCase = true) || s.startsWith("wss://", ignoreCase = true) -> s
                else -> "wss://" + s
            }

        val uri = runCatching { URI(s) }.getOrNull() ?: return s
        val host = uri.host ?: return s
        val port = if (uri.port > 0) uri.port else -1

        // 2. 路径补全：根路径 / 空路径 → /ws（服务端 WS 端点）
        var path = uri.path.orEmpty()
        if (path.isBlank() || path == "/") path = "/ws"

        // 3. 查询参数：保留原值，补 role=phone，补 sharecode（预置优先）
        val params = LinkedHashMap<String, String>()
        val query = uri.rawQuery
        if (!query.isNullOrBlank()) {
            query.split('&').forEach { part ->
                if (part.isBlank()) return@forEach
                val i = part.indexOf('=')
                val key = if (i < 0) part else part.substring(0, i)
                val value = if (i < 0) "" else part.substring(i + 1)
                if (key.isNotBlank()) params[key] = decode(value)
            }
        }
        params.putIfAbsent("role", "phone")
        if (params["sharecode"].isNullOrBlank()) {
            sharecodeOf(presetUrl)?.let { params["sharecode"] = it }
        }
        if (params["sharecode"].isNullOrBlank()) {
            sharecodeOf(raw)?.let { params["sharecode"] = it }
        }

        val queryOut = params.entries.joinToString("&") { (k, v) -> "$k=$v" }
        return buildString {
            append(uri.scheme).append("://").append(host)
            if (port > 0) append(':').append(port)
            append(path).append('?').append(queryOut)
        }
    }

    /** 从任意地址里提取 sharecode（原样返回，保留编码）。 */
    fun sharecodeOf(url: String): String? {
        val i = url.indexOf("sharecode=", ignoreCase = true)
        if (i < 0) return null
        val rest = url.substring(i + "sharecode=".length)
        val end = rest.indexOf('&')
        val value = if (end < 0) rest else rest.substring(0, end)
        return value.takeIf { it.isNotBlank() }
    }

    private fun decode(value: String): String =
        runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
}
