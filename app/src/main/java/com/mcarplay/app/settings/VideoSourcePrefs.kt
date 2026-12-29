package com.mcarplay.app.settings

import android.content.Context
import com.mcarplay.app.R

internal enum class VideoSource(
    val id: String,
    val label: Int,
) {
    CAR_WITH("carwith", R.string.car_source_carwith),
    ;

    companion object {
        /** 用户可切换的画面来源：自绘桌面路线已移除，仅保留 CarWith。 */
        fun available(): List<VideoSource> = entries

        /** 旧版本可能把 dashboard 写进偏好，统一回落到 CarWith。 */
        fun fromId(id: String?): VideoSource = entries.firstOrNull { it.id == id } ?: CAR_WITH
    }
}

internal object VideoSourcePrefs {
    private const val KEY = "video_source"

    fun get(context: Context): VideoSource = VideoSource.fromId(prefs(context).getString(KEY, null))

    fun set(
        context: Context,
        source: VideoSource,
    ) {
        prefs(context).edit().putString(KEY, source.id).apply()
    }

    private fun prefs(context: Context) = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
}
