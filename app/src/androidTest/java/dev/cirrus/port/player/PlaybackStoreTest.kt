package dev.cirrus.port.player

import androidx.test.platform.app.InstrumentationRegistry
import dev.cirrus.port.PlaybackSource
import dev.cirrus.port.SourceKind
import dev.cirrus.port.data.AlbumRef
import dev.cirrus.port.data.ArtistRef
import dev.cirrus.port.data.ListeningPeriod
import dev.cirrus.port.data.Track
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class PlaybackStoreTest {
    private val root = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "resume-test")
    private val store = PlaybackStore(root)
    private val tracks = listOf(
        Track(90L, "Sun", listOf(ArtistRef(99L, "Cirrus")), durationMs = 60_000L),
        Track(100L, "浮云\n下", listOf(ArtistRef(88L, "C"), ArtistRef(91L, "D")),
            AlbumRef(301L, "Clouds", "cover"), "art", 147_000L, 1, "alias", "subtitle", true),
    )
    private val queue = SessionQueue(tracks, PlaybackSource(SourceKind.UserChart, 77, "Sky", "image", ListeningPeriod.AllTime))

    @After fun cleanup() {
        store.clear()
        root.delete()
    }

    @Test fun cursorUpdatesAreSeparateAndClearingSurvivesRestart() {
        assertNull(store.read())
        store.save(SavedPlayback(queue, 0, 12_300))
        val metadata = File(root, "playback-queue.jsonl")
        val initial = metadata.readBytes()
        val advanced = SavedPlayback(queue, 1, 54_320)
        store.save(advanced)
        assertArrayEquals(initial, metadata.readBytes())
        assertEquals(advanced, PlaybackStore(root).read())
        store.save(SavedPlayback(queue, 1, Long.MAX_VALUE))
        assertEquals(147_000L, PlaybackStore(root).read()?.positionMs)
        store.clear()
        assertNull(PlaybackStore(root).read())
        assertTrue(root.listFiles().orEmpty().isEmpty())
    }

    @Test fun staleOrDamagedCursorCannotSelectAnotherTrack() {
        val original = SavedPlayback(queue, 1, 22_000)
        store.save(original)
        val cursor = File(root, "playback-position.json")
        cursor.writeText("""{"index":0,"track":100,"position":10000}""")
        assertEquals(original, PlaybackStore(root).read())
        cursor.writeText("bad cursor")
        assertEquals(original, PlaybackStore(root).read())
        store.save(SavedPlayback(queue, 0, 14_999))
        val replacement = SavedPlayback(SessionQueue(tracks.reversed(), null), 0, 11_000)
        store.save(replacement)
        assertEquals(replacement, PlaybackStore(root).read())
    }

    @Test fun aLargeQueueKeepsItsOrderAndSourceWithoutTruncation() {
        val many = List(2400) { tracks[it % 2].copy(id = it + 200L, subtitle = "音".repeat(320)) }
        val snapshot = SavedPlayback(SessionQueue(many, queue.source), 2300, 49_010L)
        store.save(snapshot)
        assertEquals(snapshot, PlaybackStore(root).read())
    }

    @Test fun anIncompleteQueueDoesNotResumeAtTheWrongTrack() {
        store.save(SavedPlayback(queue, 1, 21_400))
        val metadata = File(root, "playback-queue.jsonl")
        metadata.writeText(metadata.readLines().dropLast(1).joinToString("\n"))
        assertNull(PlaybackStore(root).read())
    }
}
