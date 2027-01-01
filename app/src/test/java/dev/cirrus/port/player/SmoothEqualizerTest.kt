package dev.cirrus.port.player

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.*
import org.junit.Test

class SmoothEqualizerTest {
    private val flat = List(5) { 0 }
    private fun render(eq: SmoothEqualizer, input: ShortArray, levels: List<Int>): ShortArray {
        val samples = ByteBuffer.allocateDirect(input.size * 2).order(ByteOrder.nativeOrder())
        val output = ByteBuffer.allocateDirect(samples.capacity()).order(ByteOrder.nativeOrder())
        samples.asShortBuffer().put(input)
        eq.process(samples, output, levels)
        assertFalse(samples.hasRemaining())
        assertEquals(samples.capacity(), output.position())
        output.flip()
        return ShortArray(input.size).also { output.asShortBuffer().get(it) }
    }

    private fun tone(start: Int, length: Int, hz: Int = 910, rate: Int = 48000) =
        ShortArray(length) { (11000 * sin(2 * PI * hz * (start + it) / rate)).toInt().toShort() }

    private fun rms(pcm: ShortArray): Double = sqrt(pcm.map { it.toDouble() * it }.average())

    @Test fun flatPcmIsExactAndASingleBandDoesNotAffectTheOtherChannel() {
        val eq = SmoothEqualizer(48000, 2)
        val raw = ShortArray(8192) { (it * 55).toShort() }
        assertArrayEquals(raw, render(eq, raw, flat))
        val left = tone(0, 12000)
        val stereo = ShortArray(left.size * 2) { if (it % 2 == 0) left[it / 2] else 0 }
        val result = render(eq, stereo, listOf(0, 0, -1200, 0, 0))
        assertTrue(result.indices.all { it % 2 == 0 || result[it].toInt() == 0 })
        val tail = ShortArray(4800) { result[it * 2 + 14400] }
        assertEquals(.251, rms(tail) / rms(left), .012)
        val restored = render(eq, stereo, flat)
        assertArrayEquals(stereo.copyOfRange(4000, stereo.size), restored.copyOfRange(4000, restored.size))
    }

    @Test fun reversingAndDisablingMidRampKeepsAdjacentSamplesContinuous() {
        val eq = SmoothEqualizer(48000, 1)
        val curves = listOf(flat, listOf(0, 0, -1500, 0, 0), List(5) { 1500 }, listOf(1500, 0, -1400, 50, 0))
        var cursor = 0
        var last = 0
        var maxStep = 0
        repeat(140) { index ->
            val count = 123 + (index * 73 % 1390)
            val signal = tone(cursor, count)
            val output = render(eq, signal, curves[index % curves.size])
            cursor += count
            for (sample in output) {
                maxStep = maxOf(maxStep, abs(sample - last))
                last = sample.toInt()
            }
            assertTrue("Silenced block $index", rms(output) > 30)
        }
        assertTrue("Transient step $maxStep", maxStep < 2100)
    }

    @Test fun inaudibleBandAboveNyquistMustNotReduceTheGainOfOtherBands() {
        val raw = tone(0, 4000, rate = 8000)
        assertArrayEquals(raw, render(SmoothEqualizer(8000, 1), raw, listOf(0, 0, 0, 0, 1500)))
    }

    @Test fun boostedPeaksStayBoundedAcrossOutputRatesAndNeverWrap() {
        for (rate in listOf(8000, 44100, 48000, 96000, 192000)) {
            val eq = SmoothEqualizer(rate, 1)
            val gain = List(5) { 1500 }
            val out = render(eq, ShortArray(rate / 4) { if (it % 32 < 16) 32767 else -32768 }, gain)
            assertTrue("No output at $rate", rms(out) > 1000)
            assertTrue(out.all { abs(it.toInt()) < 32767 })
        }
    }
}
