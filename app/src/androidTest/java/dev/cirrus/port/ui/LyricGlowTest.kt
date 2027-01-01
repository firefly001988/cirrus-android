package dev.cirrus.port.ui

import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import dev.cirrus.port.MainActivity
import dev.cirrus.port.captureDeviceFrame
import dev.cirrus.port.data.*
import kotlin.math.abs
import kotlin.math.roundToInt
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class LyricGlowTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun negativeBearingInkDoesNotRiseOrLightBeforeTheNextWord() {
        val text = "A j"
        val fragments = listOf(LyricFragment(0, 700, "A "), LyricFragment(1400, 600, "j"))
        var time by mutableLongStateOf(-1)
        lateinit var layout: TextLayoutResult
        ui.runOnIdle {
            ui.activity.setContent {
                val measure = rememberTextMeasurer()
                val px = with(LocalDensity.current) { 66.dp.toPx() }
                val font = with(LocalDensity.current) { 66.dp.toSp() }
                val measured = remember(measure) {
                    measure.measure(text, TextStyle(
                        color = Color.White, fontSize = font, fontWeight = FontWeight.Bold,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Serif,
                        fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                    ))
                }
                SideEffect { layout = measured }
                Column(Modifier.fillMaxSize().background(Color.Black), verticalArrangement = Arrangement.Center) {
                    for (style in listOf(LyricStyle.Character, LyricStyle.Word)) {
                        val motion = remember(measured, style) { LyricLineMotion(measured, fragments, px, style) }
                        Box(Modifier.size(220.dp, 116.dp).testTag(style.name).drawBehind {
                            translate(16.dp.toPx(), 12.dp.toPx()) { motion.drawLetters(this, time, true, .4f, 1f) }
                        })
                    }
                }
            }
        }
        ui.waitForIdle()
        val start = with(ui.density) { 16.dp.toPx() } + layout.getBoundingBox(1).center.x
        for (style in listOf(LyricStyle.Character, LyricStyle.Word)) {
            fun pixels(at: Long): PixelMap {
                ui.runOnIdle { time = at }
                ui.waitForIdle()
                return ui.onNodeWithTag(style.name).captureToImage().toPixelMap()
            }
            val rest = pixels(-1)
            val waiting = pixels(1300)
            val sung = pixels(1999)
            var bright = 0
            var early = 0
            for (x in start.roundToInt() until rest.width) for (y in 0 until rest.height) {
                if (abs(waiting[x, y].red - rest[x, y].red) > .10f) early++
                if (sung[x, y].red > .85f) bright++
            }
            assertEquals("Premature ink in $style", 0, early)
            assertTrue("The next glyph never lit", bright > 10)
        }
    }

    @Test fun highlightCannotCrossATimedGapInsideAWord() {
        val fragments = listOf(LyricFragment(0, 550, "m"), LyricFragment(1450, 900, "j"))
        lateinit var layout: TextLayoutResult
        var time by mutableLongStateOf(995)
        ui.runOnIdle {
            ui.activity.setContent {
                val measure = rememberTextMeasurer()
                val font = with(LocalDensity.current) { 58.dp.toSp() }
                val measured = remember(measure) {
                    measure.measure("mj", TextStyle(
                        color = Color.White, fontSize = font, fontWeight = FontWeight.Bold,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Serif,
                        fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                    ))
                }
                SideEffect { layout = measured }
                val motion = remember(measured) { LyricLineMotion(measured, fragments, 58f, LyricStyle.Word) }
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(200.dp, 104.dp).background(Color.Black).testTag("timed").drawBehind {
                        translate(top = 12.dp.toPx()) { motion.drawLetters(this, time, true, .35f, 1f) }
                    })
                }
            }
        }
        ui.waitForIdle()
        fun bright(): Int {
            val ink = ui.onNodeWithTag("timed").captureToImage().toPixelMap()
            var count = 0
            val start = layout.getBoundingBox(1).left.roundToInt()
            val baseline = layout.firstBaseline + with(ui.density) { 12.dp.toPx() } - 58f * .115f
            for (x in 0 until ink.width) {
                for (y in 0 until ink.height) {
                    if ((x > start || y > baseline + 2f) && ink[x, y].red > .45f) count++
                }
            }
            return count
        }
        assertEquals(0, bright())
        ui.runOnIdle { time = 2200 }
        assertTrue(bright() > 10)
        ui.runOnIdle { time = 600 }
        assertEquals(0, bright())
    }

    @Test fun englishLiftsOnCueWhilePreviousWordsKeepTheirAfterglow() {
        val fragments = listOf(
            LyricFragment(0, 500, "S"), LyricFragment(500, 500, "K"), LyricFragment(1000, 500, "Y "),
            LyricFragment(1500, 1100, "GO"),
        )
        var time by mutableLongStateOf(0)
        var illuminate by mutableStateOf(false)
        var style by mutableStateOf(LyricStyle.Word)
        lateinit var layout: TextLayoutResult
        val pad = with(ui.density) { 12.dp.toPx() }
        ui.runOnUiThread {
            ui.activity.setContent {
                CirrusTheme(darkTheme = true) {
                    val density = LocalDensity.current
                    val metrics = rememberTextMeasurer()
                    val font = with(density) { 40.dp.toSp() }
                    val width = with(density) { 215.dp.roundToPx() }
                    val measured = remember(metrics) {
                        metrics.measure(
                            "SKY GO", TextStyle(color = Color.White, fontSize = font, fontWeight = FontWeight.Bold),
                            constraints = Constraints(maxWidth = width),
                        )
                    }
                    val animator = remember(measured, style) {
                        LyricLineMotion(measured, fragments, with(density) { 40.dp.toPx() }, style)
                    }
                    SideEffect { layout = measured }
                    Box(Modifier.fillMaxSize().background(Color(0xff182239)), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(240.dp, 98.dp).testTag("word").drawBehind {
                            translate(left = pad, top = 24.dp.toPx()) {
                                if (illuminate) animator.drawLight(this, time, 1f)
                                animator.drawLetters(this, time, time < 2600, .60f, 1f)
                            }
                        })
                    }
                }
            }
        }
        ui.waitForIdle()
        fun shot(at: Long, glow: Boolean, tag: String): PixelMap {
            ui.runOnIdle { time = at; illuminate = glow }
            ui.waitForIdle()
            ui.captureDeviceFrame(tag, "glow")
            return ui.onNodeWithTag("word").captureToImage().toPixelMap()
        }
        fun top(image: PixelMap, index: Int): Int {
            val char = layout.getBoundingBox(index)
            val start = (pad + char.left).roundToInt() + 1
            val end = (pad + char.right).roundToInt() - 1
            return (0 until image.height).first { y -> (start..end).any { x -> image[x, y].red > .51f } }
        }
        val before = shot(0L, false, "word-start")
        val early = shot(245L, false, "word-early")
        val mid = shot(740L, false, "word-mask")
        val lit = shot(740L, true, "word-lit")
        val boundary = shot(1500L, false, "second-start")
        val trailing = shot(1500L, true, "second-start-lit")
        val rising = shot(1620L, false, "second-rising")
        val later = shot(2130L, false, "next-mask")
        val next = shot(2130L, true, "next-lit")
        val full = shot(2599L, false, "word-full")
        val done = shot(2750L, true, "word-done")
        for (i in 0..2) {
            assertTrue("letter $i not raised", top(before, i) - top(mid, i) >= pad * .22f)
            assertEquals("letter $i dropped", top(mid, i).toFloat(), top(done, i).toFloat(), 1.5f)
        }
        for (i in 4..5) {
            assertEquals("next word moved early", top(before, i), top(mid, i))
            assertEquals("next word jumped on cue", top(before, i), top(boundary, i))
            assertTrue(top(boundary, i) > top(rising, i) && top(rising, i) > top(later, i))
        }
        for (frame in listOf(boundary, rising, later)) {
            assertEquals("past word dropped", top(mid, 0), top(frame, 0))
        }

        // Isolate the halo around S. As GO rises, SKY should keep a dimmer
        // halo at its raised baseline rather than restart the sentence.
        fun trail(withLight: PixelMap, ink: PixelMap): Pair<Float, Float> {
            val end = (pad + layout.getBoundingBox(0).right).roundToInt()
            var total = 0f
            var moment = 0f
            for (y in 0 until withLight.height) for (x in 0 until end) {
                val v = (withLight[x, y].red - ink[x, y].red).coerceAtLeast(0f)
                total += v
                moment += y * v
            }
            assertTrue("previous word lost its light", total > 2f)
            return total to moment / total
        }
        val atBoundary = trail(trailing, boundary)
        val duringNext = trail(next, later)
        assertTrue(duringNext.first < atBoundary.first)
        assertEquals("previous glow dropped", atBoundary.second, duringNext.second, with(ui.density) { .75.dp.toPx() })
        val earlier = shot(740L, false, "word-revisited")
        assertEquals(top(before, 4), top(earlier, 4))
        assertEquals(top(mid, 0), top(earlier, 0))
        fun fraction(image: PixelMap, index: Int): Float {
            val char = layout.getBoundingBox(index)
            val left = (pad + char.left).roundToInt() + 1
            val right = (pad + char.right).roundToInt() - 1
            var area = 0
            var white = 0
            for (x in left..right) for (y in 0 until image.height) {
                if (full[x, y].red > .95f) area++
                if (image[x, y].red > .95f) white++
            }
            assertTrue(area > 0)
            return white.toFloat() / area
        }
        fun checkMidpoint(image: PixelMap) {
            assertEquals(1f, fraction(image, 0), .03f)
            assertTrue("K should be partially lit", fraction(image, 1) in .15f..0.85f)
            assertEquals(0f, fraction(image, 2), .02f)
            for (i in 4..5) assertEquals("GO lit too soon", 0f, fraction(image, i), .02f)
        }
        assertTrue("S should be partially lit", fraction(early, 0) in .1f..0.85f)
        assertEquals(0f, fraction(early, 1), .02f)
        checkMidpoint(mid)
        assertEquals(1f, fraction(later, 4), .03f)
        assertTrue("GO lit all at once", fraction(later, 5) < .4f)
        val nextLeft = pad + layout.getBoundingBox(4).left
        val yStart = pad + layout.getBoundingBox(2).left
        var brighter = 0
        var advanced = 0
        var spill = 0
        var softEdge = 0
        for (y in 0 until lit.height) for (x in 0 until lit.width) {
            val halo = lit[x, y].red - mid[x, y].red
            val second = next[x, y].red - later[x, y].red
            if (halo > .03f) brighter++
            if (second > .03f) advanced++
            // Blurred light is allowed in the empty space past the bounding
            // rectangle. A future glyph should stay dark.
            if (x >= yStart && mid[x, y].red > .61f && abs(halo) > .045f) spill++
            if (x < nextLeft - 1 && x > nextLeft - pad * .4f && second > .02f) softEdge++
        }
        assertTrue("no light on sung glyphs ($brighter, $advanced)", brighter > 20 && advanced > 20)
        assertTrue("the glow is still rectangular", softEdge > 3)
        assertEquals("glow brightened a future glyph", 0, spill)
        ui.runOnIdle { style = LyricStyle.Character }
        val single = shot(740L, false, "letter-mask")
        val illuminated = shot(740L, true, "letter-lit")
        assertEquals("next word moved too soon", top(before, 4), top(single, 4))
        for (i in 0..2) {
            assertTrue("SKY split across baselines", top(before, i) - top(single, i) >= pad * .22f)
        }
        checkMidpoint(single)
        val left = layout.getBoundingBox(0).left
        val right = layout.getBoundingBox(2).right
        fun lateralLight(x: Float): Float {
            val column = (pad + x).roundToInt()
            return (0 until single.height).maxOf { y -> illuminated[column, y].red - single[column, y].red }
        }
        assertTrue("no light on the sung side", lateralLight(left - pad * .28f) > .025f)
        assertTrue("halo leaked to the end of SKY", lateralLight(right + pad * .28f) < .01f)
        shot(2150L, true, "letter-advanced")
        val revisited = shot(740L, false, "letter-revisit")
        assertEquals(fraction(single, 1), fraction(revisited, 1), .02f)
        assertEquals(top(mid, 0).toFloat(), top(single, 0).toFloat(), 1.5f)
        val rewind = shot(0L, true, "word-rewind")
        assertEquals(top(before, 0), top(rewind, 0))
    }

    @Test fun glowAndInkMoveTheSameDistanceThroughoutTheRise() {
        var time by mutableLongStateOf(70L)
        var style by mutableStateOf(LyricStyle.Word)
        val fragments = listOf(LyricFragment(0, 1000, "田"))
        ui.runOnUiThread {
            ui.activity.setContent {
                val density = LocalDensity.current
                val metrics = rememberTextMeasurer()
                val em = with(density) { 40.dp.toPx() }
                val text = remember(metrics, density) {
                    metrics.measure("田", TextStyle(color = Color.White, fontSize = with(density) { 40.dp.toSp() }))
                }
                val line = remember(text, style) { LyricLineMotion(text, fragments, em, style) }
                Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(256.dp, 144.dp).testTag("rise").drawBehind {
                        // Isolate the passes on two equal backgrounds. Measuring
                        // their centers independently excludes changes in brightness.
                        translate(left = 44.dp.toPx(), top = 44.dp.toPx()) {
                            line.drawLight(this, time, 1f)
                        }
                        translate(left = 172.dp.toPx(), top = 44.dp.toPx()) {
                            line.drawLetters(this, time, true, .6f, 1f)
                        }
                    })
                }
            }
        }
        val tolerance = with(ui.density) { .75.dp.toPx() }
        fun centers(at: Long): Pair<Offset, Offset> {
            ui.runOnIdle { time = at }
            ui.waitForIdle()
            val image = ui.onNodeWithTag("rise").captureToImage().toPixelMap()
            fun center(xs: IntRange): Offset {
                var mass = 0.0
                var sumX = 0.0
                var sumY = 0.0
                for (y in 0 until image.height) for (x in xs) {
                    val v = image[x, y].red
                    mass += v
                    sumX += v * (x - xs.first)
                    sumY += v * y
                }
                assertTrue("empty pass", mass > 0)
                return Offset((sumX / mass).toFloat(), (sumY / mass).toFloat())
            }
            val glow = center(0 until image.width / 2)
            val ink = center(image.width / 2 until image.width)
            assertEquals("horizontal offset at $at ms", ink.x, glow.x, tolerance)
            assertEquals("vertical offset at $at ms", ink.y, glow.y, tolerance)
            return glow to ink
        }
        // 40 dp × 0.115 em, with the first sample already 70 ms into the rise.
        val remainingLift = with(ui.density) { 4.6.dp.toPx() } * (1f - smoothReveal(70f / 240f))
        for (mode in listOf(LyricStyle.Character, LyricStyle.Word)) {
            ui.runOnIdle { style = mode }
            val early = centers(70)
            val mid = centers(145)
            val late = centers(300)
            assertTrue(early.second.y > mid.second.y && mid.second.y > late.second.y)
            assertEquals("text rise in $mode", remainingLift, early.second.y - late.second.y, tolerance)
            for ((glow, ink) in listOf(mid, late, centers(70))) {
                assertEquals("halo moved separately in $mode", early.second.y - ink.y, early.first.y - glow.y, tolerance)
            }
        }
    }

    @Test fun onlyGlowModesRiseWhileAllStylesShareTheWordSweep() {
        val line = LyricLine(0L, "Sunrise", durationMs = 3000L, fragments = listOf(
            LyricFragment(0L, 800L, "Sun"), LyricFragment(1100L, 1900L, "rise"),
        ))
        var time by mutableLongStateOf(0L)
        ui.runOnUiThread {
            ui.activity.setContent {
                CirrusTheme(darkTheme = true) {
                    Column(
                        Modifier.fillMaxSize().background(Color(0xff182239)),
                        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        for (style in LyricStyle.entries) {
                            GlidyLyrics(listOf(line), 34, LyricMode.Original, time, false, {},
                                Modifier.size(270.dp, 62.dp).testTag(style.name), style = style)
                        }
                    }
                }
            }
        }
        // Measure the lower edge of the ink so the projected light above
        // the glyphs cannot masquerade as movement of the text itself.
        fun baseline(frame: PixelMap) = (frame.height - 1 downTo 0).first { y ->
            (0 until frame.width).any { x -> frame[x, y].red > .58f }
        }
        fun capture(style: LyricStyle) = ui.onNodeWithTag(style.name).captureToImage().toPixelMap()
        val rest = LyricStyle.entries.associateWith { baseline(capture(it)) }
        val expectedLift = with(ui.density) { (34.dp * .115f).toPx() }
        fun front(at: Long): Int {
            ui.runOnIdle { time = at }
            ui.waitForIdle()
            val edges = LyricStyle.entries.associateWith { style ->
                val frame = capture(style)
                val raised = rest.getValue(style) - baseline(frame)
                val expected = if (style == LyricStyle.Classic) 0f else expectedLift
                assertEquals("$style baseline at $at ms", expected, raised.toFloat(), 1.5f)
                (frame.width - 1 downTo 0).first { x ->
                    (0 until frame.height).any { y -> frame[x, y].red > .97f }
                }
            }
            for (x in edges.values) {
                assertEquals("playheads at $at ms: $edges",
                    edges.getValue(LyricStyle.Classic).toFloat(), x.toFloat(), with(ui.density) { 1.5.dp.toPx() })
            }
            return edges.getValue(LyricStyle.Word)
        }
        val early = front(430)
        val paused = front(810)
        assertTrue(paused > early)
        assertEquals(paused, front(1090))
        val middle = front(2020)
        assertTrue(middle > paused && middle < front(2990))
        assertEquals(early, front(430))
        ui.runOnIdle { time = 0L }
        ui.waitForIdle()
        for (style in LyricStyle.entries) assertEquals(rest.getValue(style), baseline(capture(style)))
    }

    @Test fun sweepUsesShapedWidthsSyllablePausesWrappingAndReadingDirection() {
        val cases = listOf("WWWiii", "Sunrise", "WWWWWWWW", "שלום")
        val layouts = mutableListOf<TextLayoutResult>()
        ui.runOnUiThread {
            ui.activity.setContent {
                val measure = rememberTextMeasurer()
                val density = LocalDensity.current
                val font = with(density) { 32.dp.toSp() }
                val samples = remember(measure) {
                    cases.mapIndexed { i, text ->
                        val maxWidth = with(density) { (if (i == 2) 108.dp else 264.dp).roundToPx() }
                        measure.measure(
                            text, TextStyle(fontSize = font, fontWeight = FontWeight.Bold, color = Color.White),
                            constraints = Constraints(maxWidth = maxWidth),
                        )
                    }
                }
                SideEffect { layouts.clear(); layouts.addAll(samples) }
            }
        }
        ui.waitForIdle()
        fun single(index: Int) = LyricSweep(layouts[index], listOf(SungSpan(0, cases[index].length, 0, 1000)))
        val wide = single(0)
        wide.update(500)
        val half = wide.sung.getBounds()
        wide.update(1000)
        assertEquals(wide.sung.getBounds().width * .5f, half.width, 1f)
        assertTrue("progress must not count letters", half.right < layouts[0].getBoundingBox(3).left)

        val timed = LyricSweep(layouts[1], listOf(SungSpan(0, 3, 0, 800), SungSpan(3, 7, 1000, 1200)))
        val startOfSecond = layouts[1].getBoundingBox(3).left
        for (at in listOf(800L, 915L, 999L, 1000L)) {
            timed.update(at)
            assertEquals(startOfSecond, timed.sung.getBounds().right, 1f)
        }
        timed.update(1200)
        val end = timed.sung.getBounds().right
        timed.update(1100)
        assertEquals((startOfSecond + end) / 2, timed.sung.getBounds().right, 1f)
        timed.update(0)
        assertTrue(timed.sung.isEmpty)

        assertTrue(layouts[2].lineCount > 1)
        val wrapped = single(2)
        wrapped.update(60)
        val first = wrapped.sung.getBounds()
        assertEquals(layouts[2].getLineBottom(0), first.bottom, 1f)
        wrapped.update(995)
        assertTrue(wrapped.sung.getBounds().bottom > first.bottom)
        wrapped.update(60)
        assertEquals(first, wrapped.sung.getBounds())

        val rtl = single(3)
        rtl.update(250)
        val initial = rtl.sung.getBounds()
        rtl.update(750)
        val later = rtl.sung.getBounds()
        assertEquals(initial.right, later.right, 1f)
        assertTrue("Hebrew should advance to the left", initial.left > later.left)
    }

    @Test fun wrappedPhraseProjectsSoftLightBeyondTheFirstRowAndPaneEdges() {
        val parts = listOf(
            LyricFragment(0L, 800L, "星"),
            LyricFragment(800L, 2500L, "空微光白云 "),
            LyricFragment(3300L, 1100L, "晨风"),
        )
        val line = LyricLine(0, parts.joinToString("") { it.text }, durationMs = 4400, fragments = parts)
        val taps = mutableListOf<Long>()
        var time by mutableLongStateOf(420L)
        var style by mutableStateOf(LyricStyle.Word)
        ui.runOnUiThread {
            ui.activity.setContent {
                CirrusTheme(darkTheme = true) {
                    Box(Modifier.fillMaxSize().background(Color(0xff182239)), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(310.dp, 300.dp).testTag("outside"), contentAlignment = Alignment.Center) {
                            GlidyLyrics(listOf(line), 40, LyricMode.Original, time, false, { taps += it },
                                Modifier.size(210.dp, 214.dp).testTag("pane"), style = style)
                        }
                    }
                }
            }
        }
        val outside = ui.onNodeWithTag("outside")
        val area = outside.fetchSemanticsNode().boundsInRoot
        val pane = ui.onNodeWithTag("pane").fetchSemanticsNode().boundsInRoot
        val left = (pane.left - area.left).roundToInt()
        val top = (pane.top - area.top).roundToInt()
        val dp = ui.density.density
        val reach = (dp * 56).roundToInt()
        fun checkLight(tag: String) {
            ui.captureDeviceFrame(tag, "glow")
            val image = outside.captureToImage().toPixelMap()
            val bg = image[0, 0].red
            fun above(distance: Int) = (left until left + reach).maxOf { image[it, top - distance].red } - bg
            fun beside(distance: Int) = (top until top + reach).maxOf { image[left - distance, it].red } - bg
            val near = (dp * 2f).roundToInt()
            val far = (dp * 25f).roundToInt()
            assertTrue("top of halo clipped: ${above(near)}", above(near) > .025f)
            assertTrue("side of halo clipped: ${beside(near)}", beside(near) > .01f)
            assertTrue(above(near) > above(far) && beside(near) > beside(far))
        }
        checkLight("phrase-edges")
        ui.runOnIdle { style = LyricStyle.Character }
        checkLight("letter-edges")
        outside.performTouchInput { click(Offset(left + 20 * dp, top - 2 * dp)) }
        ui.runOnIdle { style = LyricStyle.Classic }
        ui.waitForIdle()
        val original = outside.captureToImage().toPixelMap()
        assertEquals("classic mode retained the glow", original[0, 0].red,
            (left until left + reach).maxOf { original[it, top - 2].red }, .01f)
        ui.runOnIdle {
            assertTrue(taps.isEmpty())
            time = 2900L
            style = LyricStyle.Word
        }
        ui.captureDeviceFrame("wrapped-phrase", "glow")
        ui.onNodeWithContentDescription(line.text).assertIsSelected().performClick()
        assertEquals(listOf(0L), taps)
    }

    @Test fun actualSourceIsASeparateNonSeekableFooter() {
        var source by mutableStateOf(LyricSource.AMLL)
        val rows = List(26) { i -> LyricLine(i * 1000L, "Line $i", durationMs = 1000L) }
        val taps = mutableListOf<Long>()
        ui.runOnUiThread {
            ui.activity.setContent {
                CirrusTheme(darkTheme = true) {
                    Box(Modifier.fillMaxSize().background(Color(0xff182239)), contentAlignment = Alignment.Center) {
                        GlidyLyrics(rows, 26, LyricMode.Original, 25_300L, false, { taps += it },
                            Modifier.size(296.dp, 328.dp), source = source)
                    }
                }
            }
        }
        val last = ui.onNodeWithContentDescription("Line 25").assertIsSelected()
        val label = ui.onNodeWithText("歌词来源 · AMLL TTML DB").assertIsDisplayed().assertHasNoClickAction()
        assertTrue(label.fetchSemanticsNode().boundsInRoot.top > last.fetchSemanticsNode().boundsInRoot.bottom)
        label.performTouchInput { click(center) }
        ui.waitForIdle()
        assertTrue(taps.isEmpty())
        ui.captureDeviceFrame("amll-source", "glow")
        ui.runOnIdle { source = LyricSource.NETEASE }
        ui.onNodeWithText("歌词来源 · 网易云音乐").assertIsDisplayed()
        label.assertDoesNotExist()
        ui.captureDeviceFrame("netease-source", "glow")
        last.performClick()
        assertEquals(listOf(25_000L), taps)
    }
}
