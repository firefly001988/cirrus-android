package dev.cirrus.port.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.progressSemantics
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

private val progressEasing = CubicBezierEasing(.4f, 0f, .6f, 1f)

/** WinUI ProgressBar.xaml, Indeterminate state. Two independently eased segments
 * share a two-second clock. The track is hidden and the containing page stays usable. */
@Composable
internal fun FluentProgressBar(modifier: Modifier = Modifier) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(150)
        visible = true
    }
    if (!visible) return

    val color = LocalCirrusColors.current.accent
    val clock = if (LocalPageVisible.current && LocalAdvancedEffects.current && LocalWindowInfo.current.isWindowFocused) {
        rememberInfiniteTransition(label = "pageLoading").animateFloat(
            initialValue = 0f, targetValue = 2_000f,
            animationSpec = infiniteRepeatable(tween(2_000, easing = LinearEasing)),
            label = "progressTime",
        )
    } else null
    Canvas(
        modifier.fillMaxWidth().height(3.dp).clipToBounds()
            .progressSemantics().semantics {
                stateDescription = "正在加载"
                liveRegion = LiveRegionMode.Polite
            },
    ) {
        // Only the draw phase observes time. A stationary middle segment still
        // marks a pending load with animations off or the window out of focus.
        val time = clock?.value ?: 700f
        fun segment(start: Float, duration: Float, fraction: Float, from: Float, to: Float) {
            val progress = progressEasing.transform(((time - start) / duration).coerceIn(0f, 1f))
            val width = size.width * fraction
            val position = width * (from + (to - from) * progress)
            val x = if (layoutDirection == LayoutDirection.Rtl) size.width - position - width else position
            drawRoundRect(color, Offset(x, 0f), Size(width, size.height), CornerRadius(size.height / 2))
        }
        segment(0f, 1_500f, .4f, -1f, 3f)
        segment(750f, 1_250f, .6f, -1.5f, 1.66f)
    }
}
