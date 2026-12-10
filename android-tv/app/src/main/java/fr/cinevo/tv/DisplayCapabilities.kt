package fr.cinevo.tv

import android.app.Activity
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.MediaCodecList
import android.os.Build
import android.view.Display

data class TvDisplayInfo(
    val widthPx: Int,
    val heightPx: Int,
    val refreshRateHz: Int,
    val resolutionLabel: String,
    val supportedHdrFormats: List<String>,
    val supportedAudioFormats: List<String>,
    val hardwareCodecs: List<String>,
    val deviceBrandModel: String,
    val androidVersion: String
) {
    val is4K: Boolean get() = widthPx >= 3800 || heightPx >= 2100
    val hasHdr: Boolean get() = supportedHdrFormats.isNotEmpty()
    val supportsDolbyVision: Boolean get() = supportedHdrFormats.contains("Dolby Vision")
    val supportsHdr10Plus: Boolean get() = supportedHdrFormats.contains("HDR10+")
    val supportsAtmos: Boolean get() = supportedAudioFormats.any { it.contains("Atmos", ignoreCase = true) }
    val summaryBadge: String
        get() = buildString {
            append(resolutionLabel)
            append(" • ${refreshRateHz}Hz")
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
        val hz = (mode?.refreshRate ?: 60f).toInt().coerceAtLeast(24)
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

        val audioList = detectAudioFormats(activity)
        val codecs = detectHardwareCodecs()
        val brand = Build.MANUFACTURER.replaceFirstChar { it.uppercase() }
        val model = Build.MODEL
        val brandModel = if (model.startsWith(brand, ignoreCase = true)) model else "$brand $model"

        return TvDisplayInfo(
            widthPx = w,
            heightPx = h,
            refreshRateHz = hz,
            resolutionLabel = resLabel,
            supportedHdrFormats = hdrList.distinct(),
            supportedAudioFormats = audioList,
            hardwareCodecs = codecs,
            deviceBrandModel = brandModel,
            androidVersion = "Android TV ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
        )
    }

    private fun detectAudioFormats(context: Context): List<String> {
        val found = mutableListOf<String>()
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && audioManager != null) {
            val devices = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            for (dev: AudioDeviceInfo in devices) {
                for (enc in dev.encodings) {
                    when (enc) {
                        AudioFormat.ENCODING_E_AC3_JOC -> found.add("Dolby Atmos (E-AC-3 JOC)")
                        AudioFormat.ENCODING_AC4 -> found.add("Dolby AC-4 Atmos")
                        AudioFormat.ENCODING_E_AC3 -> found.add("Dolby Digital Plus")
                        AudioFormat.ENCODING_AC3 -> found.add("Dolby Digital")
                        AudioFormat.ENCODING_DOLBY_TRUEHD -> found.add("Dolby TrueHD")
                        AudioFormat.ENCODING_DTS_HD -> found.add("DTS-HD")
                        AudioFormat.ENCODING_DTS -> found.add("DTS")
                    }
                }
            }
        }
        if (found.isEmpty()) found.add("PCM Stéréo / Multi-canal")
        return found.distinct()
    }

    private fun detectHardwareCodecs(): List<String> {
        val found = mutableListOf<String>()
        val list = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
        for (info in list) {
            if (info.isEncoder) continue
            val isHw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) info.isHardwareAccelerated else !info.name.startsWith("OMX.google.")
            if (!isHw) continue
            for (type in info.supportedTypes) {
                when {
                    type.equals("video/dolby-vision", ignoreCase = true) -> found.add("Dolby Vision HW")
                    type.equals("video/hevc", ignoreCase = true) -> found.add("HEVC (H.265 10-bit)")
                    type.equals("video/av01", ignoreCase = true) -> found.add("AV1 HW")
                    type.equals("video/avc", ignoreCase = true) -> found.add("H.264 AVC HW")
                }
            }
        }
        return found.distinct()
    }
}
