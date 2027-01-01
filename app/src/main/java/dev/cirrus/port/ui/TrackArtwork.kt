package dev.cirrus.port.ui

import android.content.Context
import android.graphics.Bitmap
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import com.google.accompanist.drawablepainter.rememberDrawablePainter
import dev.cirrus.port.R
import dev.cirrus.port.data.Track

internal const val SHORT_TRACK_LIST = 30
private const val SMALL_COVER_SET = 6

/** A feed indexes the data directly. No copying a playlist or composing
 * extra LazyRow items just to find the next cover. */
internal class ArtworkFeed(
    val size: Int,
    val pixels: Int,
    val rows: Int = 1,
    val firstSlot: Int = 0,
    val poster: Boolean = false,
    val crop: Boolean = poster,
    val urlAt: (Int) -> String,
) {
    fun target(url: String) = ArtworkMemory.Target(url, pixels.takeUnless { poster }, crop)

    // Never loop over failures or animated results that Coil cannot cache.
    // Only speculative lookups consult this set. A visible slot always retries.
    private val skipped = linkedSetOf<String>()
    fun canPrefetch(url: String) = url !in skipped

    fun skipPrefetch(url: String) {
        if (skipped.size >= 16) skipped.remove(skipped.first())
        skipped.add(url)
    }

    // Tiny, often repeated track art may fill remaining slots at rest. A
    // 30-track list with distinct covers still follows the viewport.
    val tiny = if (crop || size > SHORT_TRACK_LIST) emptyList() else {
        (0 until size).map(urlAt).filter { it.isNotBlank() }.distinct()
            .takeIf { it.size <= SMALL_COVER_SET }.orEmpty()
    }
}

@Composable
internal fun trackArtworkFeed(tracks: List<Track>, firstSlot: Int, rows: Int): ArtworkFeed? {
    if (tracks.isEmpty()) return null
    val side = if (LocalCompactLayout.current) 40.dp else 48.dp
    val pixels = with(LocalDensity.current) { side.roundToPx() }
    return remember(tracks, firstSlot, rows, pixels) {
        ArtworkFeed(tracks.size, pixels, rows, firstSlot) { tracks[it].cover }
    }
}

@Composable
internal fun <T> posterFeed(
    items: List<T>,
    side: Dp,
    rows: Int = 1,
    url: (T) -> String,
): ArtworkFeed {
    val context = LocalContext.current
    val pixels = with(LocalDensity.current) { side.roundToPx() }
    return remember(context, items, pixels, rows, url) {
        ArtworkFeed(items.size, pixels, rows, poster = true) { url(items[it]) }
    }
}

internal fun listArtworkRequest(
    context: Context,
    url: String,
    pixels: Int?,
    crop: Boolean,
    preview: Boolean = false,
): ImageRequest = ImageRequest.Builder(context).data(url)
    // The first visible draw owns the fade, also on Coil memory hits.
    .crossfade(false)
    .scale(if (crop) Scale.FILL else Scale.FIT)
    .apply {
        if (pixels != null) size(pixels).precision(Precision.INEXACT)
        // Fast-pass thumbnails already live in the page preview budget.
        // Never let one overwrite the final resolution in Coil's memory cache.
        if (preview) memoryCachePolicy(CachePolicy.DISABLED)
        // Keep the thumbnail and palette paths on the same bitmap type.
        // Switching to hardware buffers mid-fling can stall the first upload.
        allowHardware(false)
    }
    .build()

@Composable
internal fun ListArtwork(
    url: String,
    description: String?,
    modifier: Modifier = Modifier.fillMaxSize(),
    contentScale: ContentScale = ContentScale.Fit,
    @DrawableRes placeholderRes: Int = R.drawable.default_album_artwork,
    side: Dp? = null,
    listIndex: Int? = null,
    itemKey: Any? = null,
    onArtwork: ((Bitmap) -> Unit)? = null,
) {
    val motion = LocalTrackScroll.current
    if (motion == null) {
        CirrusImage(url, description, modifier, contentScale, placeholderRes, onArtwork = onArtwork)
        return
    }
    val placeholder = painterResource(placeholderRes)
    if (url.isBlank()) {
        Image(placeholder, description, modifier, contentScale = contentScale)
        return
    }
    val context = LocalContext.current
    val pixels = with(LocalDensity.current) { side?.roundToPx() }
    val target = remember(url, pixels, contentScale) {
        ArtworkMemory.Target(url, pixels, contentScale == ContentScale.Crop)
    }
    val cached = remember(context, motion, target) { motion.memory.cached(context, target) }
    val returning = remember(motion, target) { motion.memory.hasShown(url) }
    if (cached != null) {
        if (onArtwork != null) LaunchedEffect(cached, target) { onArtwork(cached) }
        if (returning) {
            Image(cached.asImageBitmap(), description, modifier, contentScale = contentScale)
            return
        }
    }
    val animate = LocalAdvancedEffects.current
    val directional = LocalDirectionalListMotion.current
    val painter = remember(motion, target, animate, directional, contentScale, placeholder) {
        val initial = cached ?: motion.memory.preview(url)
        ArtworkPainter(motion, url, placeholder.takeUnless { returning }, animate, directional, contentScale, initial)
    }
    val cover = remember(painter, listIndex, itemKey) {
        motion.Cover(url, listIndex, itemKey, target, painter, cached != null)
    }
    SideEffect { painter.onArtwork = onArtwork }
    painter.animated?.let {
        val animated = rememberDrawablePainter(it)
        SideEffect { painter.bind(animated) }
    }
    Image(painter, description, modifier.onGloballyPositioned(cover::placed))
}
