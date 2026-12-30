package dev.cirrus.port.data

import java.util.Locale
import kotlin.math.roundToInt

/** Only values returned for this stream. A requested quality can be downgraded by the server. */
internal data class StreamInfo(
    val level: String = "",
    val codec: String = "",
    val bitsPerSecond: Int = 0,
) {
    fun display(selectedMime: String? = null, averageBitrate: Int = 0): String {
        val encoding = codecLabel(selectedMime) ?: codecLabel(codec)
        val lossy = encoding in setOf("MP3", "AAC", "OPUS", "VORBIS")
        val quality = when (level.trim().lowercase(Locale.ROOT)) {
            "standard" -> "标准"
            "higher" -> "较高"
            "exhigh" -> "高质量"
            "lossless" -> if (!lossy) "无损" else null
            "hires" -> if (!lossy) "高解析度无损" else null
            "jyeffect" -> "空间音频"
            "jymaster" -> "超清母带"
            "dolby" -> "杜比音效"
            else -> null
        }
        val rate = averageBitrate.takeIf { it > 0 } ?: bitsPerSecond
        return listOfNotNull(quality, encoding, rate.takeIf { it >= 1000 }?.let {
            "${(it / 1000.0).roundToInt()} kbps"
        }).joinToString(" · ")
    }
}

private fun codecLabel(raw: String?): String? = when (
    raw?.trim()?.lowercase(Locale.ROOT)?.removePrefix("audio/")?.substringBefore(';')
) {
    "mpeg", "mp3" -> "MP3"
    "flac", "x-flac" -> "FLAC"
    "mp4a-latm", "aac", "aac-adts" -> "AAC"
    "mp4", "m4a" -> "M4A"
    "alac" -> "ALAC"
    "ogg" -> "OGG"
    "opus" -> "OPUS"
    "vorbis" -> "VORBIS"
    "wav", "wave", "x-wav" -> "WAV"
    "raw", "pcm" -> "PCM"
    "ac3" -> "AC-3"
    "eac3", "eac3-joc" -> "E-AC-3"
    else -> null
}

internal class ResolvedAudio(val url: String, val info: StreamInfo)
