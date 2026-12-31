package dev.cirrus.port.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** Read the local index and TTML first. Index transfers never block a track
 * change and only an up-to-date, complete snapshot can answer a miss. */
internal class AmllRepository(
    private val cache: AmllCache,
    private val scope: CoroutineScope,
    private val fetch: suspend (Request, Long, Long) -> AmllResponse = AmllLyrics::read,
) {
    data class Status(val info: AmllCache.Info = AmllCache.Info(), val updating: Boolean = false, val failed: Boolean = false)
    private val state = MutableStateFlow(Status())
    val status = state.asStateFlow()
    private var refresh: Job? = null
    private var retryAt = 0L
    private var generation = 0L

    suspend fun inspect() = withContext(Dispatchers.IO) {
        attempt { cache.info() }?.let { info -> state.update { it.copy(info = info) } }
    }

    @Synchronized fun update(mirror: AmllMirror?, force: Boolean = false) {
        if (refresh?.isActive == true || !force && System.nanoTime() < retryAt) return
        val epoch = generation
        state.value = state.value.copy(updating = true, failed = false)
        refresh = scope.launch(Dispatchers.IO) {
            val info = attempt { cache.info() } ?: AmllCache.Info()
            val refreshed = if (!force && cache.fresh(info)) info else sync(mirror, info)
            synchronized(this@AmllRepository) {
                if (epoch == generation) {
                    retryAt = if (refreshed == null) System.nanoTime() + TimeUnit.MINUTES.toNanos(10) else 0L
                    state.value = Status(refreshed ?: info, failed = refreshed == null)
                }
            }
        }
    }

    private suspend fun sync(mirror: AmllMirror?, old: AmllCache.Info): AmllCache.Info? {
        val urls = listOfNotNull(mirror?.indexUrl, AmllMirror.github.indexUrl,
            AmllMirror.mirrors.first { it.key == "dimeta" }.indexUrl).distinct().take(2)
        for (url in urls) {
            val meta = attempt {
                val request = Request.Builder().url(url).apply {
                    if (old.origin == url && old.etag.isNotEmpty()) header("If-None-Match", old.etag)
                }.build()
                val result = fetch(request, 10_000, 8L * 1024 * 1024)
                currentCoroutineContext().ensureActive()
                when {
                    result.code == 304 && old.origin == url -> cache.revalidated()
                    result.code == 200 -> cache.replaceIndex(result.body, url, result.etag)
                    else -> null
                }
            }
            if (meta != null) return meta
        }
        return null
    }

    suspend fun get(id: Long, durationMs: Long, mirror: AmllMirror?): List<LyricLine> = withContext(Dispatchers.IO) {
        val lookup = attempt { cache.lookup(id) }
        if (lookup != null) {
            currentCoroutineContext().ensureActive()
            state.update { it.copy(info = lookup.info) }
            if (!cache.fresh(lookup.info)) update(mirror)
            if (lookup.xml != null) {
                val lines = parseAmllTtml(lookup.xml, id, durationMs)
                if (lines.isNotEmpty()) return@withContext lines
            }
            if (lookup.missing) return@withContext emptyList()
        }

        // A manual selection takes priority. With a warm catalog a direct
        // file is sufficient, so the API is only a fallback for that file.
        val first = mirror ?: AmllMirror.github.takeIf { lookup != null && cache.fresh(lookup.info) }
        val routes = listOf(first, if (first == null) AmllMirror.github else null)
        withTimeoutOrNull(2_600) {
            for (route in routes) {
                currentCoroutineContext().ensureActive()
                val reply = attempt { fetch(AmllLyrics.request(id, route), 1_600, AmllLyrics.MAX_LYRIC_BYTES) }
                    ?: continue
                if (reply.code == 429 || reply.code == 404 && route == null) break
                if (reply.code != 200) continue
                val xml = if (route == null) attempt { AmllLyrics.apiXml(reply.body, id) } ?: continue else reply.body
                val lines = parseAmllTtml(xml, id, durationMs)
                if (lines.isEmpty()) continue
                currentCoroutineContext().ensureActive()
                attempt { cache.put(id, xml) }?.let { info -> state.update { it.copy(info = info) } }
                return@withTimeoutOrNull lines
            }
            emptyList()
        }.orEmpty()
    }

    @Synchronized fun stopUpdating(): Job? {
        generation++
        retryAt = 0L
        val job = refresh
        refresh = null
        job?.cancel()
        state.update { it.copy(updating = false) }
        return job
    }

    suspend fun clear() {
        stopUpdating()?.join()
        withContext(Dispatchers.IO) { cache.clear() }
        state.value = Status()
    }
}
