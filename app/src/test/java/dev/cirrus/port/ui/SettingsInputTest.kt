package dev.cirrus.port.ui

import androidx.compose.ui.unit.dp
import dev.cirrus.port.KeyboardShortcuts.Binding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsInputTest {
    @Test fun dialogIgnoresDoubleSubmitAndNeverReplaysACompletedAction() {
        val dialog = ContentDialogState()
        val events = mutableListOf<String>()
        assertTrue(dialog.startSubmission())
        dialog.finish { events += "cancel" }
        assertFalse(dialog.startSubmission())
        dialog.endSubmission()
        assertTrue(dialog.acceptingInput)
        assertTrue(dialog.startSubmission())
        dialog.endSubmission { events += "created" }
        assertFalse(dialog.acceptingInput)
        dialog.finish { events += "cancel" }
        dialog.dispatchClose()
        dialog.dispatchClose()
        assertEquals(listOf("created"), events)
    }

    @Test fun settingsAndAudioIconsParseAtTheirNativeSize() {
        val icons = with(SettingsIcons) {
            listOf(DeviceEq, SpeakerBox, Keyboard, PaintBrush, MusicNote2, ArrowSwap, Airplane)
        }
        icons.forEach {
            assertEquals(20.dp, it.defaultWidth)
            assertEquals(20.dp, it.defaultHeight)
            assertEquals(1, it.root.size)
        }
    }

    @Test fun dialogAvoidsTruncatingLargeLabelsBeforeStackingCommands() {
        assertEquals(DialogActionLayout(156.dp, true, false), dialogActionLayout(320.dp, 70.dp, 28.dp, true))
        assertEquals(DialogActionLayout(124.dp, false, false), dialogActionLayout(256.dp, 90.dp, 36.dp, true))
        assertEquals(DialogActionLayout(162.dp, false, false), dialogActionLayout(256.dp, 140.dp, 56.dp, true))
        assertEquals(DialogActionLayout(224.dp, true, true), dialogActionLayout(224.dp, 140.dp, 56.dp, true))
    }

    @Test fun durationThumbStaysInBoundsAndMirrorsForRtl() {
        assertEquals(0f, sliderFraction(-10f, 200f, 9f, false), .001f)
        assertEquals(1f, sliderFraction(191f, 200f, 9f, false), .001f)
        assertEquals(.5f, sliderFraction(100f, 200f, 9f, false), .001f)
        assertEquals(1f, sliderFraction(9f, 200f, 9f, true), .001f)
        assertEquals(0f, sliderFraction(190f, 120f, 9f, true), .001f)
        assertEquals(.5f, sliderFraction(5f, 12f, 9f, true), .001f)
    }

    @Test fun shortcutConflictChecksModifiersAndDoesNotTreatMissingKeysAsChords() {
        val original = Binding("play", 29, ctrl = true)
        val others = listOf(
            Binding("empty1"), Binding("empty2"), original,
            original.copy(actionKey = "next", shift = true),
            original.copy(actionKey = "previous", ctrl = false),
            original.copy(actionKey = "quieter", alt = true),
        )
        assertEquals(emptyMap<String, String>(), shortcutConflicts(others))
        assertEquals(
            mapOf("play" to "a", "a" to "play", "b" to "play"),
            shortcutConflicts(others + original.copy(actionKey = "a") + original.copy(actionKey = "b")),
        )
    }

    @Test fun comboPrefixMatchesCaseInsensitivelyAndExpires() {
        val names = listOf("Apple", "Aqua", "Atlas", "Beta")
        val search = ComboPrefix()
        assertEquals(0, search.find(names, 3, 'a', 10))
        assertEquals(1, search.find(names, 0, 'Q', 100))
        assertEquals(3, search.find(names, 1, 'b', 1200))
        assertNull(search.find(names, 3, '\u0000', 1250))
        assertNull(search.find(names, 3, 'z', 1310))
    }

    @Test fun singleCharacterCyclesToNextMatchAndWraps() {
        val names = listOf("First", "Second", "Fourth")
        val search = ComboPrefix()
        assertEquals(2, search.find(names, 0, 'f', 10))
        assertEquals(0, search.find(names, 2, 'f', 150))
    }
}
