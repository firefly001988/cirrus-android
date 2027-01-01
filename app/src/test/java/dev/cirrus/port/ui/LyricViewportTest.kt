package dev.cirrus.port.ui

import dev.cirrus.port.data.LyricFragment
import dev.cirrus.port.data.LyricLine
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class LyricViewportTest {
    @Test fun lyricFramesSleepOutsideWordTimingsButWakeForOverlapsAndSeeks() {
        val clock = LyricClock(listOf(
            LyricLine(100, "One", durationMs = 2000),
            LyricLine(600, "Two", durationMs = 1200, fragments = listOf(LyricFragment(800, 600, "Two"))),
            LyricLine(3400, "Three"),
        ))
        assertEquals(100, clock.nextUpdate(0, words = true))
        assertEquals(600, clock.nextUpdate(100, words = true))
        assertEquals(800, clock.nextUpdate(600, words = true))
        assertEquals(800, clock.nextUpdate(800, words = true))
        assertEquals(1399, clock.nextUpdate(1399, words = true))
        assertEquals(1800, clock.nextUpdate(1400, words = true))
        assertEquals(2100, clock.nextUpdate(1800, words = true))
        assertEquals(3400, clock.nextUpdate(2100, words = true))
        assertEquals(Long.MAX_VALUE, clock.nextUpdate(3400, words = true))
        assertEquals(900, clock.nextUpdate(900, words = true))
        assertEquals(1800, clock.nextUpdate(900, words = false))
    }

    @Test fun multipleVoicesMayStartTogetherOrResumeIndependently() {
        val lines = listOf(
            LyricLine(100, "A", durationMs = 900),
            LyricLine(100, "B", durationMs = 400),
            LyricLine(330, "C", durationMs = 340),
            LyricLine(1200, "D"),
        )
        val clock = LyricClock(lines)
        fun at(t: Long) = lyricFocusAt(lines, t, floatArrayOf(0f,60f,120f,180f), IntArray(4){40},150,220f,clock)
        assertEquals(-1, at(99).active)
        assertEquals(0, at(100).anchor)
        assertTrue(at(100).contains(1))
        assertEquals(listOf(1,2), at(330).simultaneous)
        assertEquals(listOf(2), at(500).simultaneous)
        assertFalse(at(500).contains(1))
        assertTrue(at(670).simultaneous.isEmpty())
        assertEquals(-1, at(1000).active)
        assertEquals(3, at(1000).anchor)
        assertEquals(3, at(12345).active)
        assertEquals(0, at(330).active)
    }

    @Test fun untimedTextHasNoSeekTargetAndStartsAtTop() {
        val rows = List(500) { LyricLine(-1, it.toString()) }
        val clock = LyricClock(rows)
        assertFalse(clock.timed)
        assertEquals(Long.MAX_VALUE, clock.nextUpdate(300_000L, words = true))
        assertEquals(-1, clock.match(300_000L).first)
        val focus = lyricFocusAt(rows, 300_000L, FloatArray(500) { 100f * it }, IntArray(500){70}, 400, 50_000f)
        assertEquals(0, focus.anchor)
    }

    @Test fun visibleRangeAndMotionDurationAreBoundedByScreenSize() {
        val viewport = LyricViewport(FloatArray(10000) { 100f * it }, 360, 999_640f, 0f)
        assertTrue(viewport.visibleRows().count() <= 9)
        viewport.moveTo(177f, anchor = 3)
        val glide = viewport.glide!!
        assertEquals(1180, glide.length)
        viewport.advance(glide, 50f)
        assertTrue(viewport.y(3) < 300f)
        assertEquals(400f, viewport.y(4), 0.001f)
        viewport.advance(glide, 900f)
        assertEquals(3, viewport.rowAt(viewport.y(3) + 12f))
        viewport.advance(glide, glide.length.toFloat())
        assertNull(viewport.glide)
        viewport.moveTo(600_400f, anchor = 6005)
        val seek = viewport.glide!!
        assertEquals(1000, seek.length)
        viewport.advance(seek, 350f)
        assertTrue(viewport.visibleRows().count() <= 9)
        viewport.advance(seek, 1000f)
        assertEquals(6004, viewport.rowAt(1f))
        assertTrue(6007 in viewport.visibleRows())
    }

    @Test fun wrappedRowsAreMeasuredOnceNearTheViewportAndRebaseTheTopLine() {
        var calls = 0
        val layout = LyricLayout(360, 24f, IntArray(10000) { 48 }, 4480) { i ->
            calls++
            if (i % 3 == 0) 96 else 48
        }
        assertTrue("Only a screen on either side should be measured", calls <= 21)
        val initial = layout.page
        val viewport = LyricViewport(initial.tops, 360, initial.limit, initial.tops[4478])
        val prior = viewport.y(4480)
        layout.ensure(4450..4486, viewport)
        assertEquals(prior, viewport.y(4480), .1f)
        val measured = calls
        layout.ensure(4450..4486, viewport)
        assertEquals(measured, calls)
        val page = layout.page
        viewport.moveTo(page.tops[4512], 4512)
        viewport.advance(viewport.glide!!, 168f)
        val reading = viewport.rowAt(20f)
        val old = viewport.y(reading)
        layout.ensure(4444..4452, viewport)
        assertEquals(old, viewport.y(reading), .1f)
        viewport.advance(viewport.glide!!, 1000f)
        assertEquals(0f, viewport.y(4512), .1f)
        assertTrue(calls < 60)
    }

    @Test fun reversalsAndDragsContinueFromVisibleLineWithoutOverlap() {
        val tops = FloatArray(64) { it * 102f }
        val viewport = LyricViewport(tops, 440, tops.last()-440f, 1800f)
        val random = Random(27)
        repeat(180) {
            val positions = tops.indices.map(viewport::y)
            val to = viewport.target + random.nextInt(-370, 371)
            viewport.moveTo(to, (to / 102f).toInt().coerceIn(tops.indices))
            for (i in tops.indices) assertEquals(positions[i], viewport.y(i), .001f)
            viewport.glide?.let { plan ->
                viewport.advance(plan, random.nextInt(15, 820).toFloat())
                for (i in 1..tops.lastIndex) assertTrue(viewport.y(i) - viewport.y(i-1) >= 101.95f)
                if (it % 5 == 0) {
                    val row = viewport.rowAt(142f)
                    val y = viewport.y(row)
                    viewport.stopAt(142f)
                    viewport.advance(plan, 1000f)
                    assertEquals(y, viewport.y(row), .001f)
                    assertNull(viewport.glide)
                }
            }
        }
        viewport.moveTo(viewport.limit)
        assertEquals(200, viewport.glide!!.length)
        viewport.moveTo(-10f, animate = false)
        assertNull(viewport.glide)
        assertEquals(0f, viewport.target, .001f)
    }
}
