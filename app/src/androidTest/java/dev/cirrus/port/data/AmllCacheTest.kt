package dev.cirrus.port.data

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class AmllCacheTest {
    private var now = 1_770_000_000_000L
    private val path = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir.resolve("amll-test.db")
    private val cache = AmllCache(path) { now }
    private val xml = """<tt><body><p begin="1" end="3"><span begin="1" end="2">Demo</span></p></body></tt>"""
    private fun index(version: Long) =
        """{"metadata":[["ncmMusicId",["10","11"]]],"rawLyricFile":"$version-1-1.ttml"}"""

    @Before fun start() = cache.clear()
    @After fun finish() = cache.clear()

    @Test fun newPlayerReadsCachedTracksAndOnlyFreshIndexesCanRuleOutASong() = runBlocking {
        assertFalse(cache.lookup(99).missing)
        val info = cache.replaceIndex(index(1) + "\n" + index(2), "github", "tag")
        assertEquals(2, info.entries)
        cache.put(10, xml)
        val reopened = AmllCache(path) { now }
        var requests = 0
        val library = AmllRepository(reopened, this) { _, _, _ -> requests++; AmllResponse(404) }
        assertEquals("Demo", library.get(10, 3000, null).single().text)
        assertTrue(library.get(99, 3000, null).isEmpty())
        assertEquals(0, requests)
        assertTrue(runCatching { reopened.replaceIndex(index(3) + "\n{", "x", "") }.isFailure)
        assertEquals("tag", reopened.info().etag)
        assertEquals(xml, reopened.lookup(10).xml)
        now += 86_400_001L
        assertFalse(reopened.lookup(99).missing)
        reopened.replaceIndex(index(3), "github", "tag2")
        assertNull(reopened.lookup(10).xml)
        assertTrue(reopened.lookup(99).missing)
        library.clear()
        assertFalse(path.exists())
    }

    @Test fun testMirrorReturningHtmlFallsBackAndDoesNotPoisonTheCache() = runBlocking {
        cache.replaceIndex(index(1), "test", "")
        val hosts = mutableListOf<String>()
        val mirror = AmllMirror.custom("https://example.org/")!!
        val repo = AmllRepository(cache, this) { request, _, _ ->
            hosts += request.url.host
            if (request.url.host == "example.org") AmllResponse(200, "<html>proxy</html>")
            else AmllResponse(503)
        }
        val loader = LyricLoader(
            netease = { _, _ -> LoadedLyrics(listOf(LyricLine(0, "Native")), LyricSource.NETEASE) },
            amll = { id, duration -> repo.get(id, duration, mirror) },
        )
        assertEquals(LyricSource.NETEASE, loader.load(10, 10_000, true)?.source)
        assertEquals(listOf("example.org", "api.amll.dev"), hosts)
        assertEquals(0, cache.info().songs)
        val valid = AmllRepository(cache, this) { _, _, _ -> AmllResponse(200, xml) }
        assertEquals(1, valid.get(10, 8_000, mirror).size)
        assertEquals(xml, cache.lookup(10).xml)
    }

    @Test fun cancellingIndexRefreshKeepsPriorSnapshotAndAllowsANewMirror() = runBlocking {
        cache.replaceIndex(index(1), "test", "prior")
        val started = kotlinx.coroutines.CompletableDeferred<Unit>()
        val repo = AmllRepository(cache, this) { request, _, _ ->
            if (request.url.host == "raw.githubusercontent.com") {
                started.complete(Unit)
                kotlinx.coroutines.awaitCancellation()
            }
            AmllResponse(200, index(2), "updated")
        }
        repo.update(AmllMirror.github, force = true)
        withTimeout(2500L) { started.await() }
        repo.stopUpdating()?.join()
        assertFalse(repo.status.value.updating)
        assertEquals("prior", cache.info().etag)
        repo.update(AmllMirror.mirrors.first { it.key == "gdba" }, force = true)
        val info = withTimeout(2500L) { repo.status.first { !it.updating } }.info
        assertEquals("updated", info.etag)
        assertTrue(info.origin.startsWith("https://amll-ttml-db.gbclstudio.cn/"))
    }

    @Test fun conditionalRefreshPreservesFilesAndRevalidatesTheCatalog() = runBlocking {
        val origin = AmllMirror.github.indexUrl!!
        cache.replaceIndex(index(1), origin, "rev")
        cache.put(10, xml)
        now += 86_400_001L
        var matches = false
        val repo = AmllRepository(cache, this) { request, _, _ ->
            matches = request.url.toString() == origin && request.header("If-None-Match") == "rev"
            AmllResponse(304)
        }
        repo.update(null, force = true)
        val result = withTimeout(2500) { repo.status.first { !it.updating } }
        assertTrue(matches)
        assertTrue(cache.fresh(result.info))
        assertFalse(result.failed)
        assertEquals(xml, cache.lookup(10).xml)
    }
}
