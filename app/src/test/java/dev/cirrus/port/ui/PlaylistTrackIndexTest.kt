package dev.cirrus.port.ui

import dev.cirrus.port.data.AlbumRef
import dev.cirrus.port.data.ArtistRef
import dev.cirrus.port.data.Track
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Test

class PlaylistTrackIndexTest {
    private val duet = Track(
        3L, "青空", listOf(ArtistRef(9L, "凛"), ArtistRef(10L, "Nora")),
        AlbumRef(4L, "Blue Skies"), alias = "晴天", subtitle = "Azure",
    )
    private val solo = Track(2L, "Cloud shapes", listOf(ArtistRef(1L, "NORA")), AlbumRef(1L, "Day"))
    private val tracks = listOf(solo, duet, duet.copy(id = 4L), solo)
    private val index = PlaylistTrackIndex(tracks)

    @Test fun emptyQueryRestoresOriginalListAndDuplicateOccurrencesStayInOrder() {
        assertSame(tracks, index.filter(" 　"))
        assertEquals(listOf(2L, 3L, 4L, 2L), index.filter("nora").map { it.id })
        assertEquals(listOf(solo, solo), index.filter("Cloud"))
        assertSame(solo, index.filter("cloud").first())
    }

    @Test fun everyTermCanMatchADifferentField() {
        for (query in listOf("青空", "晴天", "ＡＺＵＲＥ", "  凛  ", "bluE　nora", "skie 凛 青")) {
            assertEquals(query, listOf(3L, 4L), index.filter(query).map { it.id })
        }
        assertTrue(index.filter("云图").isEmpty())
        assertTrue(index.filter("day 凛").isEmpty())
    }

    @Test fun refiningAndDeletingTermsMatchesAFreshScanWithoutLosingRepeatedTracks() {
        val edits = listOf("N", "no", "ｎｏＲａ", "nora 青", "nora 青　晴", "nora", "nora Day", "day", "d", "凛", "")
        for (edit in edits) {
            assertEquals(edit, PlaylistTrackIndex(tracks).filter(edit), index.filter(edit))
        }
        val original = index.filter("nora")
        assertSame(original, index.filter("  ＮＯＲＡ  "))
        assertSame(solo, original.first())
        assertSame(solo, original.last())
    }

    @Test fun cancelledScanCannotCacheAPartialResult() {
        val long = List(1_024) { Track(it + 1L, "Track $it") }
        val catalog = PlaylistTrackIndex(long)
        var checks = 0
        try {
            catalog.filter("track") { if (++checks == 2) throw CancellationException() }
            fail("The scan did not stop for a newer query")
        } catch (_: CancellationException) {
            assertEquals(2, checks)
        }
        assertEquals(long, catalog.filter("track"))
        assertEquals(listOf(long.last()), catalog.filter("track 1023"))
    }

    @Test fun missingCreditsAndLongPlaylistsAreSearchable() {
        val rows = List(10_000) { Track(it + 1L, "Item-$it") }
        val library = PlaylistTrackIndex(rows)
        assertEquals(listOf(rows.last()), library.filter("item-9999"))
        assertSame(rows, library.filter(""))
        val noCredits = Track(42L, "Frost", album = AlbumRef(10L, "Winter", artist = "Atlas"))
        assertEquals(listOf(noCredits), PlaylistTrackIndex(listOf(noCredits)).filter("atlas"))
    }
}
