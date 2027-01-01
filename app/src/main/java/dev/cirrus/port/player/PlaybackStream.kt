package dev.cirrus.port.player

import dev.cirrus.port.data.ResolvedAudio
import java.io.IOException

/** One resolver per media data source. A byte offset belongs to one exact
 * file, even if the user changes quality while Media3 is reading ahead. */
internal class PlaybackStream(
    private val resolve: (Long, String?) -> ResolvedAudio?,
    private val clockMs: () -> Long,
) {
    private var id = 0L
    private var selected: ResolvedAudio? = null
    private var expiresAt = 0L

    fun open(trackId: Long, position: Long): ResolvedAudio {
        val previous = selected?.takeIf { id == trackId }
        val now = clockMs()
        if (previous != null && now < expiresAt) return previous
        val continuing = previous != null && position > 0L
        val stream = resolve(trackId, if (continuing) previous?.info?.level else null)
            ?: throw IOException("无法获取播放地址，可能需要登录或受版权限制")
        if (previous != null && continuing && !previous.sameFile(stream)) {
            throw IOException("音频版本已更换，无法按原文件位置继续播放")
        }
        id = trackId
        selected = stream
        // A missing TTL does not justify caching a signed URL across requests.
        expiresAt = now + stream.lifetimeSeconds.coerceIn(0L, 86400L) * 1000L
        return stream
    }

    private fun ResolvedAudio.sameFile(other: ResolvedAudio): Boolean {
        if (fileId != null && other.fileId != null) return fileId.equals(other.fileId, ignoreCase = true)
        if (sizeBytes > 0 && other.sizeBytes > 0 && sizeBytes != other.sizeBytes) return false
        return info == other.info
    }
}
