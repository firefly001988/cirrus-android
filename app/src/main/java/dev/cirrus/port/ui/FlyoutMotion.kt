package dev.cirrus.port.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import androidx.compose.ui.unit.dp

// LayoutTransition_partial.cpp, MenuPopupThemeTransition::CreateStoryboardImpl. Unload fades
// the current frame in place, even when it interrupts the entrance. Only SplitClose takes 167 ms.
internal const val MENU_OPACITY_MS = 83
internal const val MENU_OPEN_MS = 250
internal const val MENU_CLOSE_MS = MENU_OPACITY_MS
internal val FLYOUT_REVEAL = 8.dp

// Composition easing for the app's implicit animations; popup reveal uses WinUI's control spline.
internal val FLYOUT_EASING: CubicBezierEasing = COMPOSITION_EASING
internal val COMBO_EASING = CubicBezierEasing(0f, 0f, 0f, 1f)
internal const val COMBO_OPACITY_MS = 83
internal const val COMBO_OPEN_MS = 250
internal const val COMBO_CLOSE_MS = 167
internal const val COMBO_PILL_MS = 167
internal const val COMBO_PILL_MIN_SCALE = 0.625f

internal enum class PopupMotionKind { Menu, ComboBox }

internal data class PopupFrame(val reveal: Float, val opacity: Float)

internal fun popupDuration(kind: PopupMotionKind, opening: Boolean): Int = when (kind) {
    PopupMotionKind.Menu -> if (opening) MENU_OPEN_MS else MENU_CLOSE_MS
    PopupMotionKind.ComboBox -> if (opening) COMBO_OPEN_MS else COMBO_CLOSE_MS
}

/** One monotone timeline for the mask and opacity. Never run a reverse translation on unload. */
internal fun popupFrame(
    kind: PopupMotionKind,
    opening: Boolean,
    from: PopupFrame,
    fraction: Float,
): PopupFrame {
    val t = fraction.coerceIn(0f, 1f)
    val duration = popupDuration(kind, opening)
    val fade = if (kind == PopupMotionKind.Menu) MENU_OPACITY_MS else COMBO_OPACITY_MS
    if (opening) {
        val opacity = (t * duration / fade).coerceAtMost(1f)
        return PopupFrame(
            from.reveal + (1f - from.reveal) * COMBO_EASING.transform(t),
            from.opacity + (1f - from.opacity) * opacity,
        )
    }
    // SplitCloseThemeAnimation fades only in the last 83 ms. The selected row stays in place.
    val extent = if (kind == PopupMotionKind.ComboBox) from.reveal * (1f - COMBO_EASING.transform(t))
        else from.reveal
    return PopupFrame(extent, from.opacity * ((1f - t) * duration / fade).coerceAtMost(1f))
}

/** Use the same reveal and opacity timing for a popup and an inline disclosure. */
internal suspend fun animatePopupFrames(
    kind: PopupMotionKind, opening: Boolean, from: PopupFrame, update: (PopupFrame) -> Unit,
) {
    animate(0f, 1f, animationSpec = tween(popupDuration(kind, opening), easing = LinearEasing)) { time, _ ->
        update(popupFrame(kind, opening, from, time))
    }
}

@Stable
internal class PopupMotion(private val kind: PopupMotionKind, initialOpen: Boolean) {
    var mounted by mutableStateOf(initialOpen)
        private set
    var reveal by mutableFloatStateOf(0f)
        private set
    var opacity by mutableFloatStateOf(0f)
        private set

    // Popup creates a separate Android window. Don't consume the entrance while it is still
    // being positioned, particularly on a cold start with a list of typeface previews.
    var positioned by mutableStateOf(false)

    suspend fun run(opening: Boolean, waitForLayout: Boolean) {
        if (!mounted) {
            reveal = 0f
            opacity = 0f
        }
        mounted = true
        if (opening && waitForLayout) snapshotFlow { positioned }.first { it }
        val from = PopupFrame(reveal, opacity)
        animatePopupFrames(kind, opening, from) { frame ->
            reveal = frame.reveal
            opacity = frame.opacity
        }
        mounted = opening
        if (!opening) positioned = false
    }
}

/** The effect cancels the previous direction. A cancelled exit cannot dismiss a reopened popup. */
@Composable
internal fun rememberPopupMotion(
    open: Boolean,
    kind: PopupMotionKind = PopupMotionKind.Menu,
    key: Any? = null,
    waitForLayout: Boolean = false,
    onClosed: () -> Unit = {},
): PopupMotion {
    val state = remember(kind, key) { PopupMotion(kind, open) }
    val complete by rememberUpdatedState(onClosed)
    LaunchedEffect(state, open) {
        if (!open && !state.mounted) return@LaunchedEffect
        state.run(open, waitForLayout)
        if (!open) complete()
    }
    return state
}
