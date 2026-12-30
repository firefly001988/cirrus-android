package dev.cirrus.port.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class NeteaseCryptoTest {
    @Test
    fun eapiMatchesReferenceImplementation() {
        // Cross-checked with an independent Node.js implementation of Cirrus' EAPI transform.
        assertEquals(
            "4dc723619a991588865191fd2f319bad0918bc9c604e1e84a5c3578922e3a7e8810405b5500af5beaba2deab687471586ce47de62c9d523e260a0250c7f3ac2802b572bd7b95623f10a1d55ef99b9a8c",
            NeteaseCrypto.eapi("/api/test", "{\"a\":1}"),
        )
    }

    @Test
    fun weapiEmitsWellFormedFields() {
        val (params, encSecKey) = NeteaseCrypto.weapi("{\"s\":\"起风了\"}")
        assertTrue(runCatching { Base64.getDecoder().decode(params) }.isSuccess)
        assertEquals(256, encSecKey.length)
        assertTrue(encSecKey.all { it in "0123456789abcdef" })
    }

    @Test
    fun lrcParserJoinsTranslationsAndMultipleTimestamps() {
        val lrc = "[00:01.00][00:03.500]Hello\n[00:05.25]World\n[by:someone]\n"
        val translation = "[00:01.00]你好\n[00:03.50]你好\n[00:05.250]世界\n"
        val lines = parseLyrics(lrc, translation)
        assertEquals(3, lines.size)
        assertEquals(1000, lines[0].timeMs)
        assertEquals("Hello", lines[0].text)
        assertEquals("你好", lines[0].translation)
        assertEquals(3500, lines[1].timeMs)
        assertEquals(5250, lines[2].timeMs)
        assertEquals("世界", lines[2].translation)
    }

    @Test
    fun formattingHelpersMatchUpstreamStyle() {
        // Windows TimeSpanConverter uses m\:ss (no leading zero on minutes).
        assertEquals("3:25", formatDuration(205_000))
        assertEquals("0:01", formatDuration(1_000))
        assertEquals("0:00", formatDuration(0))
        assertEquals("1.2万", formatPlayCount(12_345))
        assertEquals("2.3亿", formatPlayCount(230_000_000))
    }

    @Test
    fun httpsNormalizationKeepsHttps() {
        assertEquals("https://p1.music.126.net/a.jpg", "http://p1.music.126.net/a.jpg".asHttps())
        assertEquals("https://p1.music.126.net/a.jpg", "https://p1.music.126.net/a.jpg".asHttps())
    }
}
