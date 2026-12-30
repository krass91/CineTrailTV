package com.cinetrail.tv.player

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.util.Log

/**
 * Runtime video codec capabilities of the current device.
 *
 * Torrentio and other addons return a mix of H.264, HEVC (8/10-bit), AV1 and HDR releases. TV
 * boxes and especially emulators often only decode H.264 reliably, so streams are ranked and
 * labelled according to what this device can actually play.
 */
object DeviceCodecs {

    private const val TAG = "CineTrailCodecs"

    /** Hardware HEVC decoder able to handle 1080p. */
    val supportsHevc: Boolean by lazy { probeHevc().first }

    /** Hardware HEVC Main10 (10-bit) decoder able to handle 1080p. */
    val supportsHevc10Bit: Boolean by lazy { probeHevc().second }

    val supportsAv1: Boolean by lazy { hasHardwareDecoder("video/av01") }

    private fun probeHevc(): Pair<Boolean, Boolean> {
        var anyHevc = false
        var main10 = false
        val list = runCatching { MediaCodecList(MediaCodecList.REGULAR_CODECS) }.getOrNull() ?: return false to false
        for (info in list.codecInfos) {
            if (info.isEncoder) continue
            if (info.supportedTypes.none { it.equals("video/hevc", ignoreCase = true) }) continue
            val caps = runCatching { info.getCapabilitiesForType("video/hevc") }.getOrNull() ?: continue
            val video = caps.videoCapabilities ?: continue
            val hardware = isHardwareCodec(info)
            val sizeOk = runCatching { video.isSizeSupported(1920, 1080) }.getOrDefault(false)
            val profiles = caps.profileLevels
            val hasMain10 = profiles.any { level ->
                level.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 ||
                    level.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10 ||
                    level.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10Plus
            }
            Log.i(TAG, "HEVC decoder ${info.name}: hw=$hardware 1080p=$sizeOk main10=$hasMain10")
            if (hardware && sizeOk) {
                anyHevc = true
                if (hasMain10) main10 = true
            }
        }
        Log.i(TAG, "Codec support: hevc=$anyHevc hevc10bit=$main10 av1=${runCatching { hasHardwareDecoder("video/av01") }.getOrDefault(false)}")
        return anyHevc to main10
    }

    private fun hasHardwareDecoder(mime: String): Boolean {
        val list = runCatching { MediaCodecList(MediaCodecList.REGULAR_CODECS) }.getOrNull() ?: return false
        for (info in list.codecInfos) {
            if (info.isEncoder) continue
            if (info.supportedTypes.none { it.equals(mime, ignoreCase = true) }) continue
            if (isHardwareCodec(info)) return true
        }
        return false
    }

    /**
     * Hardware check that also works on Android 7–9 TV boxes: MediaCodecInfo.isHardwareAccelerated
     * exists only from API 29, so older devices are classified by the codec name (Android's
     * software codecs are OMX.google.* / c2.android.*, vendor TV-box decoders are hardware).
     */
    private fun isHardwareCodec(info: MediaCodecInfo): Boolean {
        val flagged = runCatching { info.isHardwareAccelerated }.getOrNull()
        if (flagged != null) return flagged
        val name = info.name.lowercase()
        val software = name.startsWith("omx.google.") ||
            name.startsWith("c2.android.") ||
            name.startsWith("omx.ffmpeg.") ||
            name.startsWith("c2.ffmpeg.") ||
            name.contains(".sw.")
        return !software
    }

    private fun streamText(streamTitle: String?, streamName: String?, quality: String?): String =
        listOfNotNull(streamTitle, streamName, quality).joinToString(" ").lowercase()

    /**
     * TRUE when the stream description mentions a video codec/profile this device cannot decode
     * reliably (HEVC on non-HEVC hardware, HEVC 10-bit without Main10, AV1 without a decoder).
     */
    fun isUnsupported(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        val lower = text.lowercase()
        val hevc = listOf("x265", "h265", "h.265", "hevc").any { lower.contains(it) }
        val av1 = lower.contains("av1") || lower.contains("av01")
        val tenBit = listOf("10bit", "10-bit", "10 bit", "main10").any { lower.contains(it) }
        val h264 = listOf("x264", "h264", "h.264", "avc").any { lower.contains(it) }
        if (av1 && !supportsAv1) return true
        if (hevc && !supportsHevc) return true
        if (hevc && tenBit && !supportsHevc10Bit) return true
        if (tenBit && !h264 && !supportsHevc10Bit) return true
        return false
    }

    fun isUnsupported(streamTitle: String?, streamName: String?, quality: String?): Boolean =
        isUnsupported(streamText(streamTitle, streamName, quality))

    /**
     * Sort rank for the streams list (lower is better):
     * 0 = explicitly H.264/AVC (plays everywhere), 1 = codec not mentioned, 2 = unsupported codec.
     * The sort is stable, so seeder order from the addon is preserved inside each group.
     */
    fun streamRank(streamTitle: String?, streamName: String?, quality: String?): Int {
        val text = streamText(streamTitle, streamName, quality)
        if (isUnsupported(text)) return 2
        // On devices with hardware HEVC keep the addon's seeder order for all supported codecs
        // (top-seeded releases are usually HEVC/x265 and play fine, like in Stremio). Only when
        // the device cannot decode HEVC at all, explicitly H.264 streams are preferred.
        if (!supportsHevc) {
            val h264 = listOf("x264", "h264", "h.264", "avc").any { text.contains(it) }
            return if (h264) 0 else 1
        }
        return 0
    }

    /** Short label for the unsupported codec, used in warning badges. */
    fun unsupportedCodecLabel(streamTitle: String?, streamName: String?, quality: String?): String? {
        val text = streamText(streamTitle, streamName, quality)
        if (!isUnsupported(text)) return null
        return when {
            text.contains("av1") || text.contains("av01") -> "AV1"
            text.contains("x265") || text.contains("h265") || text.contains("h.265") || text.contains("hevc") -> "HEVC"
            text.contains("10bit") || text.contains("10-bit") || text.contains("10 bit") || text.contains("main10") -> "10-bit"
            else -> "CODEC"
        }
    }
}
