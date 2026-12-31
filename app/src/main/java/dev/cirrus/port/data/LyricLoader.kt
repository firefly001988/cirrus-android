package dev.cirrus.port.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.util.concurrent.TimeUnit

enum class LyricStyle(val label: String) {
    Word("辉光 · 分词"), Character("辉光 · 单字"), Classic("经典")
}

enum class LyricSource(val label: String) {
    AMLL("AMLL TTML DB"),
    NETEASE("网易云音乐"),
}

internal data class LoadedLyrics(val lines: List<LyricLine>, val source: LyricSource)

/** Called on the view model's main dispatcher. The two sources own their IO. */
internal class LyricLoader(
    private val netease: suspend (Long, Long) -> List<LyricLine>,
    private val amll: suspend (Long, Long) -> List<LyricLine>,
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private data class CacheKey(val id: Long, val preferAmll: Boolean)
    private data class Entry(val result: LoadedLyrics, val expires: Long)
    private val cache = LinkedHashMap<CacheKey, Entry>(32, .75f, true)

    fun clear() = cache.clear()

    suspend fun load(id: Long, durationMs: Long, preferAmll: Boolean): LoadedLyrics? {
        if (id <= 0L) return null
        val key = CacheKey(id, preferAmll)
        cache[key]?.takeIf { now() < it.expires }?.let { return it.result }

        val timed = if (!preferAmll) emptyList() else try {
            amll(id, durationMs)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Missing, unavailable or malformed TTML must not break the native lyrics path.
            emptyList()
        }
        currentCoroutineContext().ensureActive()
        // Prefer real word timings over a line-only match. Never splice the
        // text of one version into another recording's timings.
        val result = if (timed.any { it.fragments.isNotEmpty() }) {
            LoadedLyrics(timed, LyricSource.AMLL)
        } else {
            val native = try {
                netease(id, durationMs)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (timed.isEmpty()) throw e
                emptyList()
            }
            when {
                timed.isNotEmpty() && native.none { it.fragments.isNotEmpty() } -> LoadedLyrics(timed, LyricSource.AMLL)
                native.isNotEmpty() -> LoadedLyrics(native, LyricSource.NETEASE)
                else -> return null
            }
        }
        currentCoroutineContext().ensureActive()
        val minutes = if (preferAmll && result.source == LyricSource.NETEASE) 5L else 360L
        cache[key] = Entry(result, now() + TimeUnit.MINUTES.toMillis(minutes))
        if (cache.size > 32) cache.remove(cache.keys.first())
        return result
    }
}
