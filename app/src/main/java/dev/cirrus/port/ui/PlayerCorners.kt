package dev.cirrus.port.ui

import android.app.Activity
import android.os.Build
import android.view.RoundedCorner
import android.view.View
import android.view.ViewTreeObserver
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** Physical corners in window pixels. They must not be mirrored by RTL. */
@Immutable
internal data class PlayerCorners(
    val topLeft: Float,
    val topRight: Float,
    val bottomRight: Float,
    val bottomLeft: Float,
) : Shape {
    fun fit(size: Size): PlayerCorners {
        val max = size.minDimension.coerceAtLeast(0f) * .5f
        return map { it.coerceIn(0f, max) }
    }

    inline fun map(transform: (Float) -> Float) = PlayerCorners(
        transform(topLeft), transform(topRight), transform(bottomRight), transform(bottomLeft),
    )

    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val radii = fit(size)
        return Outline.Rounded(
            RoundRect(
                Rect(0f, 0f, size.width, size.height),
                CornerRadius(radii.topLeft), CornerRadius(radii.topRight),
                CornerRadius(radii.bottomRight), CornerRadius(radii.bottomLeft),
            ),
        )
    }

    companion object {
        val Square = uniform(0f)
        fun uniform(radius: Float) = PlayerCorners(radius, radius, radius, radius)
    }
}

internal fun resolvePlayerCorners(
    reported: PlayerCorners?, fallback: Float, multiWindow: Boolean,
): PlayerCorners {
    // A missing corner on a partially rounded window is intentionally flat.
    if (reported != null && reported != PlayerCorners.Square) return reported
    return if (multiWindow) PlayerCorners.Square else PlayerCorners.uniform(fallback)
}

@RequiresApi(31)
private fun View.physicalCorners(): PlayerCorners? {
    val insets = rootWindowInsets ?: return null
    fun radius(position: Int): Float = insets.getRoundedCorner(position)?.radius?.toFloat() ?: 0f
    return PlayerCorners(
        radius(RoundedCorner.POSITION_TOP_LEFT), radius(RoundedCorner.POSITION_TOP_RIGHT),
        radius(RoundedCorner.POSITION_BOTTOM_RIGHT), radius(RoundedCorner.POSITION_BOTTOM_LEFT),
    )
}

/** Re-read the window's own insets on rotation, resizing and display changes.
 * Do not replace the insets listener Compose uses for navigation bars or IME. */
@Composable
internal fun rememberPlayerCorners(widthPx: Int, heightPx: Int): PlayerCorners {
    val view = LocalView.current
    val config = LocalConfiguration.current
    val fallback = with(LocalDensity.current) { 8.dp.toPx() }
    fun sample(): PlayerCorners = resolvePlayerCorners(
        if (Build.VERSION.SDK_INT >= 31) view.physicalCorners() else null,
        fallback, (view.context as? Activity)?.isInMultiWindowMode == true,
    )
    var corners by remember(view, config, widthPx, heightPx, fallback) { mutableStateOf(sample()) }
    DisposableEffect(view, config, widthPx, heightPx, fallback) {
        val observer = view.viewTreeObserver
        val listener = ViewTreeObserver.OnGlobalLayoutListener { corners = sample() }
        observer.addOnGlobalLayoutListener(listener)
        onDispose {
            val current = if (observer.isAlive) observer else view.viewTreeObserver
            current.removeOnGlobalLayoutListener(listener)
        }
    }
    return corners
}
