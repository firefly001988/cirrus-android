package dev.cirrus.port.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.ui.composed
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Scroll-driven header parallax shared by the 11 upstream views whose OnLoaded declares
 * `Clamp(RootScrollViewer.Translation.Y, -max, 0)` -> `ViewHeader.Translation.Y`
 * (ForYou/Browse/Library/CloudDrive/Chart/Settings: -76; UserDetail: -232).
 *
 * The stored value is the **raw** vertical scroll offset (negative, unclamped). Upstream drives
 * `ViewHeader.Translation.Y` with the clamped value but decides Expanded/Compact from
 * `ScrollViewer.VerticalOffset >= threshold` (the real offset), so consumers clamp it for
 * translation and compare the raw value for `collapsed`. Clamping the state itself would make
 * the header expand again as soon as the user scrolls back up by `max` dp, long before the
 * content returns to the top.
 */
internal val LocalParallaxY = staticCompositionLocalOf { mutableFloatStateOf(0f) }

@Composable
internal fun rememberParallaxOffset(): MutableState<Float> = remember { mutableFloatStateOf(0f) }

/** Capture vertical scroll consumption and expose the raw scroll offset to the header. */
@Suppress("UNUSED_PARAMETER")
internal fun Modifier.parallaxScroll(
    offset: MutableState<Float>,
    max: Dp = PARALLAX_HEADER_MAX,
): Modifier = composed {
    val connection = remember(offset) {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                // Finger up (scrolling forward) consumes a negative y delta. Keep the raw offset
                // (no clamp) so the header only expands once the scroll position itself returns
                // below the threshold; translation clamps to -max in the header composables.
                val next = (offset.value + consumed.y).coerceAtMost(0f)
                if (next != offset.value) offset.value = next
                return Offset.Zero
            }
        }
    }
    recordBackdrop(LocalPageBackdrop.current).nestedScroll(connection)
}
