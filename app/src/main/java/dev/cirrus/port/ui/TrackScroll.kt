package dev.cirrus.port.ui

import android.content.Context
import android.graphics.drawable.BitmapDrawable
import android.os.SystemClock
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.layout.LayoutCoordinates
import coil.decode.DataSource
import coil.imageLoader
import coil.request.SuccessResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** One sampler per viewport. A vertical page and all of its horizontal
 * shelves share the same request budget and animation clock. */
internal class TrackScroll(
    private val list: LazyListState,
    private val context: Context,
    private val parent: TrackScroll? = null,
    val memory: ArtworkMemory = parent?.memory ?: ArtworkMemory(),
    val horizontal: Boolean = false,
    private val rtl: Boolean = false,
) {
    private val queue: ArtworkQueue = parent?.queue ?: ArtworkQueue()
    val clock get() = queue.clock
    var viewport: LayoutCoordinates? = null
    var feed: ArtworkFeed? = null
        set(value) {
            if (field === value) return
            field = value
            queue.wake()
        }

    private val velocity = ArtworkVelocity()
    private var anchor = -1
    private var offset = 0
    private var firstIndex = 0
    private var firstOffset = 0
    private var lastTime = 0L
    private var downTime = 0L
    private var awaitingMove = false
    var touching = false
        set(value) {
            if (value == field) return
            field = value
            downTime = 0L
            awaitingMove = value
            queue.wake()
        }

    val atStart get() = list.firstVisibleItemIndex == 0
    val movingPosters get() = horizontal && feed?.poster == true && velocity.pace >= ArtworkPace.Fast
    private var span = 1
    private var skipTransit = false
    private val travelUntilPaint get() = velocity.speed * queue.latency.paintMs / 1000f
    val cheapTracks get() = !horizontal && feed != null && velocity.pace >= ArtworkPace.Fast && queue.latency.cheap
    // Honor parent clipping and speed even if the nested shelf itself
    // is stationary during a vertical fling.
    val pace: ArtworkPace
        get() {
            val local = if (velocity.pace == ArtworkPace.Transit && !skipTransit) ArtworkPace.Fast else velocity.pace
            return maxOf(local, parent?.pace ?: ArtworkPace.Rest)
        }

    // For slower reads, estimate travel through the halfway point of
    // the fade. Avoid decoding rows that will be gone by that time.
    private val travelUntilHalfFade get() = travelUntilPaint + velocity.speed * COVER_FAST_MS / 2000f
    private val ioBoundRows get() = !horizontal && feed != null && travelUntilPaint >= .5f
    val needsLead get() = pace == ArtworkPace.Fast && ((movingPosters && travelUntilPaint >= .5f) || ioBoundRows)
    val lookAhead get() = when {
        !needsLead -> pace.lookAhead
        // Wait for a whole poster of travel in the same direction before
        // spending a second network slot. The horizon still clips at 45%.
        clock.hasSlack && velocity.distanceSinceTurn * span >= (feed?.pixels ?: span) -> 2
        else -> 1
    }
    val direction get() = velocity.direction
    val slideSign get() = if (!horizontal) 0 else if (rtl) -direction else direction

    suspend fun watch() = coroutineScope {
        queue.attach(this@TrackScroll)
        try {
            if (parent == null) launch { queue.run() }
            snapshotFlow { list.isScrollInProgress }.collect { queue.wake() }
        } finally {
            queue.detach(this@TrackScroll)
        }
    }

    // Follow an overlapping item instead of multiplying a list index by
    // row height. The first item may be a large collapsing header.
    fun sample(time: Long): Boolean {
        val info = list.layoutInfo
        val entries = info.visibleItemsInfo
        val middle = entries.getOrNull(entries.size / 2)
        if (middle == null) {
            velocity.sample(0f, 0f, false)
            anchor = -1
            awaitingMove = false
            return false
        }
        // Scrollbar seeks can move the same list on successive frames
        // without holding Compose's isScrollInProgress flag between them.
        val moved = firstIndex != list.firstVisibleItemIndex || firstOffset != list.firstVisibleItemScrollOffset
        val scrolling = list.isScrollInProgress || (moved && time - lastTime in 1L..64_000_000L)
        firstIndex = list.firstVisibleItemIndex
        firstOffset = list.firstVisibleItemScrollOffset
        span = (info.viewportEndOffset - info.viewportStartOffset).coerceAtLeast(1)
        if (scrolling || velocity.pace != ArtworkPace.Rest) {
            val tracked = entries.firstOrNull { it.index == anchor }
            val travel = when {
                anchor < 0 -> 0f
                tracked != null -> (offset - tracked.offset).toFloat() / span
                middle.index > anchor -> 1f
                else -> -1f
            }
            val elapsed = ((time - lastTime) / 1_000_000f).coerceIn(1f, 64f)
            velocity.sample(travel, elapsed, scrolling)
            // Permit a cheap thumbnail even at very high speed if there
            // is time for both its decode and a full fast fade. Leave a
            // margin before resuming, just like the primary speed bands.
            if (velocity.pace == ArtworkPace.Transit) {
                val demand = when {
                    movingPosters -> travelUntilPaint / (1f + (feed?.pixels ?: 0).toFloat() / span)
                    cheapTracks -> travelUntilPaint + velocity.speed * COVER_FAST_MS / 1000f
                    ioBoundRows -> travelUntilHalfFade / (1f + MAX_LOOK_AHEAD)
                    else -> Float.POSITIVE_INFINITY
                }
                skipTransit = demand >= if (skipTransit) .86f else 1f
            } else skipTransit = false
            if (travel != 0f) awaitingMove = false
        }
        lastTime = time
        anchor = middle.index
        offset = middle.offset
        // Honor touch slop for a new press only. Actual displacement
        // releases the gate immediately, even before the finger lifts.
        if (awaitingMove) {
            if (downTime == 0L) downTime = time
            if (time - downTime >= 50_000_000L) awaitingMove = false
        }
        return scrolling || awaitingMove
    }

    val holding get() = awaitingMove

    private fun intersects(item: LayoutCoordinates): Boolean {
        val host = viewport?.takeIf { it.isAttached } ?: return false
        return inViewport(host.localBoundingBoxOf(item), host.size.width, host.size.height) &&
            parent?.intersects(item) != false
    }

    inner class Cover(
        val url: String,
        private val index: Int?,
        private val itemKey: Any? = null,
        private val target: ArtworkMemory.Target = ArtworkMemory.Target(url, null, false),
        private val painter: ArtworkPainter? = null,
        cached: Boolean = false,
    ) : RememberObserver {
        val owner get() = this@TrackScroll
        private var coordinates: LayoutCoordinates? = null
        private var promote = painter?.hasPreview == true && !cached
        private var request: Job? = null
        var ready by mutableStateOf(cached)
            private set

        fun placed(position: LayoutCoordinates) {
            if ((ready || promote) && painter != null && !painter.presented) {
                painter.exposed = position.isAttached && intersects(position)
            }
            if (!ready || promote) {
                coordinates = position
                queue.waitFor(this)
            }
        }

        /** Ignore clipped images, including a row whose padding alone has
         * entered. In motion, favor images that will stay in view longer. */
        fun priority(): Float {
            if (promote && pace >= ArtworkPace.Fast) return -1f
            val item = coordinates?.takeIf { it.isAttached } ?: return -1f
            val host = viewport?.takeIf { it.isAttached } ?: return -1f
            if (!inLayout()) return -1f
            val rect = host.localBoundingBoxOf(item)
            if (!inViewport(rect, host.size.width, host.size.height) || parent?.intersects(item) == false) return -1f
            if (promote) return 0f
            if (direction == 0) return 1f
            val center = if (horizontal) rect.center.x / host.size.width else rect.center.y / host.size.height
            val forward = (direction > 0) != (horizontal && rtl)
            val remaining = if (forward) center else 1f - center
            if (pace == ArtworkPace.Fast) {
                val half = if (horizontal) item.size.width * .5f / host.size.width else item.size.height * .5f / host.size.height
                if (remaining + half < (if (ioBoundRows) travelUntilHalfFade else travelUntilPaint)) return -1f
            }
            val fraction = if (horizontal) rect.width / item.size.width else rect.height / item.size.height
            return remaining + fraction * .5f
        }

        fun admit(scope: CoroutineScope) {
            queue.admit(this)
            ready = true
            if (painter == null) return
            if (!painter.presented) painter.exposed = true
            // Another copy or a directional request can finish between the
            // creation of this item and its actual arrival in the viewport.
            memory.cached(context, target)?.let {
                coordinates = null
                promote = false
                painter.accept(BitmapDrawable(context.resources, it))
                finish()
                return
            }
            val side = target.pixels ?: coordinates?.size?.let { maxOf(it.width, it.height) } ?: 1
            val preview = movingPosters && side > ArtworkMemory.PREVIEW_SIDE && !promote
            if (!preview) coordinates = null
            promote = false
            request = scope.launch {
                try {
                    val result = read(target, side, preview)
                    if (!isActive) return@launch
                    if (result == null) {
                        feed?.skipPrefetch(url)
                        return@launch
                    }
                    val drawable = result.drawable
                    memory.loaded(target, result.memoryCacheKey.takeUnless { preview }, drawable)
                    painter.accept(drawable)
                    // Keep drawing these pixels. Only upgrade the handful
                    // still visible at the end of the fast part of a fling.
                    if (preview && drawable is BitmapDrawable) {
                        promote = true
                        queue.waitFor(this@Cover)
                    }
                } finally {
                    finish()
                }
            }
        }

        fun usePrefetch(source: ArtworkMemory.Target, drawable: BitmapDrawable, preview: Boolean): Boolean {
            if (target != source || painter == null || !visible()) return false
            if (!painter.presented) painter.exposed = true
            if (!preview) coordinates = null
            ready = true
            promote = preview
            painter.accept(drawable)
            // Keep a small preview in the low-priority upgrade queue.
            return !preview
        }

        private fun inLayout() = index == null && itemKey == null || list.layoutInfo.visibleItemsInfo.any {
            (index == null || it.index == index) && (itemKey == null || it.key == itemKey)
        }

        fun visible() = coordinates?.let { it.isAttached && inLayout() && intersects(it) } == true

        fun finish() = queue.release(this)

        override fun onRemembered() = Unit
        override fun onAbandoned() = Unit
        override fun onForgotten() {
            coordinates = null
            request?.cancel()
            queue.forget(this)
            finish()
        }
    }

    suspend fun read(target: ArtworkMemory.Target, side: Int, preview: Boolean): SuccessResult? {
        val pixels = if (preview) ArtworkMemory.PREVIEW_SIDE else side.coerceAtLeast(1)
        val image = listArtworkRequest(context, target.url, pixels, target.crop, preview)
        val start = SystemClock.uptimeMillis()
        val result = context.imageLoader.execute(image) as? SuccessResult ?: return null
        if (result.dataSource != DataSource.MEMORY_CACHE) {
            queue.latency.record((SystemClock.uptimeMillis() - start).toFloat())
        }
        return result
    }

    fun ahead(leadMs: Float): String? {
        val source = feed ?: return null
        fun candidate(url: String) = url.isNotBlank() && source.canPrefetch(url) &&
            !queue.busy(url) && !memory.hasDecoded(url)
        if (pace == ArtworkPace.Rest) {
            if (source.tiny.isEmpty() || list.layoutInfo.visibleItemsInfo.isEmpty()) return null
            if (parent != null && !parent.intersects(viewport?.takeIf { it.isAttached } ?: return null)) return null
            return source.tiny.firstOrNull(::candidate)
        }
        val budget = lookAhead
        if (direction == 0 || budget == 0) return null
        val info = list.layoutInfo
        val reach = velocity.horizon(span, leadMs, budget)
        if (reach <= 0f) return null
        val edge = if (direction > 0) info.visibleItemsInfo.lastOrNull() else info.visibleItemsInfo.firstOrNull()
        edge ?: return null
        val distance = info.mainAxisItemSpacing + if (direction > 0) {
            edge.offset + edge.size - info.viewportEndOffset
        } else info.viewportStartOffset - edge.offset
        if (distance > reach) return null
        if (parent != null && !parent.intersects(viewport?.takeIf { it.isAttached } ?: return null)) return null
        val base = (edge.index + direction - source.firstSlot) * source.rows
        // Skip only the rows too close to the edge to show a useful
        // part of the fade. Speculation still stops inside the horizon.
        val skip = if (ioBoundRows && needsLead) {
            velocity.rowsToSkip(travelUntilHalfFade, clock.frameMs, span, distance, edge.size + info.mainAxisItemSpacing)
        } else 0
        for (n in 0 until budget) {
            val column = skip + n / source.rows
            if (distance + column * (edge.size + info.mainAxisItemSpacing) > reach) break
            val index = base + column * direction * source.rows + n % source.rows
            if (index !in 0 until source.size) break
            val url = source.urlAt(index)
            if (candidate(url)) return url
        }
        return null
    }
}
