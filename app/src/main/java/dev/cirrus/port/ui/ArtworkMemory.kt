package dev.cirrus.port.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.LruCache
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.memory.MemoryCache
import java.lang.ref.WeakReference
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext

/** A page owns this history, including all its nested shelves. Full-size
 * images remain owned by Coil. No views, painters or activities are retained. */
internal class ArtworkMemory(
    maxBytes: Int = (Runtime.getRuntime().maxMemory() / 32).coerceIn(2L shl 20, 12L shl 20).toInt(),
) {
    data class Target(val url: String, val pixels: Int?, val crop: Boolean)

    private val seen = mutableMapOf<String, WeakReference<Bitmap>?>()
    private val presented = mutableSetOf<String>()
    private val keys = object : LinkedHashMap<Target, MemoryCache.Key>(128, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Target, MemoryCache.Key>) = size > 160
    }
    private open class Images(bytes: Int) : LruCache<String, Bitmap>(bytes) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    // A large source is always weak. Only evicted thumbnails (at most
    // PREVIEW_SIDE wide/tall) can be held while waiting for the page worker.
    private class Resize(val url: String, val source: WeakReference<Bitmap>, val evicted: Bitmap? = null)
    private val resize = Channel<Resize>(32, BufferOverflow.DROP_OLDEST)
    private val distant = Images(maxBytes / 4)
    private val recent = object : Images(maxBytes - maxBytes / 4) {
        override fun entryRemoved(evicted: Boolean, key: String, oldValue: Bitmap, newValue: Bitmap?) {
            if (!evicted) return
            val source = seen[key] ?: return
            resize.trySend(Resize(key, source, oldValue))
        }
    }
    val retainedBytes: Int get() = recent.size() + distant.size()

    fun hasDecoded(url: String) = url in seen && preview(url) != null
    fun hasShown(url: String) = url in presented
    fun present(url: String) = presented.add(url)
    fun key(target: Target) = keys[target]
    fun cached(context: Context, target: Target): Bitmap? =
        key(target)?.let { context.imageLoader.memoryCache?.get(it)?.bitmap?.valid() }
    fun preview(url: String): Bitmap? =
        original(url) ?: recent.get(url)?.valid() ?: distant.get(url)?.valid()

    private fun Bitmap.valid() = takeUnless { it.isRecycled }
    private fun original(url: String) = seen[url]?.get()?.valid()

    // Only store a still for drawables such as GIFs. Their live painter
    // must stay with the active image request and resume when back onscreen.
    fun loaded(target: Target, key: MemoryCache.Key?, drawable: Drawable?) {
        val bitmap = when {
            drawable == null -> null
            drawable is BitmapDrawable -> drawable.bitmap
            drawable.intrinsicWidth <= 0 || drawable.intrinsicHeight <= 0 -> null
            else -> {
                val scale = PREVIEW_SIDE.toFloat() / maxOf(drawable.intrinsicWidth, drawable.intrinsicHeight)
                try {
                    drawable.toBitmap(
                        (drawable.intrinsicWidth * scale).roundToInt().coerceAtLeast(1),
                        (drawable.intrinsicHeight * scale).roundToInt().coerceAtLeast(1),
                    )
                } catch (_: RuntimeException) {
                    // Some animated drawables only support a hardware canvas.
                    null
                }
            }
        }
        val url = target.url
        if (key != null) keys[target] = key
        if (bitmap == null || bitmap.isRecycled) {
            if (url !in seen) seen[url] = null
            return
        }
        if (original(url) === bitmap) return
        val source = WeakReference(bitmap)
        seen[url] = source
        // Small track covers are already thumbnail-sized. Do no extra work
        // for them until eviction. Never let a large poster flush the pool.
        if (bitmap.fits(PREVIEW_SIDE)) recent.put(url, bitmap)
        else resize.trySend(Resize(url, source))
    }

    /** Scale one cover at a time off the UI thread, discarding stale work
     * if the same URL has since reloaded. */
    suspend fun compact() {
        for (job in resize) {
            if (seen[job.url] !== job.source) continue
            val source = job.evicted ?: job.source.get() ?: continue
            val side = if (job.evicted == null) PREVIEW_SIDE else 16
            val preview = withContext(Dispatchers.Default) {
                if (source.isRecycled) return@withContext null
                try {
                    source.thumbnail(side)
                } catch (_: RuntimeException) {
                    // Some devices do not support scaling hardware bitmaps.
                    null
                }
            } ?: continue
            if (seen[job.url] !== job.source) continue
            val pool = if (job.evicted == null) recent else distant
            pool.put(job.url, preview)
        }
    }

    private fun Bitmap.fits(edge: Int) = width <= edge && height <= edge

    private fun Bitmap.thumbnail(edge: Int): Bitmap {
        if (fits(edge)) return this
        val factor = edge.toFloat() / maxOf(width, height)
        return Bitmap.createScaledBitmap(
            this, (width * factor).roundToInt().coerceAtLeast(1),
            (height * factor).roundToInt().coerceAtLeast(1), true,
        )
    }

    companion object {
        const val PREVIEW_SIDE = 96
    }
}
