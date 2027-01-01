package dev.cirrus.port.ui

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * Systematic translation of the Cirrus WinUI animation parameters into Compose.
 *
 * Source of truth: `D:/pad mac/.upstream-cirrus/src/windows/Cirrus` (see `docs/WIN_ANDROID_GAP.md`).
 * All implicit transitions use Composition's default key-frame easing,
 * `bezier(0.41, 0.52 -> 0, 0.94)` (`FLYOUT_EASING` / `COMPOSITION_EASING`), which the WinUI
 * CommunityToolkit animations inherit when no explicit easing is set.
 */
internal const val LAYOUT_IMPLICIT_MS = 400
internal const val SHOW_MS = 400
internal const val HIDE_MS = 200
internal val SHOW_TRANSLATION_Y = 8.dp
internal val SHOW_TRANSLATION_X = 4.dp

internal const val CONTROL_STATE_MS = 100
internal const val SIDEBAR_STATE_MS = 200

/**
 * WinUI `SplitView_themeresources.xaml` inline pane open/close:
 * `SplitViewPaneAnimationOpenDuration = 0:0:0.2`, `KeySpline = 0.0,0.35 0.15,1.0`.
 * `SidebarView.xaml` uses CompactPaneLength=76 / OpenPaneLength=364.
 */
internal const val SPLITVIEW_PANE_MS = 200
internal val SPLITVIEW_PANE_EASING: CubicBezierEasing = CubicBezierEasing(0f, 0.35f, 0.15f, 1f)
internal val SIDEBAR_ICON_SIZE = 24.dp
internal val SIDEBAR_BUTTON_SIZE = 60.dp

/** `Controls/Drawer.xaml.cs`: open (0.4,0,0.4,1), close (0.6,0,0.4,1). */
internal fun drawerDurationMs(remainingFraction: Float, fullDurationMs: Int = 500): Int =
    (fullDurationMs * remainingFraction.coerceIn(0f, 1f)).roundToInt().coerceAtLeast(200)

internal val DRAWER_OPEN_EASE: CubicBezierEasing = CubicBezierEasing(0.4f, 0f, 0.4f, 1f)
internal val DRAWER_CLOSE_EASE: CubicBezierEasing = CubicBezierEasing(0.6f, 0f, 0.4f, 1f)

/** `LayoutImplicitAnimations` (Offset/Size/Opacity 0.4s) at the root of every WinUI page. */
internal fun pageEnter(): EnterTransition =
    fadeIn(animationSpec = tween(LAYOUT_IMPLICIT_MS, easing = FLYOUT_EASING))

internal fun pageExit(): ExitTransition =
    fadeOut(animationSpec = tween(HIDE_MS, easing = FLYOUT_EASING))

/**
 * `Implicit.ShowAnimations` `Opacity 0→1 0.4s` + `Translation From="0,8,0" To="0" 0.4s`;
 * `Implicit.HideAnimations` `Opacity 1→0 0.2s`.
 */
internal fun verticalRevealEnter(offsetPx: Int): EnterTransition =
    fadeIn(animationSpec = tween(SHOW_MS, easing = FLYOUT_EASING)) +
        slideInVertically(
            animationSpec = tween(SHOW_MS, easing = FLYOUT_EASING),
            initialOffsetY = { offsetPx },
        )

internal fun verticalRevealExit(): ExitTransition =
    fadeOut(animationSpec = tween(HIDE_MS, easing = FLYOUT_EASING))

/** Second group in AlbumDetail/PlaylistDetail/UserDetail: `Translation From="4,0,0"`. */
internal fun horizontalRevealEnter(offsetPx: Int): EnterTransition =
    fadeIn(animationSpec = tween(SHOW_MS, easing = FLYOUT_EASING)) +
        slideInHorizontally(
            animationSpec = tween(SHOW_MS, easing = FLYOUT_EASING),
            initialOffsetX = { offsetPx },
        )

internal fun horizontalRevealExit(): ExitTransition =
    fadeOut(animationSpec = tween(HIDE_MS, easing = FLYOUT_EASING))

/**
 * Header extended info / actions reveal used by detail and user headers.
 *
 * WinUI hides these with a 200 ms fade while the surrounding Grid keeps siblings in place, so this
 * helper fades over [SHOW_MS]/[HIDE_MS] while its layout height tracks the same 400 ms morph
 * `progress` as the cover/avatar. Using AnimatedVisibility's fade-only exit left the full height in
 * place for 200 ms and then snapped it to zero, which made the title/subtitle jump mid-morph.
 */
@Composable
internal fun CollapsingReveal(
    visible: Boolean,
    collapseProgress: Float,
    modifier: Modifier = Modifier,
    slideFromY: Int = 0,
    slideFromX: Int = 0,
    content: @Composable () -> Unit,
) = CollapsingReveal(visible, { collapseProgress }, modifier, slideFromY, slideFromX, content)

@Composable
internal fun CollapsingReveal(
    visible: Boolean,
    collapseProgress: () -> Float,
    modifier: Modifier = Modifier,
    slideFromY: Int = 0,
    slideFromX: Int = 0,
    content: @Composable () -> Unit,
) {
    val appear by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (visible) SHOW_MS else HIDE_MS,
            easing = FLYOUT_EASING,
        ),
        label = "collapsingReveal",
    )
    Box(
        modifier = modifier
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                val t = collapseProgress().coerceIn(0f, 1f)
                val height = (placeable.height * (1f - t)).roundToInt().coerceAtLeast(0)
                layout(placeable.width, height) {
                    placeable.placeRelative(0, 0)
                }
            }
            .graphicsLayer {
                alpha = appear
                translationX = (1f - appear) * slideFromX
                translationY = (1f - appear) * slideFromY
                clip = true
            },
    ) {
        content()
    }
}

/**
 * PlaybackControlBar.xaml.cs moves the text from x=60 to 80 and the top edge up by 20.
 * The desktop slider's 76 dp offset plus its 4 dp idle inset gives the same leading edge.
 * One track morphs from the border into that slot. Do not cross-fade two progress bars.
 */
internal data class MiniTimelineGeometry(
    val start: Dp, val end: Dp, val textStart: Dp, val expansion: Float, val surfaceLift: Dp,
) {
    val top: Dp get() = 10.dp * expansion
    val thickness: Dp get() = 2.dp + 6.dp * expansion
}

private fun cubicOut(t: Float) = 1f - (1f - t) * (1f - t) * (1f - t)

internal fun miniTimelineGeometry(
    artworkSize: Dp,
    expansion: Float,
): MiniTimelineGeometry {
    val t = expansion.coerceIn(0f, 1f)
    val restTextStart = 6.dp + artworkSize + 6.dp
    return MiniTimelineGeometry(
        // Clear the cover horizontally before descending through its 6 dp top margin.
        // Both axes share one reversible clock, so a mid-flight exit retraces the same path.
        start = (restTextStart + MINI_HOVER_INFO_OFFSET_X) * cubicOut(t),
        end = 22.dp * t,
        textStart = restTextStart + MINI_HOVER_INFO_OFFSET_X * t,
        expansion = t * t,
        // The chrome clears the cover first. This leaves visible downward travel for the
        // slider even though the whole bar expands upward from the bottom of the window.
        surfaceLift = -MINI_HOVER_ART_OFFSET_Y * cubicOut(t),
    )
}

/** `Themes/ListViewStyles.xaml` `EntranceThemeTransition IsStaggeringEnabled="False"` (0.3s fade). */
internal const val LIST_ENTER_MS = 300

internal fun listEntry(): EnterTransition =
    fadeIn(animationSpec = tween(LIST_ENTER_MS, easing = FLYOUT_EASING))

/**
 * `Views/OnLoaded` (11 views): `Clamp(RootScrollViewer.Translation.Y, -76, 0)` applied to
 * `ViewHeader.Translation.Y` in 11 views (scroll-driven header parallax).
 */
internal val PARALLAX_HEADER_MAX = 76.dp

/** `Themes/ButtonStyles.xaml` PointerDownThemeAnimation / PointerUpThemeAnimation (0.1s press). */
internal const val PRESS_MS = 100
internal const val PRESS_SCALE = 0.96f

/**
 * MainWindow.Navigate selects FromRight / FromLeft. WinUI ThemeTransitions.cpp
 * SlideNavigationTransitionInfo::CreateStoryboards switches opacity at the 150 ms hand-off.
 * Translating by viewport width instead made a tablet travel four times as far as a phone.
 */
internal const val SLIDE_NAV_EXIT_MS = 150
internal const val SLIDE_NAV_MS = 300
internal val SLIDE_NAV_ENTER_OFFSET = 200.dp
internal val SLIDE_NAV_EXIT_OFFSET = 150.dp
internal val NAV_IN_CURVE = CubicBezierEasing(0.1f, 0.9f, 0.2f, 1f)
internal val NAV_OUT_CURVE = CubicBezierEasing(0.7f, 0f, 1f, 0.5f)

internal fun slideNavigationEnter(fromRight: Boolean, density: Float = 1f): EnterTransition =
    slideInHorizontally(
        animationSpec = tween(SLIDE_NAV_MS, delayMillis = SLIDE_NAV_EXIT_MS, easing = NAV_IN_CURVE),
        initialOffsetX = { (SLIDE_NAV_ENTER_OFFSET.value * density).roundToInt() * if (fromRight) 1 else -1 },
    ) + fadeIn(animationSpec = snap(delayMillis = SLIDE_NAV_EXIT_MS))

internal fun slideNavigationExit(fromRight: Boolean, density: Float = 1f): ExitTransition =
    slideOutHorizontally(
        animationSpec = tween(SLIDE_NAV_EXIT_MS, easing = NAV_OUT_CURVE),
        targetOffsetX = { (SLIDE_NAV_EXIT_OFFSET.value * density).roundToInt() * if (fromRight) -1 else 1 },
    ) + fadeOut(animationSpec = snap(delayMillis = SLIDE_NAV_EXIT_MS))

/** `Controls/PlaybackControlBar.xaml.cs` pointer hover: artwork 48->68 (500ms), exit 400ms. */
internal const val MINI_HOVER_ENTER_MS = 500
internal const val MINI_HOVER_EXIT_MS = 400
internal const val MINI_HOVER_ART_SCALE = 68f / 48f
internal val MINI_HOVER_ART_OFFSET_Y = (-20).dp
internal val MINI_HOVER_INFO_OFFSET_X = 20.dp

/** `Controls/GlidySlider.cs` spring expansion (CompositionAnimationExtensions defaults). */
internal const val GLIDY_SLIDER_SPRING_PERIOD_MS = 150
internal const val GLIDY_SLIDER_SPRING_DAMPING = 0.8f
