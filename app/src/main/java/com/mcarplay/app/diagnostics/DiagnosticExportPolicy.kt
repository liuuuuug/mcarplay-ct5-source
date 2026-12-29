package com.mcarplay.app.diagnostics

import com.mcarplay.app.BuildConfig

/** 所有 debug 构建一律全量明文导出（含原始字节、地址与凭据）；仅 release 保留脱敏。 */
object DiagnosticExportPolicy {
    val unredacted: Boolean get() = allowsUnredacted(BuildConfig.FLAVOR, BuildConfig.BUILD_TYPE, BuildConfig.DEBUG)

    internal fun allowsUnredacted(
        flavor: String,
        buildType: String,
        debug: Boolean,
    ): Boolean = buildType == "debug" && debug

    fun storedDetail(text: String): String = if (unredacted) text else DiagnosticRedactor.scrubAtSource(text)

    fun rawEvent(
        stage: String,
        detail: String,
    ) {
        if (unredacted) ConnectionDiagnostics.runtimeLog("REMOTE-RAW stage=$stage $detail")
    }

    /** 经已有后台写入队列和调试桥记录原始异常，避免在 UI/媒体线程写盘。 */
    fun exception(
        stage: String,
        error: Throwable,
    ) {
        if (!unredacted) return
        ConnectionDiagnostics.runtimeLog("REMOTE-RAW stage=$stage\n${error.stackTraceToString()}")
    }
}
