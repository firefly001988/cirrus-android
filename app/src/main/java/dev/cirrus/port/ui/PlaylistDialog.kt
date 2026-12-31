package dev.cirrus.port.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.invisibleToUser
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cirrus.port.TextInputState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** The sidebar and Add to Playlist commands share one modal, including validation and retries. */
@Composable
internal fun NewPlaylistDialog(
    onCreate: suspend (String, Boolean) -> String?,
    onDismiss: () -> Unit,
    onCreated: () -> Unit = onDismiss,
) {
    val c = LocalCirrusColors.current
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val dialog = remember { ContentDialogState() }
    val interaction = remember { MutableInteractionSource() }
    var name by rememberSaveable { mutableStateOf("") }
    var privateList by rememberSaveable { mutableStateOf(false) }
    val busy = dialog.busy
    var error by remember { mutableStateOf<String?>(null) }
    val canCreate = name.isNotBlank() && dialog.acceptingInput
    val changePrivacy: (Boolean) -> Unit = { next ->
        if (dialog.acceptingInput) {
            privateList = next
            error = null
        }
    }
    val submit: () -> Unit = {
        val title = name.trim()
        val privacy = privateList
        if (title.isNotEmpty() && dialog.startSubmission()) {
            error = null
            scope.launch {
                var created = false
                try {
                    error = onCreate(title, privacy)
                    created = error == null
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    error = "创建失败，请稍后重试。"
                } finally {
                    dialog.endSubmission(if (created) onCreated else null)
                }
            }
        }
    }
    CirrusContentDialog(
        title = "新建歌单", onDismiss = onDismiss, state = dialog,
        actions = {
            DialogActions(
                primaryText = if (busy) "创建中…" else "创建",
                onPrimary = submit, primaryEnabled = canCreate,
                onClose = { dialog.finish(onDismiss) }, closeEnabled = !busy,
            )
        },
    ) {
        LaunchedEffect(Unit) { focus.requestFocus() }
        LaunchedEffect(error, busy) { if (error != null && !busy) focus.requestFocus() }
        DialogTitle("新建歌单")
        Spacer(Modifier.height(12.dp))
        DialogTextBox(
            value = name,
            onValueChange = {
                if (dialog.acceptingInput) {
                    name = it
                    error = null
                }
            },
            label = "歌单标题", onDone = submit, modifier = Modifier.focusRequester(focus),
            enabled = !busy, error = error,
        )
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.heightIn(min = 32.dp).clip(ControlShape)
                .fluentFocusRing(interaction, enabled = !busy)
                .fluentSpaceKey(interaction, !busy) { changePrivacy(!privateList) }
                .toggleable(
                    privateList, interaction, indication = null, enabled = !busy,
                    role = Role.Checkbox, onValueChange = changePrivacy,
                ),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FluentCheckMark(privateList, !busy, interaction)
            Text("设为私密歌单", color = if (busy) c.textDisabled else c.textPrimary, fontSize = 14.sp, lineHeight = 20.sp)
        }
        error?.let {
            Text(
                it, color = c.error, fontSize = 12.sp, lineHeight = 16.sp,
                // The labelled field above owns this error and its announcement.
                modifier = Modifier.padding(top = 8.dp).semantics { invisibleToUser() },
            )
        }
    }
}

@Composable
internal fun DialogTextBox(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = label,
    keyboardType: KeyboardType = KeyboardType.Text,
    enabled: Boolean = true,
    error: String? = null,
) {
    val c = LocalCirrusColors.current
    var focused by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { TextInputState.focused = false } }
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth()
            .onFocusChanged { focused = it.isFocused; TextInputState.focused = focused }
            .semantics {
                contentDescription = label
                error?.let { message ->
                    error(message)
                    liveRegion = LiveRegionMode.Polite
                }
            },
        enabled = enabled,
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, keyboardType = keyboardType),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        cursorBrush = SolidColor(c.accent),
        textStyle = androidx.compose.material3.LocalTextStyle.current.copy(
            color = c.textPrimary, fontSize = 14.sp, lineHeight = 20.sp,
        ),
        decorationBox = { input ->
            Box(
                Modifier.fillMaxWidth().heightIn(min = 32.dp).clip(ControlShape)
                    .background(if (c.isDark && focused && !c.highContrast) Color(0xFF1F1F1F) else c.controlFill)
                    .border(1.dp, c.controlStroke, ControlShape)
                    .drawWithContent {
                        drawContent()
                        val h = if (focused || error != null) 2.dp.toPx() else 1.dp.toPx()
                        val line = when {
                            error != null -> c.error
                            focused -> c.accent
                            else -> c.strokeStrong
                        }
                        drawRect(line, Offset(0f, size.height - h), Size(size.width, h))
                    }
                    .padding(horizontal = 11.dp, vertical = 6.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) Text(
                    placeholder, Modifier.clearAndSetSemantics { }, color = c.textSecondary,
                    fontSize = 14.sp, lineHeight = 20.sp,
                )
                input()
            }
        },
    )
}
