package dev.cirrus.port.ui

import android.os.Build
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.PlayerViewMode
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/** Accumulate deadlines so e.g. 60 fps on a 90 Hz display alternates one and
 * two refresh intervals. Drop missed frames after a stall instead of catching up. */
internal class BackgroundFrameClock(rate: Int) {
    private val period = if (rate > 0) 1_000_000_000L / rate else 0L
    private var next = 0L

    fun due(now: Long): Boolean {
        if (period == 0L) return true
        if (now + period / 20 < next) return false
        next = if (next == 0L || now - next >= period) now + period else next + period
        return true
    }

    // Wake a little early to register for vsync. Only the display timestamp
    // decides whether to draw, even if a timer wakes early or the rate changes.
    fun waitMillis(now: Long): Long = ((next - now - 3_000_000L) / 1_000_000L).coerceAtLeast(0L)
}

/** Only playback-driven animation uses this clock. Touch, hover and drawer
 * transitions continue to use the window's unmodified Compose frame clock. */
internal val LocalPlaybackFrames = compositionLocalOf<MonotonicFrameClock?> { null }

internal suspend fun <T> withPlaybackFrame(frames: MonotonicFrameClock?, onFrame: (Long) -> T): T =
    if (frames == null) withFrameNanos(onFrame) else frames.withFrameNanos(onFrame)

@Composable
internal fun rememberPlaybackFrames(rate: Int): MonotonicFrameClock? {
    if (rate <= 0) return null
    val requests = remember(rate) { Channel<Unit>(Channel.CONFLATED) }
    val frames = remember(requests) { BroadcastFrameClock { requests.trySend(Unit) } }
    LaunchedEffect(frames) {
        val deadlines = BackgroundFrameClock(rate)
        // No timers or display callbacks without a consumer. A single vsync
        // serves all pending draws, including simultaneous lyric lines.
        for (request in requests) {
            while (frames.hasAwaiters) {
                delay(deadlines.waitMillis(System.nanoTime()))
                if (!frames.hasAwaiters) break
                val now = withFrameNanos { it }
                if (deadlines.due(now)) {
                    // Dispatch outside the callback, so observers of a lyric
                    // change can update the viewport before the same draw.
                    frames.sendFrame(now)
                    break
                }
            }
        }
    }
    return frames
}

internal fun progressDelayMs(position: Long, coarse: Boolean): Long =
    if (coarse) (1000L - position % 1000L).coerceAtLeast(250L) else 250L

/** An adaptive display can save power while the wave is the only motion.
 * This is a hint, independent of the clock. Keep Android's touch boost and
 * restore the host view as soon as the player stops or begins closing. */
@Composable
internal fun PlaybackRefreshHint(rate: Int) {
    if (Build.VERSION.SDK_INT < 35 || rate <= 0 || !LocalWindowInfo.current.isWindowFocused) return
    val transition = LocalPlayerTransition.current ?: return
    val expanded by remember(transition) { derivedStateOf { transition.progress.value >= 1f } }
    if (!expanded) return
    val view = LocalView.current
    DisposableEffect(view, rate) {
        val previous = view.requestedFrameRate
        val requested = rate.toFloat()
        view.requestedFrameRate = requested
        onDispose {
            if (view.requestedFrameRate == requested) view.requestedFrameRate = previous
        }
    }
}

@Composable
internal fun PlaybackFrames(vm: CirrusViewModel, content: @Composable () -> Unit) {
    val effects = LocalAdvancedEffects.current
    // Keep the same clock through both directions of the drawer animation.
    // It sleeps when the player has no pending animation.
    val frames = rememberPlaybackFrames(if (effects) vm.playbackFrameRate else 0)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val playback = vm.playback
    // Media3 already pushes seeks, track and play-state changes. Poll only
    // for the moving playhead while visible, in phase with the player.
    if (playback.isPlaying) {
        val tickClock = if (vm.showPlayer) frames else null
        if (tickClock != null && vm.dynamicBackground) PlaybackRefreshHint(vm.playbackFrameRate)
        val coarse = !LocalWindowInfo.current.isWindowFocused ||
            (!effects && (!vm.showPlayer || vm.playerViewMode != PlayerViewMode.Lyrics || vm.lyrics.isEmpty()))
        LaunchedEffect(lifecycle, playback, tickClock, coarse) {
            // Stop on PAUSE even if the window is stopped before it can recompose.
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (isActive) {
                    if (tickClock == null) playback.tick() else tickClock.withFrameNanos { playback.tick() }
                    delay(progressDelayMs(playback.positionMs, coarse))
                }
            }
        }
    }
    CompositionLocalProvider(LocalPlaybackFrames provides frames, content = content)
}
