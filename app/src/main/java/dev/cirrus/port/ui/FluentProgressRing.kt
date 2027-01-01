package dev.cirrus.port.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.progressSemantics
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp

internal const val RING_DURATION_MS = 2000

/**
 * WinUI ProgressRingIndeterminate.cpp rotates through 900° while growing a
 * semicircle, then catching its trailing edge up to its leading edge. At the
 * end of the second half the dot is exactly three turns from the start.
 */
internal fun ringStart(phase: Float): Float = phase * 900f + (phase - .5f).coerceAtLeast(0f) * 360f
internal fun ringSweep(phase: Float): Float = (minOf(phase, 1f - phase) * 360f).coerceAtLeast(.036f)

/** Non-interactive WinUI ring. Its 32 dp face also scales to the 16 dp inline size. */
@Composable
internal fun FluentProgressRing(
    modifier: Modifier = Modifier,
    color: Color = LocalCirrusColors.current.accent,
) {
    val progress = if (LocalPageVisible.current && LocalAdvancedEffects.current && LocalWindowInfo.current.isWindowFocused) {
        rememberInfiniteTransition(label = "progressRing").animateFloat(
            initialValue = 0f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(RING_DURATION_MS, easing = LinearEasing)),
            label = "ringPhase",
        )
    } else null
    Canvas(modifier.size(32.dp).progressSemantics()) {
        // The source uses radius 7 and stroke 1.5 on a 16-unit square.
        val diameter = size.minDimension * (14f / 16f)
        val phase = progress?.value ?: .5f
        drawArc(
            color = color, startAngle = ringStart(phase), sweepAngle = ringSweep(phase), useCenter = false,
            topLeft = center - Offset(diameter / 2, diameter / 2),
            size = Size(diameter, diameter),
            style = Stroke(width = size.minDimension * (1.5f / 16f), cap = StrokeCap.Round),
        )
    }
}
