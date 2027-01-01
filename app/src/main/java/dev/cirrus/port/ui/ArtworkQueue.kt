package dev.cirrus.port.ui

import android.graphics.drawable.BitmapDrawable
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** All mutation is on the main thread. Only collect samples while a
 * gesture, animation or admission is live. Never observe offsets in composition. */
internal class ArtworkQueue {
    private val owners = linkedSetOf<TrackScroll>()
    private val changes = Channel<Unit>(Channel.CONFLATED)
    private val waiting = linkedSetOf<TrackScroll.Cover>()
    private val active = mutableMapOf<String, TrackScroll.Cover>()
    val latency = ArtworkLatency()
    val clock = ArtworkClock(::wake)
    private class Prefetch(val owner: TrackScroll, val feed: ArtworkFeed, val url: String) {
        val direction = owner.direction
        var visible = false
        lateinit var job: Job
    }
    private val pending = mutableMapOf<String, Prefetch>()

    fun busy(url: String) = url in pending || url in active

    fun wake() { changes.trySend(Unit) }

    fun attach(view: TrackScroll) {
        owners.add(view)
        wake()
    }

    fun detach(view: TrackScroll) {
        owners.remove(view)
        val iterator = pending.values.iterator()
        while (iterator.hasNext()) {
            val task = iterator.next()
            if (task.owner === view) {
                iterator.remove()
                task.job.cancel()
            }
        }
    }

    fun waitFor(cover: TrackScroll.Cover) {
        waiting.add(cover)
        wake()
    }

    fun forget(cover: TrackScroll.Cover) { waiting.remove(cover) }

    fun admit(cover: TrackScroll.Cover) {
        waiting.remove(cover)
        active[cover.url] = cover
    }

    fun release(cover: TrackScroll.Cover) {
        if (active[cover.url] !== cover) return
        active.remove(cover.url)
        if (waiting.isNotEmpty() || active.isEmpty()) wake()
    }

    suspend fun run() = coroutineScope {
        for (signal in changes) {
            do {
                val more = withFrameNanos { time ->
                    clock.advance(time)
                    latency.frameMs = clock.frameMs
                    var moving = false
                    var hold = false
                    var pace = ArtworkPace.Rest
                    for (view in owners) {
                        if (view.sample(time)) moving = true
                        if (view.holding) hold = true
                        if (view.pace > pace) pace = view.pace
                    }
                    if (pending.isNotEmpty()) updatePrefetches(pace)
                    val work = !hold && pump(this, pace)
                    moving || work || clock.running
                }
            } while (more && isActive)
        }
    }

    private fun pump(scope: CoroutineScope, pace: ArtworkPace): Boolean {
        val lead = pace == ArtworkPace.Fast && owners.any { it.needsLead }
        val fill = pace == ArtworkPace.Fast && clock.hasSlack && owners.any { it.cheapTracks }
        val parallel = when {
            lead -> if (clock.hasSlack) 4 else 2
            fill || pace == ArtworkPace.Fast && owners.any { it.movingPosters } -> 2
            else -> pace.parallel
        }
        val batch = if (fill) 2 else pace.batch
        val limit = parallel - pending.size
        var admitted = 0
        while (active.size < limit) {
            var best: TrackScroll.Cover? = null
            var score = -1f
            for (cover in waiting) {
                if (cover.owner !in owners || cover.url in active || cover.url in pending) continue
                val rank = cover.priority()
                if (rank > score) {
                    best = cover
                    score = rank
                    if (pace == ArtworkPace.Rest && rank > 0f) break
                }
            }
            if (best == null) break
            best.admit(scope)
            // Avoid a burst of decodes on first layout.
            if (++admitted == batch || best.owner.atStart) {
                if (!lead) return waiting.isNotEmpty()
                break
            }
        }
        val lookAhead = lead || pace.lookAhead > 0 || pace == ArtworkPace.Rest && active.isEmpty()
        if (lookAhead && active.size < limit) {
            val speculative = pending.values.count { !it.visible }
            for (view in owners) {
                if (pace != ArtworkPace.Rest && view.pace == ArtworkPace.Rest) continue
                val allowed = if (view.needsLead) view.lookAhead else 1
                if (speculative >= allowed) continue
                val url = view.ahead(latency.leadMs) ?: continue
                prefetch(scope, view, url)
                break
            }
        }
        return false
    }

    // As soon as the list catches up with an in-flight prefetch, count
    // it as visible. Reclaimed speculative slots are still part of the cap.
    private fun updatePrefetches(pace: ArtworkPace) {
        val iterator = pending.values.iterator()
        while (iterator.hasNext()) {
            val work = iterator.next()
            val visible = waiting.any { it.url == work.url && it.visible() }
            val passed = work.visible || work.owner.direction != work.direction || pace == ArtworkPace.Transit
            if (work.feed !== work.owner.feed || (!visible && passed)) {
                iterator.remove()
                work.job.cancel()
            } else work.visible = visible
        }
    }

    // Warming a preview never consumes its first visible animation.
    private fun prefetch(scope: CoroutineScope, view: TrackScroll, url: String) {
        val feed = view.feed ?: return
        val target = feed.target(url)
        val work = Prefetch(view, feed, url)
        val preview = view.movingPosters && feed.pixels > ArtworkMemory.PREVIEW_SIDE
        pending[url] = work
        work.job = scope.launch {
            try {
                val result = view.read(target, feed.pixels, preview)
                if (!isActive || pending[url] !== work) return@launch
                val drawable = result?.drawable
                if (drawable is BitmapDrawable) {
                    view.memory.loaded(target, result.memoryCacheKey.takeUnless { preview }, drawable)
                    // The leading edge can catch up to a pending request.
                    // Hand its pixels to visible slots without another fetch.
                    waiting.removeAll { it.usePrefetch(target, drawable, preview) }
                } else feed.skipPrefetch(url)
            } finally {
                if (pending[url] === work) {
                    pending.remove(url)
                    wake()
                }
            }
        }
    }
}
