package com.mcarplay.app.usb.probe

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 探针报告导出到「下载/mcarplay」，与主工程日志同目录、同样无需存储权限。 */
object UsbProbeExporter {
    data class Result(
        val fileName: String,
        val displayPath: String,
        val bytes: Long,
    )

    private val RELATIVE_DIR = "${Environment.DIRECTORY_DOWNLOADS}/mcarplay"
    private const val DISPLAY_ROOT = "/storage/emulated/0"

    fun export(
        context: Context,
        report: String,
    ): Result? =
        try {
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            val fileName = "ct5-usb-probe-$stamp.txt"
            val values =
                ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                    put(MediaStore.Downloads.RELATIVE_PATH, RELATIVE_DIR)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
            val uri =
                context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return null
            val bytes =
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    val payload = report.toByteArray(Charsets.UTF_8)
                    stream.write(payload)
                    payload.size.toLong()
                } ?: return null
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            context.contentResolver.update(uri, values, null, null)
            Result(fileName, "$DISPLAY_ROOT/$RELATIVE_DIR/$fileName", bytes)
        } catch (_: Exception) {
            null
        }
}
