package dev.cirrus.port.data

import androidx.compose.runtime.Immutable
import org.json.JSONObject

/** The user record service has a different namespace from public playlist charts. */
enum class ListeningPeriod(val label: String, internal val type: Int, internal val key: String) {
    Week("最近七天", 1, "weekData"),
    AllTime("所有时间", 0, "allData"),
}

@Immutable
data class UserPlaybackRecord(val track: Track, val plays: Long, val score: Int)

internal fun listeningRecordRequest(userId: Long, period: ListeningPeriod): JSONObject {
    require(userId > 0) { "缺少用户 ID" }
    return JSONObject().put("uid", userId).put("type", period.type)
}

/** Keep service order. A hidden count and a relative score are distinct:
 * a zero count must never be converted into a fabricated number of plays. */
internal fun parseUserPlaybackRecords(json: JSONObject, period: ListeningPeriod): List<UserPlaybackRecord> =
    json.objects(period.key).mapNotNull { entry ->
        val track = entry.optJSONObject("song")?.let { parseTrack(it, entry.optJSONObject("privilege")) }
            ?: return@mapNotNull null
        UserPlaybackRecord(
            track = track,
            plays = entry.optLong("playCount").coerceAtLeast(0L),
            score = entry.optInt("score").coerceIn(0, 100),
        )
    }
