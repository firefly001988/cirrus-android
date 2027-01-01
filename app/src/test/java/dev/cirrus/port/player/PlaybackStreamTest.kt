package dev.cirrus.port.player

import dev.cirrus.port.data.ResolvedAudio
import dev.cirrus.port.data.StreamInfo
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class PlaybackStreamTest {
    @Test fun seeksAndRetriesKeepOneRepresentationUntilTheLeaseExpires() {
        var now = 10L
        val calls = mutableListOf<Pair<Long, String?>>()
        val stream = PlaybackStream({ id, level ->
            calls += id to level
            ResolvedAudio("fixture-${calls.size}", StreamInfo("lossless", "flac"), 30, "sample-$id", 12345)
        }) { now }
        val first = stream.open(91, 0)
        assertSame(first, stream.open(91, 100))
        assertSame(first, stream.open(91, 0))
        now += 31000
        assertNotSame(first, stream.open(91, 1234))
        assertEquals("lossless", calls.last().second)
        assertNotSame(first, stream.open(95, 0))
        assertEquals(95L to null, calls.last())
        assertEquals(3, calls.size)
    }

    @Test fun cannotAppendAnotherEncodingToAnExistingByteOffset() {
        var calls = 0
        val stream = PlaybackStream({ _, _ ->
            if (++calls == 1) ResolvedAudio("a", StreamInfo("lossless", "flac"), fileId = "first")
            else ResolvedAudio("b", StreamInfo("standard", "mp3"), fileId = "second")
        }) { 30L }
        stream.open(1, 0)
        assertThrows(IOException::class.java) { stream.open(1, 124000) }
        assertEquals("b", stream.open(1, 0).url)
    }
}
