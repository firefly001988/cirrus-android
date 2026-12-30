package dev.cirrus.port.ui

import android.view.KeyEvent as AndroidKey
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import dev.cirrus.port.data.formatDuration
import java.util.Locale

/** The visible bounds and hit area are supplied by the caller. This keeps the
 * documented inactive gaps on either side of the playback transport intact. */
@Composable
internal fun Modifier.playerButton(
    description: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    tooltip: String = description,
    role: Role = Role.Button,
): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val down by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (down) PRESS_SCALE else 1f, tween(PRESS_MS, easing = FLYOUT_EASING), label = "playerPress",
    )
    return fluentTooltip(tooltip, interaction, enabled, dark = true)
        .fluentFocusRing(interaction, enabled = enabled, dark = true)
        .fluentSubtleFill(interaction, enabled = enabled, dark = true)
        .clip(ControlShape)
        .fluentSpaceKey(interaction, enabled, onClick)
        .clickable(interaction, indication = null, role = role, enabled = enabled, onClick = onClick)
        .semantics { contentDescription = description }
        .graphicsLayer { scaleX = scale; scaleY = scale }
}

internal fun mediaTime(ms: Long): String {
    val elapsed = ms.coerceAtLeast(0L)
    if (elapsed < 3_600_000L) return formatDuration(elapsed)
    return String.format(Locale.getDefault(), "%d:%02d:%02d", elapsed / 3_600_000L, elapsed / 60_000L % 60, elapsed / 1000L % 60)
}

internal fun adjustedRangeValue(
    keyCode: Int,
    current: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    page: Float,
): Float? {
    val target = when (keyCode) {
        AndroidKey.KEYCODE_DPAD_LEFT, AndroidKey.KEYCODE_DPAD_DOWN -> current - step
        AndroidKey.KEYCODE_DPAD_RIGHT, AndroidKey.KEYCODE_DPAD_UP -> current + step
        AndroidKey.KEYCODE_PAGE_UP -> current + page
        AndroidKey.KEYCODE_PAGE_DOWN -> current - page
        AndroidKey.KEYCODE_MOVE_HOME -> range.start
        AndroidKey.KEYCODE_MOVE_END -> range.endInclusive
        else -> return null
    }
    return target.coerceIn(range)
}

/** Expose the same range to touch, a physical keyboard and the accessibility service.
 * Modified arrows are reserved for the user's global playback shortcuts. */
@Composable
internal fun Modifier.fluentRangeInput(
    description: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    page: Float,
    enabled: Boolean,
    dark: Boolean,
    interaction: MutableInteractionSource,
    commit: (Float) -> Unit,
): Modifier {
    val current = value.coerceIn(range)
    val base = semantics(mergeDescendants = true) {
        contentDescription = description
        stateDescription = valueText
        progressBarRangeInfo = ProgressBarRangeInfo(current, range)
        if (!enabled) disabled()
        else setProgress { target ->
            if (target.isFinite()) commit(target.coerceIn(range))
            target.isFinite()
        }
    }
    if (!enabled) return base
    return base.fluentFocusRing(interaction, dark = dark)
        .hoverable(interaction)
        .onPreviewKeyEvent { event ->
            if (event.isCtrlPressed || event.isAltPressed || event.isMetaPressed) return@onPreviewKeyEvent false
            val next = adjustedRangeValue(event.key.nativeKeyCode, current, range, step, page)
                ?: return@onPreviewKeyEvent false
            if (event.type == KeyEventType.KeyDown) commit(next)
            true
        }
        .focusable(interactionSource = interaction)
}
