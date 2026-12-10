package fr.cinevo.tv

import android.app.Activity
import android.os.Build
import android.view.Display

data class TvDisplayInfo(
    val widthPx: Int,
    val heightPx: Int,
    val resolutionLabel: String,
    val supportedHdrFormats: List<String>
) {
    val is4K: Boolean get() = widthPx >= 3800 || heightPx >= 2100
    val hasHdr: Boolean get() = supportedHdrFormats.isNotEmpty()
    val summaryBadge: String
        get() = buildString {
            append(resolutionLabel)
            if (hasHdr) {
                append(" • ")
                append(supportedHdrFormats.joinToString(" / "))
            }
        }
}

object DisplayCapabilities {
    fun detect(activity: Activity): TvDisplayInfo {
        val display: Display? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            activity.display
        } else {
            @Suppress("DEPRECATION")
            activity.windowManager.defaultDisplay
        }

        val mode = display?.mode
        val w = mode?.physicalWidth ?: 1920
        val h = mode?.physicalHeight ?: 1080
        val resLabel = when {
            w >= 3800 || h >= 2100 -> "4K UHD (${w}×${h})"
            w >= 2500 || h >= 1400 -> "2K QHD (${w}×${h})"
            else -> "1080p Full HD (${w}×${h})"
        }

        val hdrList = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && display != null) {
            @Suppress("DEPRECATION")
            val caps = display.hdrCapabilities?.supportedHdrTypes ?: intArrayOf()
            caps.forEach { type ->
                when (type) {
                    Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION -> hdrList.add("Dolby Vision")
                    Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS -> hdrList.add("HDR10+")
                    Display.HdrCapabilities.HDR_TYPE_HDR10 -> hdrList.add("HDR10")
                    Display.HdrCapabilities.HDR_TYPE_HLG -> hdrList.add("HLG")
                }
            }
        }
        return TvDisplayInfo(w, h, resLabel, hdrList.distinct())
    }
}
