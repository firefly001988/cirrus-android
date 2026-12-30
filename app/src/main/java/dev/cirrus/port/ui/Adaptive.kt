package dev.cirrus.port.ui

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp

enum class WindowSizeClass { Compact, Medium, Expanded }

/**
 * Window-size information derived from the app's available width. The breakpoints follow
 * Material's compact / medium / expanded guidance and also drive the original desktop-like
 * rail metrics on tablets.
 */
@Immutable
data class AdaptiveLayout(
    val sizeClass: WindowSizeClass,
    val columns: Int,
    val isLandscape: Boolean,
    val isShort: Boolean,
) {
    val isCompact: Boolean get() = sizeClass == WindowSizeClass.Compact
    val isTablet: Boolean get() = sizeClass != WindowSizeClass.Compact
    val isExpanded: Boolean get() = sizeClass == WindowSizeClass.Expanded
}

val LocalAdaptiveLayout = staticCompositionLocalOf {
    AdaptiveLayout(WindowSizeClass.Compact, columns = 2, isLandscape = false, isShort = false)
}

fun adaptiveLayoutFor(width: Dp, height: Dp): AdaptiveLayout {
    val sizeClass = when {
        width < 600.dp -> WindowSizeClass.Compact
        width < 960.dp -> WindowSizeClass.Medium
        else -> WindowSizeClass.Expanded
    }
    val columns = when (sizeClass) {
        WindowSizeClass.Compact -> 2
        WindowSizeClass.Medium -> 4
        WindowSizeClass.Expanded -> if (width >= 1440.dp) 6 else 5
    }
    return AdaptiveLayout(
        sizeClass = sizeClass,
        columns = columns,
        isLandscape = width > height,
        isShort = height < 460.dp,
    )
}

/** Horizontal page padding that scales from phones to tablets. */
val AdaptiveLayout.pageHorizontalPadding: Dp
    get() = when (sizeClass) {
        WindowSizeClass.Compact -> 12.dp
        WindowSizeClass.Medium -> 24.dp
        WindowSizeClass.Expanded -> 32.dp
    }

/** Gallery grids that show circular artist avatars use one extra column on larger windows. */
val AdaptiveLayout.artistColumns: Int
    get() = when (sizeClass) {
        WindowSizeClass.Compact -> 3
        WindowSizeClass.Medium -> 5
        WindowSizeClass.Expanded -> 6
    }

val TabletRailWidth = 84.dp

/** SidebarView.xaml.cs OnSizeChanged uses the available window, independently of card columns. */
internal fun supportsInlinePane(width: Dp): Boolean = width >= 1000.dp
internal val QuickAccessWidth = 288.dp

// 154 dp account/toggle/back + five 60 dp destinations with 4 dp gaps + 68 dp station.
internal fun controlsInTitleBar(railHeight: Dp): Boolean = railHeight < 538.dp

// Six 60 dp destinations, two 8 dp edges and four 4 dp gaps. Below this height the
// destinations themselves must compact. Give the title row's end to the controls.
internal fun controlsAtTitleEnd(railHeight: Dp) = railHeight < 392.dp

internal data class NavigationPositions(
    val avatar: DpOffset,
    val toggle: DpOffset,
    val back: DpOffset,
    val brand: Dp,
    val opacity: Float,
)

/** One set of controls throughout IME and orientation changes. Lift along the rail first.
 * The logo makes room on the right. At very low heights, hand off at zero opacity so
 * the avatar can never fly across the page heading or through the wordmark. */
internal fun navigationPositions(
    width: Dp,
    lifted: Float,
    atEnd: Float,
    backSlot: Float,
): NavigationPositions {
    val t = lifted.coerceIn(0f, 1f)
    val end = atEnd.coerceIn(0f, 1f)
    val back = backSlot.coerceIn(0f, 1f)
    val transfer = kotlin.math.abs(1f - 2f * end)
    val shift = 10.dp * (1f - transfer)
    val brandStart = lerpDp(84.dp, 110.dp + 40.dp * back, (t * 1.45f).coerceAtMost(1f))
    val rightBrand = (width - 224.dp - 40.dp * back).coerceIn(8.dp, 84.dp)
    val brand = lerpDp(brandStart, rightBrand, end)
    if (end >= 0.5f) return NavigationPositions(
        avatar = DpOffset(width - 54.dp, -shift),
        toggle = DpOffset(width - 98.dp, 4.dp - shift),
        back = DpOffset(width - 138.dp, 4.dp - shift),
        brand = brand, opacity = transfer,
    )
    return NavigationPositions(
        avatar = DpOffset(14.dp, 62.dp * (1f - t) - shift),
        toggle = DpOffset(18.dp + 44.dp * t, 120.dp - 116.dp * t - shift),
        back = DpOffset(18.dp + 84.dp * t, 160.dp - 156.dp * t - shift),
        brand = brand, opacity = transfer,
    )
}
