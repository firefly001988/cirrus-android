package dev.cirrus.port.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.cirrus.port.data.Track
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first

internal val LocalDirectionalListMotion = staticCompositionLocalOf { true }

/** One clock per load. A horizontal shelf shares its page's admission window:
 * composing a shelf later during scrolling must not start a new animation. */
private class ListEntrance(val directional: Boolean, enabled: Boolean) {
    val ready = CompletableDeferred<Unit>()
    val progress = Animatable(0f)
    var active by mutableStateOf(enabled)
    var collecting by mutableStateOf(enabled)
        private set
    private val candidates = mutableMapOf<EntranceItem, LayoutCoordinates>()

    fun register(item: EntranceItem, bounds: LayoutCoordinates) {
        if (collecting) candidates[item] = bounds
    }

    fun finish() {
        candidates.clear()
        collecting = false
        active = false
    }

    // The entrance already fades the whole row. Give its initial frames
    // to layout and input, then admit the cold thumbnails as rows settle.
    val artworkReady get() = !active || progress.value >= .75f

    suspend fun start() {
        ready.await()
        // Seal after the first layout. Lazy prefetch can compose off-screen rows
        // during this frame, so composition alone is not proof of visibility.
        withFrameNanos { }
        candidates.forEach { (item, coordinates) ->
            item.visible = item.viewport.contains(coordinates)
        }
        val hasVisibleItems = candidates.keys.any { it.visible }
        candidates.clear()
        collecting = false
        if (hasVisibleItems && active) progress.animateTo(1f, tween(LIST_ENTER_MS, easing = FLYOUT_EASING))
        active = false
    }
}

private class EntranceItem(val viewport: ListViewport) {
    var visible = false
}

private class ListViewport(
    val entrance: ListEntrance,
    val horizontal: Boolean,
    val parent: ListViewport?,
) {
    var bounds: LayoutCoordinates? = null

    fun contains(child: LayoutCoordinates): Boolean {
        val viewport = bounds ?: return false
        if (!child.isAttached || !viewport.isAttached) return false
        val rect = viewport.localBoundingBoxOf(child, clipBounds = true)
        return inViewport(rect, viewport.size.width, viewport.size.height) && parent?.contains(child) != false
    }
}

internal fun inViewport(rect: Rect, width: Int, height: Int): Boolean =
    !rect.isEmpty && rect.right > 0f && rect.bottom > 0f && rect.left < width && rect.top < height

private val LocalListViewport = staticCompositionLocalOf<ListViewport?> { null }
internal val LocalTrackScroll = compositionLocalOf<TrackScroll?> { null }

@Composable
private fun WithViewport(
    state: LazyListState,
    horizontal: Boolean,
    refreshKey: Any?,
    modifier: Modifier,
    anchor: ScrollAnchor?,
    entranceKey: Any = state,
    animateItems: Boolean = true,
    feed: ArtworkFeed? = null,
    content: @Composable (Modifier) -> Unit,
) {
    val parent = if (animateItems) LocalListViewport.current else null
    val enabled = animateItems && LocalAdvancedEffects.current
    val directional = LocalDirectionalListMotion.current
    // Keep the completed clock on resize, layout changes, preferences and item
    // mutations. Only a fresh page/load or an explicit refresh reopens admission.
    val entrance = parent?.entrance ?: remember(entranceKey, refreshKey) { ListEntrance(directional, enabled) }
    val viewport = remember(entrance, horizontal, parent) { ListViewport(entrance, horizontal, parent) }
    // Admission closes after the first layout. Let those rows finish in
    // their existing layers when a drag begins. Snapping the shared clock
    // to its end made every visible row jump under the finger.
    if (parent == null) LaunchedEffect(entrance, enabled) {
        if (!enabled) entrance.finish()
        else if (entrance.active) entrance.start()
    }
    val parentScroll = LocalTrackScroll.current
    val memory = parentScroll?.memory ?: remember(entranceKey) { ArtworkMemory() }
    if (parentScroll == null) LaunchedEffect(memory) { memory.compact() }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val context = LocalContext.current
    val motion = remember(state, parentScroll, memory, horizontal, rtl, context) {
        TrackScroll(state, context, parentScroll, memory, horizontal, rtl)
    }
    SideEffect { motion.feed = feed }
    // A refresh can replace the entrance while its first batch is waiting.
    // Follow the new clock without tearing down an already running queue.
    val currentEntrance by rememberUpdatedState(entrance)
    LaunchedEffect(motion) {
        if (!currentEntrance.artworkReady) snapshotFlow { currentEntrance.artworkReady }.first { it }
        motion.watch()
    }
    CompositionLocalProvider(
        LocalListViewport provides viewport, LocalTrackScroll provides motion,
    ) {
        val host = modifier.onPlaced {
            motion.viewport = it
            if (entrance.collecting) {
                viewport.bounds = it
                if (parent == null) entrance.ready.complete(Unit)
            }
        }
        WithScrollIndicator(host, state, horizontal, anchor, content)
    }
}

@Composable
internal fun MotionColumn(
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    refreshKey: Any? = Unit,
    scrollAnchor: ScrollAnchor? = null,
    entranceKey: Any = state,
    animateItems: Boolean = true,
    trackCovers: List<Track> = emptyList(),
    firstTrackSlot: Int = 0,
    artwork: ArtworkFeed? = null,
    content: LazyListScope.() -> Unit,
) {
    val feed = artwork ?: trackArtworkFeed(trackCovers, firstTrackSlot, rows = 1)
    WithViewport(state, false, refreshKey, modifier, scrollAnchor, entranceKey, animateItems, feed) { host ->
        LazyColumn(host, state, contentPadding, verticalArrangement = verticalArrangement, content = content)
    }
}

@Composable
internal fun MotionRow(
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    horizontalArrangement: Arrangement.Horizontal = Arrangement.Start,
    refreshKey: Any? = Unit,
    trackCovers: List<Track> = emptyList(),
    rowsPerColumn: Int = 1,
    posters: ArtworkFeed? = null,
    content: LazyListScope.() -> Unit,
) {
    val feed = posters ?: trackArtworkFeed(trackCovers, firstSlot = 0, rows = rowsPerColumn)
    WithViewport(state, true, refreshKey, modifier, null, feed = feed) { host ->
        LazyRow(host, state, contentPadding, horizontalArrangement = horizontalArrangement, content = content)
    }
}

@Composable
internal fun Modifier.listElementMotion(): Modifier {
    val viewport = LocalListViewport.current ?: return this
    val entrance = viewport.entrance
    // Admission is a one-time decision. Ending an entrance on the first
    // drag should only update layers, not recompose every visible row.
    val item = remember(viewport) {
        Snapshot.withoutReadObservation { if (entrance.collecting) EntranceItem(viewport) else null }
    } ?: return this
    val sign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    return onPlaced { entrance.register(item, it) }.graphicsLayer {
        if (!entrance.active) {
            alpha = 1f
            translationX = 0f
            translationY = 0f
            scaleX = 1f
            scaleY = 1f
        } else if (entrance.collecting) {
            alpha = 0f
        } else if (item.visible) {
            val p = entrance.progress.value
            alpha = p
            if (entrance.directional) {
                if (viewport.horizontal) translationX = sign * (1f - p) * minOf(64.dp.toPx(), size.width * .3f)
                else {
                    translationY = (1f - p) * minOf(32.dp.toPx(), size.height * .5f)
                    scaleX = .96f + .04f * p
                    scaleY = scaleX
                }
            }
        }
    }
}
