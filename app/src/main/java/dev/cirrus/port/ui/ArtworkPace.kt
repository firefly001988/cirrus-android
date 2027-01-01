package dev.cirrus.port.ui

import kotlin.math.abs
import kotlin.math.min

internal const val MAX_LOOK_AHEAD = .45f

/** Velocity is measured in viewports/second. A dp/s limit behaves very
 * differently in a narrow shelf and a full-screen tablet playlist. */
internal enum class ArtworkPace(val parallel: Int, val batch: Int, val lookAhead: Int) {
    Rest(4, 3, 0),
    Slow(3, 2, 1),
    Cruise(3, 1, 2),
    Fast(1, 1, 0),
    Transit(0, 0, 0),
}

internal class ArtworkVelocity {
    var speed = 0f
        private set
    var direction = 0
        private set
    var pace = ArtworkPace.Rest
        private set
    var distanceSinceTurn = 0f
        private set

    /** Track a change of direction immediately, but damp small frame-time
     * variations within a gesture. An idle finger is not a fling. */
    fun sample(distance: Float, elapsedMs: Float, scrolling: Boolean) {
        if (!scrolling) {
            speed = 0f
            direction = 0
            distanceSinceTurn = 0f
            pace = ArtworkPace.Rest
            return
        }
        val sign = distance.compareTo(0f)
        val delta = elapsedMs.coerceAtLeast(1f)
        val instant = min(24f, abs(distance) * 1000f / delta)
        if (sign != 0 && sign != direction) {
            direction = sign
            distanceSinceTurn = abs(distance)
            speed = instant
        } else {
            distanceSinceTurn += abs(distance)
            // Faster attack than release. At 60 Hz a single empty frame
            // shouldn't turn a fling into a batch of image requests.
            val smoothing = if (instant > speed) 12f else 45f
            speed += (instant - speed) * (delta / (delta + smoothing))
        }
        // At ~8 screens/s a cover would be gone in about 125 ms.
        // Re-open before the fling has finished, with separate exit speeds.
        pace = when {
            speed >= 8f || pace == ArtworkPace.Transit && speed > 6f -> ArtworkPace.Transit
            speed >= 3.6f || pace >= ArtworkPace.Fast && speed > 2.6f -> ArtworkPace.Fast
            speed >= 1.15f || pace >= ArtworkPace.Cruise && speed > .85f -> ArtworkPace.Cruise
            else -> ArtworkPace.Slow
        }
    }

    /** One short lead for fetch/decode and delivery to the next frame.
     * A direction reversal drops the old edge even before the row changes. */
    fun horizon(viewport: Int, leadMs: Float, budget: Int = pace.lookAhead): Float =
        if (budget == 0 || speed < .04f) 0f
        else min(viewport * MAX_LOOK_AHEAD, viewport * speed * leadMs / 1000f)

    /** The row nearest the edge may already be too late. Allow one
     * delivery frame, then pick the nearest viable row within the horizon. */
    fun rowsToSkip(travelUntilHalfFade: Float, frameMs: Float, viewport: Int, gap: Int, stride: Int): Int {
        val lead = (travelUntilHalfFade - 1f + speed * frameMs / 1000f) * viewport
        return ((lead - gap) / stride.coerceAtLeast(1)).toInt().coerceAtLeast(0)
    }
}

/** A bounded estimate uses the actual cold path only. Cache hits must not
 * train the prefetcher to expect the next disk or network fetch to be free. */
internal class ArtworkLatency {
    private val recent = FloatArray(5) { 60f }
    private val sorted = recent.copyOf()
    private var next = 0
    var frameMs = 1000f / 60f
    val cheap get() = sorted[2] <= frameMs / 2
    val paintMs get() = sorted[2] + frameMs
    val leadMs get() = (paintMs + frameMs).coerceIn(64f, 240f)

    fun record(elapsedMs: Float) {
        // Initial decoder setup and one slow I/O must not starve the
        // entire next gesture. Take a rolling median without allocations.
        recent[next] = elapsedMs
        next = (next + 1) % recent.size
        recent.copyInto(sorted)
        sorted.sort()
    }
}
