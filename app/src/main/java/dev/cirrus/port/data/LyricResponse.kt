package dev.cirrus.port.data

import org.json.JSONObject

/** Request all versions on the existing NetEase v1 endpoint. A positive version
 * can suppress an unchanged track even though this device has no cached copy. */
internal fun lyricRequest(trackId: Long): JSONObject =
    JSONObject().put("id", trackId.toString()).put("cp", false).apply {
        for (field in listOf("lv", "tv", "rv", "kv", "yv", "ytv", "yrv")) put(field, -1)
    }

internal fun parseLyricResponse(response: JSONObject, durationMs: Long): List<LyricLine> =
    parseLyricVersions(response, durationMs).lines

internal fun parseLyricVersions(response: JSONObject, durationMs: Long): LoadedLyrics {
    val data = response.optJSONObject("data")
    fun field(name: String): String? {
        val value = data?.opt(name)?.takeUnless { it === JSONObject.NULL } ?: response.opt(name)
        return when (value) {
            is JSONObject -> value.nstr("lyric")
            is String -> value
            else -> null
        }?.takeUnless { it.isBlank() || it.trim() == "null" }
    }
    return parseNeteaseLyrics(
        original = field("lrc"),
        translation = field("tlyric"),
        timedTranslation = field("ytlrc"),
        b2b = field("yrc") ?: field("klyric"),
        romanization = field("romalrc"),
        timedRomanization = field("yromalrc"),
        trackDurationMs = durationMs,
    )
}
