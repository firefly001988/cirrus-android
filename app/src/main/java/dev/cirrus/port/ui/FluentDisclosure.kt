package dev.cirrus.port.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

private data class ChevronState(val expanded: Boolean, val pressed: Boolean)
private val CHEVRON_TURN = CubicBezierEasing(.167f, .167f, 0f, 1f)
private val CHEVRON_SETTLE = CubicBezierEasing(.35f, 0f, 0f, 1f)

/** A visual indicator only. The whole header owns focus, semantics and click handling. */
@Composable
internal fun FluentChevron(
    expanded: Boolean,
    modifier: Modifier = Modifier,
    tint: Color = LocalCirrusColors.current.textSecondary,
    pressed: Boolean = false,
) {
    // AnimatedChevronUpDownSmallVisualSource: press travels 2 of 48 units,
    // release reaches 6 units after 5 frames and settles over the next 14.
    val effects = LocalAdvancedEffects.current
    val state = updateTransition(ChevronState(expanded, pressed), label = "chevron")
    val angle by state.animateFloat(
        transitionSpec = {
            if (effects) tween(167, delayMillis = if (initialState.pressed) 83 else 0, easing = CHEVRON_TURN)
            else snap()
        },
        label = "turn",
    ) { if (it.expanded) 180f else 0f }
    val offset by state.animateFloat(
        transitionSpec = {
            val peak = if (targetState.expanded) 2f else -2f
            when {
                !effects -> snap()
                initialState.pressed && initialState.expanded != targetState.expanded -> keyframes {
                    durationMillis = 317
                    peak at 83 using CHEVRON_SETTLE
                }
                else -> tween(150, easing = CHEVRON_TURN)
            }
        },
        label = "press",
    ) { if (!it.pressed) 0f else if (it.expanded) 2f / 3f else -2f / 3f }
    Canvas(
        modifier.size(12.dp).graphicsLayer {
            rotationZ = angle
            translationY = offset.dp.toPx()
        },
    ) {
        val path = Path().apply {
            moveTo(size.width * .11f, size.height * .30f)
            lineTo(size.width * .50f, size.height * .69f)
            lineTo(size.width * .89f, size.height * .31f)
        }
        drawPath(path, tint, style = Stroke(1.3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
