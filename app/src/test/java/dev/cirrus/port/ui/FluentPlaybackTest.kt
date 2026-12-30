package dev.cirrus.port.ui

import android.view.KeyEvent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import dev.cirrus.port.player.bandLevel
import dev.cirrus.port.player.volumeAfterMute
import org.junit.Assert.*
import org.junit.Test

class FluentPlaybackTest {
    @Test fun whitePlaybackLabelsRetainContrastWhenTheCoverChanges() {
        val stops = listOf(Color.Black, Color.White, Color.Yellow, Color.Cyan, Color(0xffe5e5e5))
        for (tone in stops) {
            val floor = playerScrimFloor(listOf(Color.Black, tone))
            val backdrop = Color.Black.copy(alpha = floor).compositeOver(tone)
            val copy = Color.White.copy(alpha = .8f).compositeOver(backdrop)
            val contrast = (copy.luminance() + .05f) / (backdrop.luminance() + .05f)
            assertTrue("contrast of $tone = $contrast", contrast >= 4.5f)
        }
        assertTrue(playerScrimFloor(listOf(Color.Black)) < .21f)
    }

    @Test fun keyboardSeekingAndFormattingUseTheFullMediaDuration() {
        fun adjust(key: Int, at: Float) = adjustedRangeValue(key, at, 0f..70_000f, 5000f, 30_000f)
        assertEquals(0f, adjust(KeyEvent.KEYCODE_DPAD_LEFT, 2000f)!!, 0f)
        assertEquals(70_000f, adjust(KeyEvent.KEYCODE_PAGE_UP, 67_000f)!!, 0f)
        assertEquals(6000f, adjust(KeyEvent.KEYCODE_PAGE_DOWN, 36_000f)!!, 0f)
        assertEquals(0f, adjust(KeyEvent.KEYCODE_MOVE_HOME, 67_000f)!!, 0f)
        assertEquals(70_000f, adjust(KeyEvent.KEYCODE_MOVE_END, 4000f)!!, 0f)
        assertNull(adjust(KeyEvent.KEYCODE_ESCAPE, 2000f))
        assertEquals("1:01:04", mediaTime(3_664_999L))
        assertEquals("0:00", mediaTime(-1L))
    }

    @Test fun audioPanelAlignsTheMuteButtonAndStaysInsideTheWindow() {
        val provider = AudioPanelPosition(8, IntOffset(32,30), 24, 18)
        val window = IntSize(800,560)
        val popup = IntSize(396,298)
        fun position(rect: IntRect) = provider.calculatePosition(rect, window, LayoutDirection.Ltr, popup)
        val anchor = IntRect(620,402,660,442)
        val at = position(anchor)
        assertEquals(anchor.center.x, at.x + popup.width - 32)
        assertEquals(anchor.center.y, at.y + popup.height - 30)
        assertEquals(IntOffset(8,32),position(IntRect(0,0,30,30)))
        assertEquals(IntOffset(396,236),position(IntRect(760,520,800,560)))
    }

    @Test fun tooltipAvoidsTheTriggerUnlessTheScreenForcesClamping() {
        val window = IntSize(330,440)
        val popup = IntSize(110,28)
        fun pos(rect: IntRect) = HintPosition(rect,6).calculatePosition(rect,window,LayoutDirection.Ltr,popup)
        assertEquals(IntOffset(6,46),pos(IntRect(4,0,44,40)))
        assertEquals(IntOffset(214,366),pos(IntRect(290,400,330,440)))
        assertEquals(IntOffset(110,136),pos(IntRect(145,170,185,210)))
    }

    @Test fun muteRestoresOnlyAppGainAndBandsUseHalfDecibelSteps() {
        assertEquals(0, volumeAfterMute(72,20))
        assertEquals(72, volumeAfterMute(0,72))
        assertEquals(50, volumeAfterMute(0,0))
        assertEquals(250, bandLevel(231f,-1200,1200))
        assertEquals(-1200, bandLevel(-4800f,-1200,1200))
        assertEquals(900, bandLevel(2000f,-900,900))
        assertEquals("+1.5",gainLabel(150))
        assertEquals("3.6k",frequencyLabel(3600))
        assertEquals("100",frequencyLabel(100))
    }
}
