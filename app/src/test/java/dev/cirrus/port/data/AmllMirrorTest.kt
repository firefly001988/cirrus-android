package dev.cirrus.port.data

import org.junit.Assert.*
import org.junit.Test

class AmllMirrorTest {
    @Test fun presetAndCustomProxiesAddressTheSameSongWithoutCredentials() {
        val raw = "https://raw.githubusercontent.com/amll-dev/amll-ttml-db/refs/heads/main/"
        assertEquals(raw + "ncm-lyrics/234.ttml", AmllMirror.github.trackUrl(234))
        for (value in listOf("https://example.org/", "https://example.org/{url}")) {
            val route = AmllMirror.custom(value)!!
            assertEquals("https://example.org/" + raw + "ncm-lyrics/234.ttml", route.trackUrl(234))
            assertEquals("https://example.org/" + raw + "metadata/raw-lyrics-index.jsonl", route.indexUrl)
        }
        val direct = AmllMirror.custom("https://example.org/lyrics/{id}.ttml")!!
        assertEquals("https://example.org/lyrics/234.ttml", direct.trackUrl(234))
        assertNull(direct.indexUrl)
        for (route in AmllMirror.mirrors + direct) {
            val request = AmllLyrics.request(234, route)
            assertTrue(request.url.isHttps)
            assertTrue("234" in request.url.encodedPath)
            assertNull(request.header("Cookie"))
            assertNull(request.header("Authorization"))
        }
    }

    @Test fun rejectAmbiguousUnsafeAndBrokenTemplates() {
        for (value in listOf("invalid", " ", "https:///x", "https://bad host", "http://a.com", "file:///tmp",
            "https://user:secret@a.com", "https://a.com?key=test", "https://a.com/{url}/{id}", "https://a.com/{other}",
            "https://a.com/#test", "https://{id}.com/", "https://a.com/\nother")) {
            assertNull(value, AmllMirror.custom(value))
        }
    }
}
