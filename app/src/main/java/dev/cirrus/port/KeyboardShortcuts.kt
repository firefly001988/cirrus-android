package dev.cirrus.port

import android.content.SharedPreferences
import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/**
 * Port of `Utilities/KeyboardActionHandler.cs` + `Utilities/Primitives/KeyboardShortcut.cs`.
 *
 * Hardware keyboard shortcuts for tablets/Chromebooks:
 * - Space: play/pause
 * - Ctrl+Left: previous, Ctrl+Right: next
 * - Ctrl+Up / Ctrl+Down: volume +/- 10 %
 *
 * Bindings are persisted as JSON in `cirrus_session` prefs (the Android equivalent of the
 * desktop `KeyboardShortcuts.json`), and can be edited from the settings dialog.
 */
object KeyboardShortcuts {
    const val ACTION_PLAY_PAUSE = "PlayPause"
    const val ACTION_PREVIOUS = "Previous"
    const val ACTION_NEXT = "Next"
    const val ACTION_VOLUME_UP = "IncreaseVolume"
    const val ACTION_VOLUME_DOWN = "DecreaseVolume"

    /** Order of the default shortcut set in `KeyboardActionHandler.DefaultShortcuts`. */
    val actionOrder = listOf(
        ACTION_PLAY_PAUSE,
        ACTION_PREVIOUS,
        ACTION_NEXT,
        ACTION_VOLUME_UP,
        ACTION_VOLUME_DOWN,
    )

    /** Localized names from `Strings/zh-Hans/Resources.resw` `KeyboardShortcuts/<action>/Name`. */
    fun actionLabel(actionKey: String): String = when (actionKey) {
        ACTION_PLAY_PAUSE -> "播放 / 暂停"
        ACTION_PREVIOUS -> "上一曲"
        ACTION_NEXT -> "下一曲"
        ACTION_VOLUME_UP -> "增大音量"
        ACTION_VOLUME_DOWN -> "减小音量"
        else -> actionKey
    }

    data class Binding(
        val actionKey: String,
        val keyCode: Int = KeyEvent.KEYCODE_UNKNOWN,
        val ctrl: Boolean = false,
        val alt: Boolean = false,
        val shift: Boolean = false,
    ) {
        /** Mirrors `KeyboardShortcut.AreKeysValid`: a dominant key must be present. */
        val isValid: Boolean get() = keyCode != KeyEvent.KEYCODE_UNKNOWN
    }

    private const val PREFS_KEY = "keyboard_shortcuts"

    private val defaults: List<Binding> = listOf(
        Binding(ACTION_PLAY_PAUSE, KeyEvent.KEYCODE_SPACE),
        Binding(ACTION_PREVIOUS, KeyEvent.KEYCODE_DPAD_LEFT, ctrl = true),
        Binding(ACTION_NEXT, KeyEvent.KEYCODE_DPAD_RIGHT, ctrl = true),
        Binding(ACTION_VOLUME_UP, KeyEvent.KEYCODE_DPAD_UP, ctrl = true),
        Binding(ACTION_VOLUME_DOWN, KeyEvent.KEYCODE_DPAD_DOWN, ctrl = true),
    )

    /** True while the settings recording dialog owns the keyboard. */
    @Volatile
    var capturing: Boolean = false

    // Hints on already-mounted controls update immediately when a shortcut is edited.
    private var bindings by mutableStateOf(defaults)

    fun defaults(): List<Binding> = defaults

    fun current(): List<Binding> = bindings

    internal fun hint(description: String, action: String): String {
        val binding = bindings.firstOrNull { it.actionKey == action } ?: return description
        val key = keyLabel(binding.keyCode) ?: return description
        val chord = buildList {
            if (binding.ctrl) add("Ctrl")
            if (binding.alt) add("Alt")
            if (binding.shift) add("Shift")
            add(key)
        }.joinToString("+")
        return "$description ($chord)"
    }

    fun load(prefs: SharedPreferences) {
        val raw = prefs.getString(PREFS_KEY, null) ?: run {
            bindings = defaults
            return
        }
        bindings = runCatching { parse(raw) }.getOrElse { defaults }
    }

    fun save(prefs: SharedPreferences, list: List<Binding>) {
        bindings = actionOrder.map { action ->
            list.firstOrNull { it.actionKey == action } ?: defaults.first { it.actionKey == action }
        }
        prefs.edit().putString(PREFS_KEY, serialize(bindings)).apply()
    }

    private fun parse(raw: String): List<Binding> {
        val array = JSONArray(raw)
        val stored = mutableMapOf<String, Binding>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val action = obj.optString("actionKey")
            if (action !in actionOrder) continue
            stored[action] = Binding(
                actionKey = action,
                keyCode = obj.optInt("keyCode", KeyEvent.KEYCODE_UNKNOWN),
                ctrl = obj.optBoolean("ctrl", false),
                alt = obj.optBoolean("alt", false),
                shift = obj.optBoolean("shift", false),
            )
        }
        return actionOrder.map { action ->
            stored[action]?.takeIf { it.isValid } ?: defaults.first { it.actionKey == action }
        }
    }

    private fun serialize(list: List<Binding>): String {
        val array = JSONArray()
        list.forEach { binding ->
            array.put(
                JSONObject()
                    .put("actionKey", binding.actionKey)
                    .put("keyCode", binding.keyCode)
                    .put("ctrl", binding.ctrl)
                    .put("alt", binding.alt)
                    .put("shift", binding.shift)
            )
        }
        return array.toString()
    }

    /** Returns true when the event was consumed by a shortcut. */
    fun handleKeyEvent(event: KeyEvent, dispatch: (String) -> Boolean): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount > 0) return false
        val ctrl = event.isCtrlPressed
        val alt = event.isAltPressed
        val shift = event.isShiftPressed
        val match = bindings.firstOrNull {
            it.isValid &&
                it.keyCode == event.keyCode &&
                it.ctrl == ctrl &&
                it.alt == alt &&
                it.shift == shift
        } ?: return false
        return dispatch(match.actionKey)
    }

    fun isModifierKey(keyCode: Int): Boolean = keyCode == KeyEvent.KEYCODE_CTRL_LEFT ||
        keyCode == KeyEvent.KEYCODE_CTRL_RIGHT ||
        keyCode == KeyEvent.KEYCODE_SHIFT_LEFT ||
        keyCode == KeyEvent.KEYCODE_SHIFT_RIGHT ||
        keyCode == KeyEvent.KEYCODE_ALT_LEFT ||
        keyCode == KeyEvent.KEYCODE_ALT_RIGHT

    fun isDominantKey(keyCode: Int): Boolean = keyLabel(keyCode) != null

    /**
     * `LabeledVirtualKey.DominantKeyLabels`: letters, digits, arrow keys and space.
     * Returns null for keys that cannot be a dominant key.
     */
    fun keyLabel(keyCode: Int): String? = when (keyCode) {
        in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z ->
            ('A' + (keyCode - KeyEvent.KEYCODE_A)).toString()
        in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 ->
            ('0' + (keyCode - KeyEvent.KEYCODE_0)).toString()
        KeyEvent.KEYCODE_DPAD_LEFT -> "Left"
        KeyEvent.KEYCODE_DPAD_RIGHT -> "Right"
        KeyEvent.KEYCODE_DPAD_UP -> "Up"
        KeyEvent.KEYCODE_DPAD_DOWN -> "Down"
        KeyEvent.KEYCODE_SPACE -> "Space"
        else -> null
    }

    /** `LabeledVirtualKey.MapModifier`: normalize left/right modifier keys. */
    fun isCtrl(keyCode: Int): Boolean = keyCode == KeyEvent.KEYCODE_CTRL_LEFT || keyCode == KeyEvent.KEYCODE_CTRL_RIGHT
    fun isShift(keyCode: Int): Boolean = keyCode == KeyEvent.KEYCODE_SHIFT_LEFT || keyCode == KeyEvent.KEYCODE_SHIFT_RIGHT
    fun isAlt(keyCode: Int): Boolean = keyCode == KeyEvent.KEYCODE_ALT_LEFT || keyCode == KeyEvent.KEYCODE_ALT_RIGHT
}

/** Tracks whether an editable text field currently owns the keyboard. */
object TextInputState {
    @Volatile
    var focused: Boolean = false
}
