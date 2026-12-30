package dev.cirrus.port.ui

import android.view.KeyEvent as AndroidKey
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.KeyboardShortcuts
import dev.cirrus.port.KeyboardShortcuts.Binding

/** The dispatcher uses the first matching chord. Mark both commands when
 * one would shadow the other, including a third command sharing that chord. */
internal fun shortcutConflicts(bindings: List<Binding>): Map<String, String> {
    val assigned = mutableMapOf<Binding, String>()
    val conflicts = mutableMapOf<String, String>()
    for (binding in bindings) {
        if (!binding.isValid) continue
        val chord = binding.copy(actionKey = "")
        val first = assigned.putIfAbsent(chord, binding.actionKey) ?: continue
        conflicts.putIfAbsent(first, binding.actionKey)
        conflicts[binding.actionKey] = first
    }
    return conflicts
}

/** Match the 400 dp editor in KeyboardShortcutsCustomizationDialogContent.xaml.
 * The command row stays outside the content scroller at every window height. */
@Composable
internal fun KeyboardShortcutsDialog(vm: CirrusViewModel, onDismiss: () -> Unit) {
    val colors = LocalCirrusColors.current
    var drafts by remember { mutableStateOf(KeyboardShortcuts.current()) }
    var recording by remember { mutableStateOf<String?>(null) }
    var restore by remember { mutableStateOf<Binding?>(null) }
    var modifiers by remember { mutableStateOf(emptySet<Int>()) }
    var invalid by remember { mutableStateOf<String?>(null) }
    val conflicts = remember(drafts) { shortcutConflicts(drafts) }
    val valid = conflicts.isEmpty() && drafts.all { it.isValid }

    DisposableEffect(Unit) {
        KeyboardShortcuts.capturing = true
        onDispose { KeyboardShortcuts.capturing = false }
    }

    fun stop() {
        recording = null
        modifiers = emptySet()
        invalid = null
    }

    fun update(binding: Binding) {
        drafts = drafts.map { if (it.actionKey == binding.actionKey) binding else it }
    }

    fun begin(binding: Binding) {
        if (recording != binding.actionKey) restore = binding
        recording = binding.actionKey
        modifiers = emptySet()
        invalid = null
    }

    fun capture(event: KeyEvent): Boolean {
        val action = recording ?: return false
        val native = event.nativeKeyEvent
        val code = native.keyCode
        val down = event.type == KeyEventType.KeyDown
        if (down && native.repeatCount != 0) return true
        when {
            code == AndroidKey.KEYCODE_TAB -> {
                if (down) stop()
                return false
            }
            code == AndroidKey.KEYCODE_ESCAPE -> if (!down) {
                restore?.let { update(it) }
                stop()
            }
            code == AndroidKey.KEYCODE_ENTER || code == AndroidKey.KEYCODE_NUMPAD_ENTER -> if (!down) stop()
            code == AndroidKey.KEYCODE_BACK -> return false
            KeyboardShortcuts.isModifierKey(code) -> {
                modifiers = if (down) modifiers + code else modifiers - code
            }
            down && KeyboardShortcuts.isDominantKey(code) -> {
                update(Binding(
                    actionKey = action, keyCode = code,
                    ctrl = native.isCtrlPressed || modifiers.any(KeyboardShortcuts::isCtrl),
                    alt = native.isAltPressed || modifiers.any(KeyboardShortcuts::isAlt),
                    shift = native.isShiftPressed || modifiers.any(KeyboardShortcuts::isShift),
                ))
                invalid = null
                modifiers = emptySet()
            }
            down && (code == AndroidKey.KEYCODE_DEL || code == AndroidKey.KEYCODE_FORWARD_DEL) -> {
                update(Binding(action))
                modifiers = emptySet()
                invalid = null
            }
            down -> invalid = action
        }
        return true
    }

    CirrusContentDialog(
        title = "键盘快捷键", width = 448.dp, onDismiss = onDismiss,
        actions = { dialog ->
            DialogActions(
                primaryText = "保存", primaryEnabled = valid && invalid == null,
                onPrimary = {
                    val confirmed = drafts
                    dialog.finish {
                        KeyboardShortcuts.save(vm.prefs, confirmed)
                        onDismiss()
                    }
                },
                onClose = { dialog.finish(onDismiss) },
            )
        },
    ) {
        val reset: @Composable () -> Unit = {
            FluentButton(
                "恢复默认", {
                    drafts = KeyboardShortcuts.defaults()
                    stop()
                }, compact = true, minHeight = 32.dp, fontSize = 14.sp,
            )
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth < with(LocalDensity.current) { 252.sp.toDp() }) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DialogTitle("键盘快捷键")
                    reset()
                }
            } else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    DialogTitle("键盘快捷键", Modifier.weight(1f))
                    reset()
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        drafts.forEach { binding ->
            val action = binding.actionKey
            val active = recording == action
            val label = KeyboardShortcuts.actionLabel(action)
            val preview = if (active && modifiers.isNotEmpty()) {
                Binding(
                    action, ctrl = modifiers.any(KeyboardShortcuts::isCtrl),
                    alt = modifiers.any(KeyboardShortcuts::isAlt), shift = modifiers.any(KeyboardShortcuts::isShift),
                )
            } else binding
            Text(label, color = colors.textPrimary, fontSize = 14.sp, lineHeight = 20.sp)
            Spacer(Modifier.height(4.dp))
            RecordBox(
                label, preview, active, warning = invalid == action,
                conflict = conflicts[action]?.let(KeyboardShortcuts::actionLabel),
                onActivate = { begin(binding) },
                onClear = { begin(binding); update(Binding(action)) },
                onBlur = { if (recording == action) stop() },
                onKey = ::capture,
            )
            Spacer(Modifier.height(10.dp))
        }
        Text(
            "选择一项后按下字母、数字、方向键或空格键，可搭配 Shift、Ctrl、Alt。按 Esc 可撤销本次录入。",
            color = colors.textSecondary, fontSize = 12.sp, lineHeight = 16.sp,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecordBox(
    label: String,
    binding: Binding,
    active: Boolean,
    warning: Boolean,
    conflict: String?,
    onActivate: () -> Unit,
    onClear: () -> Unit,
    onBlur: () -> Unit,
    onKey: (KeyEvent) -> Boolean,
) {
    val c = LocalCirrusColors.current
    val input = remember { MutableInteractionSource() }
    val focus = remember { FocusRequester() }
    val keys = buildList {
        if (binding.ctrl) add("Ctrl")
        if (binding.alt) add("Alt")
        if (binding.shift) add("Shift")
        KeyboardShortcuts.keyLabel(binding.keyCode)?.let { add(it) }
    }
    val notice = when {
        warning -> "此按键不受支持"
        keys.isEmpty() -> "请设置主键"
        conflict != null && binding.isValid -> "${keys.joinToString(" + ")} 与“$conflict”重复"
        else -> null
    }
    LaunchedEffect(active) {
        if (active) focus.requestFocus()
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 40.dp)
            .clip(ControlShape).background(c.cardFill)
            .border(1.dp, if (active) c.accent else c.cardStroke, ControlShape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).heightIn(min = 40.dp)
                .focusRequester(focus).focusProperties { canFocus = true }
                .onFocusChanged { if (active && !it.hasFocus) onBlur() }
                .onPreviewKeyEvent { active && onKey(it) }
                .fluentSubtleFill(input).fluentFocusRing(input)
                .fluentSpaceKey(input, enabled = !active, onClick = onActivate)
                .clickable(input, indication = null, role = Role.Button, onClick = onActivate)
                .semantics {
                    contentDescription = "录制$label"
                    if (active) liveRegion = LiveRegionMode.Polite
                    if (notice != null) {
                        error(notice)
                    } else {
                        val chord = keys.joinToString(" + ")
                        stateDescription = if (active) "正在录制，$chord" else chord
                    }
                }
                .padding(start = 8.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FlowRow(
                // The recorder exposes one chord or one error to TalkBack.
                modifier = Modifier.weight(1f).clearAndSetSemantics { },
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                // The desktop WarningText shares the key column: clearing an
                // entry must not resize and recenter the entire dialog.
                if (notice != null) {
                    Text(
                        notice,
                        color = c.error, fontSize = 12.sp, lineHeight = 16.sp,
                    )
                } else for (key in keys) {
                    Box(
                        Modifier.heightIn(min = 30.dp).clip(ControlShape).background(c.controlFill)
                            .border(1.dp, c.controlStroke, ControlShape).padding(horizontal = 8.dp, vertical = 3.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(key, color = c.textPrimary, fontSize = 14.sp, lineHeight = 20.sp)
                    }
                }
            }
            if (notice == null) {
                Box(Modifier.width(40.dp), contentAlignment = Alignment.Center) {
                    val tone = if (binding.isValid) c.success else c.error
                    Box(Modifier.size(24.dp).background(tone, CircleShape), contentAlignment = Alignment.Center) {
                        CirrusIcon(
                            if (binding.isValid) Glyphs.Checkmark else Glyphs.Dismiss,
                            tint = c.onAccent, size = 16.dp,
                        )
                    }
                }
            }
        }
        Box(Modifier.width(40.dp), contentAlignment = Alignment.Center) {
            FluentIconButton(
                Glyphs.Dismiss, onClear, Modifier.focusProperties { canFocus = keys.isNotEmpty() },
                buttonSize = 32.dp, glyphSize = 16.dp,
                description = "清除$label", enabled = keys.isNotEmpty(), chrome = true,
            )
        }
    }
}
