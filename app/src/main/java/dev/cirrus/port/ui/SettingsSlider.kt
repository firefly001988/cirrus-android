package dev.cirrus.port.ui

import android.view.KeyEvent as AndroidKey
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import java.util.Locale
import kotlin.math.roundToInt

/** A 9 dp inset keeps the 18 dp thumb fully inside both ends of the track. */
internal fun sliderFraction(x: Float, width: Float, radius: Float, rtl: Boolean): Float {
    val span = width - 2 * radius
    val fraction = if (span > 0) ((x - radius) / span).coerceIn(0f, 1f) else .5f
    return if (rtl) 1f - fraction else fraction
}

private class DurationLabelPosition(
    val fraction: Float, val inset: Int, val gap: Int,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val travel = (anchorBounds.width - 2 * inset).coerceAtLeast(0)
        val center = anchorBounds.left + inset + (travel * fraction).roundToInt()
        val above = anchorBounds.top - gap - popupContentSize.height
        return IntOffset(
            (center - popupContentSize.width / 2).coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
            (if (above >= 0) above else anchorBounds.bottom + gap)
                .coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0)),
        )
    }
}

/** WinUI Slider: 4 dp track, 18 dp outer thumb and a 12 dp animated inner disc.
 * Tap commits on release. Horizontal drags alone capture input so a vertical
 * swipe can scroll the settings page without changing the stored duration. */
@Composable
internal fun CompactSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
) {
    val c = LocalCirrusColors.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val start = valueRange.start
    val end = valueRange.endInclusive
    val currentValue by rememberUpdatedState(value)
    val change by rememberUpdatedState(onValueChange)
    val finish by rememberUpdatedState(onValueChangeFinished)
    val input = remember { MutableInteractionSource() }
    val hovered by input.collectIsHoveredAsState()
    val focused by input.collectIsFocusedAsState()
    var pressing by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val radius = with(density) { 9.dp.toPx() }
    val fraction = ((value - start) / (end - start)).coerceIn(0f, 1f)
    val position = if (rtl) 1f - fraction else fraction
    val pressed = pressing || dragging
    val scale by animateFloatAsState(
        if (pressed) .71f else if (hovered) 1.167f else 1f,
        tween(if (pressed || hovered) 250 else 167, easing = COMBO_EASING), label = "durationThumb",
    )
    val duration = String.format(Locale.getDefault(), "%.1f 秒", value)

    fun commit(target: Float): Boolean {
        val next = target.coerceIn(start, end)
        if (!next.isFinite() || currentValue == next) return false
        change(next)
        finish()
        return true
    }

    Box(modifier.height(36.dp)) {
        Canvas(
            Modifier.fillMaxSize().fluentFocusRing(input)
                .hoverable(input)
                .onPreviewKeyEvent { event ->
                    val target = when (event.nativeKeyEvent.keyCode) {
                        AndroidKey.KEYCODE_DPAD_RIGHT -> value + if (rtl) -.5f else .5f
                        AndroidKey.KEYCODE_DPAD_LEFT -> value + if (rtl) .5f else -.5f
                        AndroidKey.KEYCODE_DPAD_UP -> value + .5f
                        AndroidKey.KEYCODE_DPAD_DOWN -> value - .5f
                        AndroidKey.KEYCODE_MOVE_HOME -> start
                        AndroidKey.KEYCODE_MOVE_END -> end
                        else -> return@onPreviewKeyEvent false
                    }
                    if (event.type == KeyEventType.KeyDown) commit(target)
                    true
                }
                .focusable(interactionSource = input)
                .semantics {
                    contentDescription = "交叉淡化时长"
                    stateDescription = duration
                    progressBarRangeInfo = ProgressBarRangeInfo(value, valueRange)
                    setProgress { commit(it) }
                }
                .pointerInput(start, end, radius, rtl) {
                    detectTapGestures(
                        onPress = {
                            pressing = true
                            try { tryAwaitRelease() } finally { pressing = false }
                        },
                        onTap = { p -> commit(start + sliderFraction(p.x, size.width.toFloat(), radius, rtl) * (end - start)) },
                    )
                }
                .pointerInput(start, end, radius, rtl) {
                    var original = currentValue
                    detectHorizontalDragGestures(
                        onDragStart = { original = currentValue; dragging = true },
                        onDragEnd = { dragging = false; finish() },
                        onDragCancel = { dragging = false; change(original) },
                    ) { touch, _ ->
                        val t = sliderFraction(touch.position.x, size.width.toFloat(), radius, rtl)
                        change(start + (end - start) * t)
                        touch.consume()
                    }
                },
        ) {
            val cy = size.height / 2f
            val h = 4.dp.toPx()
            val edge = CornerRadius(h / 2)
            val x = radius + (size.width - 2 * radius).coerceAtLeast(0f) * position
            val cap = Offset(x, cy)
            val fill = if (rtl) size.width - x else x
            val track = if (c.highContrast) c.textDisabled else c.strongStroke
            drawRoundRect(track, Offset(0f, cy - h / 2), Size(size.width, h), edge)
            drawRoundRect(c.accent, Offset(if (rtl) x else 0f, cy - h / 2), Size(fill, h), edge)
            if (!c.highContrast) drawCircle(c.strokeStrong, radius + 1.dp.toPx(), Offset(x, cy + 1.dp.toPx()))
            val thumb = when {
                c.highContrast -> c.controlFill
                c.isDark -> Color(0xFF454545)
                else -> Color.White
            }
            val outline = if (c.highContrast) c.accent else c.controlStroke
            drawCircle(thumb, radius, cap)
            drawCircle(outline, radius - .5.dp.toPx(), cap, style = Stroke(1.dp.toPx()))
            drawCircle(c.buttonFill(true, pressed, hovered, primary = true), 6.dp.toPx() * scale, cap)
        }
        if (pressed || (focused && LocalFluentInput.current.keyboardActive)) {
            val gap = with(density) { 4.dp.roundToPx() }
            Popup(popupPositionProvider = DurationLabelPosition(position, radius.roundToInt(), gap)) {
                Text(
                    duration, color = c.textPrimary, fontSize = 12.sp, lineHeight = 16.sp,
                    modifier = Modifier.shadow(if (c.highContrast) 0.dp else 6.dp, ControlShape)
                        .background(c.flyout, ControlShape).border(1.dp, c.stroke, ControlShape)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
    }
}
