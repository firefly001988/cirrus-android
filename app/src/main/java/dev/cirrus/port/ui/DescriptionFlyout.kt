package dev.cirrus.port.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun DescriptionFlyout(description: String, artist: Boolean = false, available: Boolean = true) {
    val text = remember(description) { description.trim() }
    if (text.isEmpty()) return
    val colors = LocalCirrusColors.current
    DescriptionTip(
        text, available = available,
        modifier = Modifier.padding(top = if (artist) 0.dp else 4.dp, bottom = if (artist) 0.dp else 10.dp),
    ) { control ->
        val lines = if (artist) 7 else if (!constraints.hasBoundedHeight) 3 else {
            val row = with(LocalDensity.current) { 16.sp.toDp() }
            ((maxHeight - 4.dp) / row).toInt().coerceIn(1, 3)
        }
        Text(
            text = if (artist) text else text.replace('\n', ' '),
            color = if (artist) colors.textSecondary else colors.textTertiary,
            fontSize = if (artist) 14.sp else 12.sp, lineHeight = if (artist) 20.sp else 16.sp,
            maxLines = lines, overflow = TextOverflow.Ellipsis,
            modifier = control.padding(vertical = 2.dp),
        )
    }
}

/** UserDetailView shows a compact bio preview. The teaching tip preserves the
 * original line breaks and labels the full text with the account name. */
@Composable
internal fun ProfileBioFlyout(
    name: String,
    bio: String,
    narrow: Boolean,
    available: Boolean,
) {
    val summary = remember(bio) { bio.trim().replace(Regex("\\s+"), " ") }
    if (summary.isEmpty()) return
    DescriptionTip(
        bio.trim(), available, heading = name, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
    ) { control ->
        Text(
            summary, color = LocalCirrusColors.current.textSecondary,
            fontSize = if (narrow) 14.sp else 16.sp, lineHeight = if (narrow) 20.sp else 22.sp,
            maxLines = if (narrow) 1 else 3, overflow = TextOverflow.Ellipsis,
            modifier = control.padding(vertical = 2.dp),
        )
    }
}

/** An unfocused popup lets an outside tap dismiss the description and reach
 * its target without an extra tap or a full-page scrim. */
@Composable
private fun DescriptionTip(
    text: String,
    available: Boolean,
    modifier: Modifier,
    heading: String = "",
    preview: @Composable BoxWithConstraintsScope.(Modifier) -> Unit,
) {
    val view = LocalView.current
    val density = LocalDensity.current
    val interaction = remember { MutableInteractionSource() }
    var open by remember(text) { mutableStateOf(false) }
    var closing by remember(text) { mutableStateOf(false) }
    var height by remember { mutableStateOf(320.dp) }
    var anchor by remember { mutableStateOf<LayoutCoordinates?>(null) }
    fun dismiss() {
        if (open) {
            open = false
            closing = true
        }
    }
    fun toggle() {
        if (open || !available) {
            dismiss()
            return
        }
        anchor?.takeIf { it.isAttached }?.let { coordinates ->
            val bounds = coordinates.boundsInWindow()
            height = with(density) {
                val below = (view.height - bounds.bottom).toDp() - 20.dp
                val above = bounds.top.toDp() - 20.dp
                (if (below >= 96.dp) below else maxOf(below, above)).coerceIn(72.dp, 320.dp)
            }
        }
        open = true
    }
    BackHandler(enabled = open, onBack = ::dismiss)
    LaunchedEffect(available) { if (!available) dismiss() }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val width = minOf(560.dp, maxWidth)
        preview(
            Modifier.fillMaxWidth().onGloballyPositioned { anchor = it }
                .clip(ControlShape).fluentSubtleFill(interaction, enabled = available)
                .fluentFocusRing(interaction, enabled = available)
                .fluentSpaceKey(interaction, enabled = available, onClick = ::toggle)
                .onPreviewKeyEvent {
                    if (it.key != Key.Escape || !open) false
                    else {
                        if (it.type == KeyEventType.KeyUp) dismiss()
                        true
                    }
                }
                .pointerInput(text) {
                    awaitEachGesture {
                        val press = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        // ACTION_OUTSIDE may have closed the unfocused popup just
                        // before this down reached its anchor. Do not reopen on up.
                        if (open || closing) {
                            press.consume()
                            dismiss()
                        }
                    }
                }
                .clickable(
                    interaction, indication = null, role = Role.Button, enabled = available,
                    onClickLabel = if (open) "收起简介" else "查看简介", onClick = ::toggle,
                ),
        )
        AnchoredFlyout(
            open && available, ::dismiss, alignEnd = false, focusable = false, onClosed = { closing = false },
        ) {
            MenuSurface(Modifier.width(width).heightIn(max = height)) {
                val tipInput = remember { MutableInteractionSource() }
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                        .clickable(tipInput, indication = null, onClickLabel = "收起简介", onClick = ::dismiss)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (heading.isNotBlank()) {
                        Text(
                            heading, color = LocalCirrusColors.current.accent, fontWeight = FontWeight.SemiBold,
                            fontSize = 20.sp, lineHeight = 28.sp,
                        )
                    }
                    Text(text, color = menuPalette().text, fontSize = 14.sp, lineHeight = 21.sp)
                }
            }
        }
    }
}
