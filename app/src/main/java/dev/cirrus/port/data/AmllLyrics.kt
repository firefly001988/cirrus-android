package dev.cirrus.port.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal data class AmllResponse(val code: Int, val body: String = "", val etag: String = "")

/** No NetEase cookies, app headers, referrers or cross-site redirects go to mirrors. */
internal object AmllLyrics {
    private val client by lazy {
        OkHttpClient.Builder().followRedirects(false).retryOnConnectionFailure(false).build()
    }

    fun request(trackId: Long, mirror: AmllMirror? = null): Request {
        require(trackId > 0L)
        return Request.Builder()
            .url(mirror?.trackUrl(trackId) ?: "https://api.amll.dev/v1/lyrics/get?ncmMusicId=$trackId")
            .header("Accept", if (mirror == null) "application/json" else "*/*")
            .build()
    }

    fun apiXml(json: String, trackId: Long): String? {
        val result = JSONObject(json)
        if (result.optInt("status") != 200) return null
        val data = result.optJSONObject("data") ?: return null
        val ids = data.optJSONArray("ncmMusicIds") ?: return null
        if ((0 until ids.length()).none { ids.optString(it) == trackId.toString() }) return null
        return data.optString("lyrics")
    }

    internal fun parseResponse(json: String, trackId: Long, durationMs: Long): List<LyricLine> =
        apiXml(json, trackId)?.let { parseAmllTtml(it, trackId, durationMs) }.orEmpty()

    suspend fun read(request: Request, timeoutMs: Long, limit: Long): AmllResponse =
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            call.timeout().timeout(timeoutMs, TimeUnit.MILLISECONDS)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)
                override fun onResponse(call: Call, response: Response) {
                    try {
                        val reply = response.use {
                            if (!it.isSuccessful) return@use AmllResponse(it.code)
                            val source = it.body?.source() ?: return@use AmllResponse(204)
                            // Also bound chunked and transparently decompressed responses.
                            if (source.request(limit + 1)) throw IOException("AMLL response too large")
                            AmllResponse(it.code, source.readUtf8(), it.header("ETag").orEmpty())
                        }
                        continuation.resume(reply)
                    } catch (e: IOException) {
                        continuation.resumeWithException(e)
                    }
                }
            })
        }

    /** The same public fixture is used for all routes. Do not send the user's
     * currently playing track during a speed test or count an HTML landing page. */
    suspend fun latency(mirror: AmllMirror): Long? = withContext(Dispatchers.IO) {
        val start = System.nanoTime()
        val id = AmllMirror.TEST_ID
        val result = attempt { read(request(id, mirror), 4_000, MAX_LYRIC_BYTES) } ?: return@withContext null
        val elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start).coerceAtLeast(1)
        elapsed.takeIf { result.code == 200 && parseAmllTtml(result.body, id).any { it.fragments.isNotEmpty() } }
    }

    const val MAX_LYRIC_BYTES = 2L * 1024 * 1024
}

internal inline fun <T> attempt(block: () -> T): T? = try {
    block()
} catch (cancelled: kotlinx.coroutines.CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
}
