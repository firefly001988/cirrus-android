package dev.cirrus.port.ui

import android.graphics.Bitmap
import android.graphics.drawable.Animatable
import android.os.Build
import android.os.SystemClock
import android.view.View
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import java.util.concurrent.atomic.AtomicReferenceArray
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import coil.imageLoader
import coil.request.ImageRequest
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.MainActivity
import dev.cirrus.port.R
import dev.cirrus.port.Route
import dev.cirrus.port.captureDeviceFrame
import dev.cirrus.port.data.*
import java.io.File
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Exercises only local synthetic images, text and a metadata-only queue. */
class PlaybackAppearanceTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val vm get() = ViewModelProvider(ui.activity)[CirrusViewModel::class.java]
    private val inst get() = InstrumentationRegistry.getInstrumentation()
    private val art = "android.resource://dev.cirrus.port.debug/" + R.drawable.ic_launcher_art

    private fun frame(name: String, advance: Long = 512) {
        ui.mainClock.advanceTimeBy(advance)
        ui.captureDeviceFrame(name, "appearance")
    }

    @Test fun amllEnvelopeRequiresTheRequestedSongAndPreservesWordTiming() {
        val xml = """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
            <body dur="00:12.00"><div xmlns=""><p begin="00:01.50" end="00:04.25"><span begin="1.5s" end="2s">测</span><span begin="2" end="3">试</span><span ttm:role="x-translation">Test</span><span ttm:role="x-roman">ce shi</span></p></div></body></tt>"""
        val data = JSONObject().put("ncmMusicIds", org.json.JSONArray().put("84")).put("lyrics", xml)
        val response = JSONObject().put("status", 200).put("data", data)
        val line = AmllLyrics.parseResponse(response.toString(), 84, 12000).single()
        assertEquals("测试", line.text)
        assertEquals(1500L, line.timeMs)
        assertEquals(2750L, line.durationMs)
        assertEquals("Test", line.translation)
        assertEquals("ce shi", line.romanization)
        assertEquals(2, line.fragments.size)
        assertTrue(AmllLyrics.parseResponse(response.toString(), 91, 12000).isEmpty())
        assertTrue(AmllLyrics.parseResponse(response.put("status", 404).toString(), 84, 12000).isEmpty())
    }

    @Test fun miniCreditsOpenPlayerWithoutChangingThePage() {
        val model = ui.runOnIdle { vm }
        val track = Track(975, "Daylight", listOf(ArtistRef(11, "Aster"), ArtistRef(12, "Lin")), coverUrl = art)
        val listener = model.playback.onTrackChanged
        try {
            ui.runOnIdle {
                model.push(Route.Settings)
                model.playback.onTrackChanged = null
                model.playback.queue.add(track)
            }
            frame("mini-links", 1056)
            ui.onNodeWithText("Aster / Lin", useUnmergedTree = true).performTouchInput { click(centerLeft + Offset(4f,0f)) }
            ui.waitForIdle()
            ui.runOnIdle {
                assertTrue(model.showPlayer)
                assertEquals(Route.Settings, model.backStack.last())
            }
            ui.onNodeWithContentDescription("收起播放页").assertIsDisplayed()
            frame("mini-open")
        } finally {
            ui.runOnUiThread {
                model.showPlayer = false
                model.playback.queue.remove(track)
                model.playback.onTrackChanged = listener
            }
        }
    }

    @Test fun inputHeightKeepsBothPinnedAndCollapsedPreferences() {
        val model = ui.runOnIdle { vm }
        val old = model.prefs.all["sidebar_open"] as? Boolean
        var short by mutableStateOf(false)
        try {
            ui.runOnIdle {
                model.prefs.edit().putBoolean("sidebar_open", true).apply()
                model.push(Route.Settings)
                ui.activity.setContent {
                    CirrusTheme {
                        MicaBackground {
                            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                                Box(if (short) Modifier.fillMaxWidth().height(376.dp) else Modifier.fillMaxSize()) {
                                    NavigationShell(model, inline = true, titleControls = short, onCreatePlaylist = {})
                                }
                            }
                        }
                    }
                }
            }
            val fold = ui.onNodeWithContentDescription("收起侧栏")
            val unfold = ui.onNodeWithContentDescription("展开侧栏")
            fold.assertIsDisplayed()
            ui.runOnIdle { short = true }
            fold.assertIsDisplayed()
            frame("input-pinned")
            fold.performClick()
            unfold.assertIsDisplayed()
            ui.runOnIdle { short = false }
            unfold.assertIsDisplayed()
            ui.runOnIdle { short = true }
            unfold.assertIsDisplayed()
            frame("input-collapsed")
            unfold.performClick()
            ui.runOnIdle { short = false }
            fold.assertIsDisplayed()
        } finally {
            val edit = model.prefs.edit()
            if (old == null) edit.remove("sidebar_open") else edit.putBoolean("sidebar_open", old)
            edit.apply()
        }
    }

    @Test fun playbackRateAlsoAppliesToLyricsAndSurvivesBatterySaver() {
        val model = ui.runOnIdle { vm }
        val oldRate = model.playbackFrameRate
        val oldDynamic = model.dynamicBackground
        val oldWordSetting = model.wordHighlighting
        val oldSaver = model.batterySaver
        try {
            ui.runOnIdle {
                model.updatePlaybackFrameRate(30)
                model.updateDynamicBackground(true)
                model.updateBatterySaver(false)
                model.push(Route.Settings)
            }
            ui.waitForIdle()
            val highlight = ui.onNodeWithText("在受支持的歌曲中启用逐字歌词")
            highlight.performScrollTo().performClick()
            ui.runOnIdle {
                assertEquals(!oldWordSetting, model.wordHighlighting)
                assertEquals(!oldWordSetting, model.prefs.getBoolean("bxb_lyrics", oldWordSetting))
                model.updateWordHighlighting(oldWordSetting)
            }
            val trigger = ui.onNodeWithText("30 帧/秒（默认）")
            trigger.performScrollTo().assertIsDisplayed()
            frame("rate-default")
            trigger.performClick()
            frame("rate-options")
            ui.onNodeWithText("60 帧/秒").performClick()
            ui.waitForIdle()
            assertEquals(60, model.prefs.getInt("background_frame_rate", -1))
            frame("rate-selected")
            ui.runOnIdle { model.updateDynamicBackground(false) }
            ui.onNodeWithText("60 帧/秒").assertIsEnabled()
            ui.runOnIdle { model.updateBatterySaver(true) }
            ui.onNodeWithText("60 帧/秒").assertIsNotEnabled()
            frame("rate-disabled")
            ui.runOnIdle {
                model.updateBatterySaver(false)
                model.updateDynamicBackground(true)
                model.updatePlaybackFrameRate(1234)
                assertEquals(60, model.playbackFrameRate)
            }
            ui.onNodeWithText("60 帧/秒").assertIsEnabled().performClick()
            ui.onNodeWithText("跟随屏幕").performClick()
            ui.runOnIdle { assertEquals(0, model.prefs.getInt("background_frame_rate", -1)) }
        } finally {
            ui.runOnUiThread {
                model.updateBatterySaver(oldSaver)
                model.updateWordHighlighting(oldWordSetting)
                model.updateDynamicBackground(oldDynamic)
                model.updatePlaybackFrameRate(oldRate)
            }
        }
    }

    @Test fun animatedAvatarAndPlaylistBothAdvanceWithNoFileExtension() {
        val host = ui.activity
        val file = File.createTempFile("cirrus-motion", ".img", host.cacheDir)
        val uri = android.net.Uri.fromFile(file).toString()
        // MovieDrawable on API 26 invalidates on each draw. Observe both real
        // surfaces while they are running, without waiting for Compose to idle.
        val centers = AtomicReferenceArray<Offset?>(2)
        fun sample(index: Int) = Modifier.width(116.dp).onGloballyPositioned { coordinates ->
            val middle = coordinates.size.width * .5f
            centers.set(index, coordinates.localToScreen(Offset(middle, middle)))
        }
        try {
            // Two one-pixel frames, blue and orange, looping every 900 ms.
            file.outputStream().use { out ->
                fun bytes(vararg data: Int) = data.forEach(out::write)
                out.write("GIF89a".toByteArray())
                bytes(1,0,1,0,128,0,0, 18,133,233, 242,120,42)
                bytes(33,255,11)
                out.write("NETSCAPE2.0".toByteArray())
                bytes(3,1,0,0,0)
                for (code in listOf(0x44, 0x4c)) {
                    bytes(33,249,4,4,45,0,0,0,44,0,0,0,0,1,0,1,0,0,2,2,code,1,0)
                }
                bytes(59)
            }
            val ctx = inst.targetContext
            val result = runBlocking { ctx.imageLoader.execute(ImageRequest.Builder(ctx).data(uri).build()) }
            assertTrue("animated decoder missing: ${result.drawable}", result.drawable is Animatable)
            ui.mainClock.autoAdvance = false
            ui.runOnUiThread {
                ui.activity.setContent {
                    CirrusTheme {
                        MicaBackground {
                            Row(
                                Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally),
                            ) {
                                MediaCard("头像", "Cirrus Studio", uri, {}, sample(0), circular = true)
                                MediaCard("歌单", "Cloud Atlas", uri, {}, sample(1), badge = "8")
                            }
                        }
                    }
                }
            }
            val seen = List(2) { mutableSetOf<String>() }
            val captured = mutableSetOf<String>()
            val end = SystemClock.uptimeMillis() + 6500
            while (captured.size < 2 && SystemClock.uptimeMillis() < end) {
                ui.mainClock.advanceTimeBy(160)
                Thread.sleep(113)
                val points = listOfNotNull(centers.get(0), centers.get(1))
                if (points.size != 2) continue
                val bitmap = checkNotNull(inst.uiAutomation.takeScreenshot())
                try {
                    val phases = points.map { pt ->
                        val color = bitmap.getPixel(pt.x.toInt(), pt.y.toInt())
                        val delta = android.graphics.Color.red(color) - android.graphics.Color.blue(color)
                        if (delta > 120) "orange" else if (delta < -120) "blue" else "loading"
                    }
                    phases.forEachIndexed { i, phase -> if (phase != "loading") seen[i].add(phase) }
                    if (phases[0] == phases[1] && phases[0] != "loading" && captured.add(phases[0]) &&
                        InstrumentationRegistry.getArguments().getString("capture") == "true") {
                        val dest = dev.cirrus.port.captureFolder(ctx, "appearance")
                        File(dest, "gif-${phases[0]}.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
                    }
                } finally { bitmap.recycle() }
            }
            seen.forEachIndexed { i, frames -> assertEquals("image $i at ${centers.get(i)}", setOf("orange","blue"), frames) }
        } finally {
            // Detach the two animated painters before Espresso waits for the main
            // queue to become idle during ActivityScenario teardown on Android 8.
            inst.runOnMainSync {
                host.findViewById<android.view.ViewGroup>(android.R.id.content).removeAllViews()
            }
            ui.mainClock.autoAdvance = true
            file.delete()
        }
    }

    @Test fun nativeLyricResponseWorksWithoutLineBasedLyrics() {
        val request = lyricRequest(170)
        assertEquals("170", request.getString("id"))
        for (key in listOf("lv", "rv", "yv", "kv", "tv", "ytv", "yrv")) assertEquals(-1, request.getInt(key))
        val raw = JSONObject()
            .put("yrc", JSONObject().put("lyric", "[2300,1400](2300,500,0)AB(2800,900,0)CD"))
            .put("ytlrc", JSONObject().put("lyric", "[00:02.3]示例"))
            .put("yromalrc", JSONObject().put("lyric", "[00:02:30]abc"))
        val row = parseLyricResponse(JSONObject().put("data", raw), 5000L).single()
        assertEquals(2300L, row.timeMs)
        assertEquals(2, row.fragments.size)
        assertEquals("示例", row.translation)
        assertEquals("abc", row.romanization)
        assertTrue(parseLyricResponse(JSONObject().put("nolyric", true), 0L).isEmpty())
        val demo = parseLyricsWithB2B(
            original = null,
            b2b = "[0,2000](0,2000,0)First marker\n[2000,2000](2000,2000,0)Second marker\n" +
                "[4000,2000](4000,2000,0)Third marker\n[6000,2000](6000,2000,0)Fourth marker",
            timedTranslation = "[00:00.0]起点 0 秒\n[00:02:00]第二行 2 秒\n[00:04.00]第三行 4 秒\n[00:06,0]第四行 6 秒",
        )
        var wordMode by mutableStateOf(true)
        ui.runOnIdle {
            ui.activity.setContent {
                CirrusTheme(darkTheme = true) {
                    Box(
                        Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xff1b2434))
                            .windowInsetsPadding(WindowInsets.safeDrawing).padding(28.dp),
                    ) {
                        GlidyLyrics(demo, 26, LyricMode.Translation, 2100L, false, {}, Modifier.fillMaxSize(), wordMode)
                    }
                }
            }
        }
        frame("word-only", 1100)
        ui.runOnIdle { wordMode = false }
        frame("line-only", 320)
    }

    @Test fun adaptiveRefreshHintIsScopedToTheFullyOpenPlayer() {
        if (Build.VERSION.SDK_INT < 35) return
        val drawer = PlayerTransition()
        var rate by mutableIntStateOf(24)
        var playing by mutableStateOf(true)
        lateinit var host: View
        ui.runOnIdle {
            ui.activity.setContent {
                host = LocalView.current
                CompositionLocalProvider(LocalPlayerTransition provides drawer) {
                    if (playing) PlaybackRefreshHint(rate)
                }
            }
        }
        val original = ui.runOnIdle { host.requestedFrameRate }
        fun openTo(progress: Float) = ui.runOnIdle { runBlocking { drawer.progress.snapTo(progress) } }
        fun checkRate(value: Float) = ui.runOnIdle { assertEquals(value, host.requestedFrameRate, 0f) }
        openTo(.6f)
        checkRate(original)
        openTo(1f)
        checkRate(24f)
        ui.runOnIdle { rate = 30 }
        checkRate(30f)
        ui.runOnIdle { playing = false }
        checkRate(original)
        ui.runOnIdle { playing = true }
        checkRate(30f)
        openTo(.9f)
        checkRate(original)
        ui.runOnIdle { rate = 0 }
        openTo(1f)
        checkRate(original)
    }

    @Test fun playbackClientsShareFrameTimesAndCanJoinOrStopWithoutChangingTheCap() {
        val samples = List(3) { mutableListOf<Long>() }
        var limit by mutableIntStateOf(24)
        var clients by mutableIntStateOf(1)
        ui.mainClock.autoAdvance = false
        try {
            ui.runOnIdle {
                ui.activity.setContent {
                    val frames = rememberPlaybackFrames(limit)
                    repeat(clients) { index ->
                        LaunchedEffect(frames) {
                            while (isActive) withPlaybackFrame(frames) { samples[index].add(it) }
                        }
                    }
                }
            }
            fun collect(count: Int, rate: Int, expected: Int) {
                ui.runOnUiThread {
                    clients = count
                    limit = rate
                }
                ui.mainClock.advanceTimeBy(128)
                ui.runOnUiThread { samples.forEach { it.clear() } }
                ui.mainClock.advanceTimeBy(2000)
                ui.runOnUiThread {
                    samples.forEachIndexed { index, times ->
                        if (index >= count) assertTrue(times.isEmpty()) else {
                            assertTrue("limit $rate, got ${times.size}", times.size in expected - 1..expected + 1)
                            assertEquals(samples.first(), times)
                        }
                    }
                }
            }
            collect(1, 24, 48)
            collect(3, 24, 48)
            collect(3, 30, 60)
            collect(0, 30, 0)
            collect(2, 0, 125) // Compose test clock advances by 16 ms.
        } finally {
            ui.runOnUiThread { clients = 0 }
            ui.mainClock.autoAdvance = true
        }
    }

    @Test fun movingFieldDrawsUsingTheAvailableRenderer() = verifyMotion(forceSoftware = false)

    @Test fun softwareFieldAlsoMovesAndFreezesOnTheLastPublishedFrame() = verifyMotion(forceSoftware = true)

    private fun verifyMotion(forceSoftware: Boolean) {
        val hardware = !forceSoftware && ui.activity.window.decorView.isHardwareAccelerated
        if (Build.VERSION.SDK_INT >= 33 && hardware) assertNotNull("AGSL compile failed", isolationShader(true))
        assertNull(isolationShader(false))
        var playing by mutableStateOf(true)
        ui.mainClock.autoAdvance = false
        try {
            ui.runOnIdle {
                // An unattached view selects the old Android software path on
                // a modern test device while keeping the real Compose window.
                val view = if (forceSoftware) View(ui.activity) else ui.activity.window.decorView
                ui.activity.setContent {
                    CompositionLocalProvider(LocalView provides view) {
                        CirrusTheme { IsolationBackground("", playing = playing, frameRate = 60) }
                    }
                }
            }
            val software = Build.VERSION.SDK_INT < 33 || !hardware
            // Software frames are produced on Dispatchers.Default. Advancing
            // the Compose clock alone does not advance that worker, especially
            // when screenshot capture is disabled. Wait for actual pixels.
            fun nextFrame(from: androidx.compose.ui.graphics.PixelMap) {
                ui.waitUntil(timeoutMillis = 4_000L) {
                    val to = ui.onRoot().captureToImage().toPixelMap()
                    val changed = (1..8).any { x ->
                        (1..8).any { y ->
                            from[x * from.width / 10, y * from.height / 10] !=
                                to[x * to.width / 10, y * to.height / 10]
                        }
                    }
                    if (!changed) ui.mainClock.advanceTimeByFrame()
                    changed
                }
            }
            val prefix = if (forceSoftware) "software-wave" else "wave"
            frame("$prefix-a", 480)
            if (software) nextFrame(ui.onRoot().captureToImage().toPixelMap())
            val from = ui.onRoot().captureToImage().toPixelMap()
            frame("$prefix-b", 960)
            nextFrame(from)
            ui.runOnIdle { playing = false }
            frame("$prefix-paused", 384)
            val paused = ui.onRoot().captureToImage().toPixelMap()
            ui.mainClock.advanceTimeBy(880)
            ui.waitForIdle()
            val rest = ui.onRoot().captureToImage().toPixelMap()
            for (x in 1..7) for (y in 1..7) {
                val px = x * rest.width / 8
                val py = y * rest.height / 8
                assertEquals("paused background still changed", paused[px, py], rest[px, py])
            }
        } finally { ui.mainClock.autoAdvance = true }
    }
}
