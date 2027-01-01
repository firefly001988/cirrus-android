package dev.cirrus.port.player

import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

internal val EQ_FREQUENCIES = listOf(60, 230, 910, 3600, 14000)

/**
 * Five peaking filters on decoded PCM. Audio-thread state stays here; the UI
 * publishes only whole, immutable gain snapshots in millibels. No platform
 * effect is attached/detached when adjusting a band or closing the panel.
 */
internal class SmoothEqualizer(sampleRate: Int, private val channels: Int) {
    private val bands = EQ_FREQUENCIES.map { Peak(it, sampleRate, channels) }.toTypedArray()
    private val validBands = EQ_FREQUENCIES.count { it * 2 < sampleRate }
    private val rampLength = (sampleRate * .04).roundToInt().coerceAtLeast(1)
    private var last: List<Int>? = null
    private var remaining = 0
    private var wet = 0.0
    private var gain = 1.0
    private var targetWet = 0.0
    private var targetGain = 1.0
    private var wetStep = 0.0
    private var gainStep = 0.0

    private fun setTarget(levels: List<Int>) {
        val first = last == null
        last = levels
        var active = false
        var peak = 0
        for (i in 0 until validBands) {
            active = active || levels[i] != 0
            peak = maxOf(peak, levels[i])
        }
        targetWet = if (active) 1.0 else 0.0
        // Reserve headroom for boosts. The soft knee below catches peaks
        // where neighbouring bands overlap, without wrapping a PCM sample.
        targetGain = 10.0.pow(-peak / 2000.0)
        remaining = if (first) 0 else rampLength
        for (i in bands.indices) bands[i].target(levels[i], remaining)
        if (first) {
            wet = targetWet
            gain = targetGain
        } else {
            wetStep = (targetWet - wet) / remaining
            gainStep = (targetGain - gain) / remaining
        }
    }

    fun process(input: ByteBuffer, output: ByteBuffer, levels: List<Int>) {
        if (last !== levels) {
            if (last != levels) setTarget(levels) else last = levels
        }
        if (remaining == 0 && wet == 0.0) {
            output.put(input)
            return
        }
        while (input.remaining() >= 2 * channels) {
            if (remaining > 0) {
                --remaining
                for (band in bands) band.advance(remaining == 0)
                wet = if (remaining == 0) targetWet else wet + wetStep
                gain = if (remaining == 0) targetGain else gain + gainStep
                if (remaining == 0 && wet == 0.0) {
                    for (band in bands) band.clear()
                    output.put(input)
                    return
                }
            }
            for (channel in 0 until channels) {
                val dry = input.short / 32768.0
                var sample = dry
                for (band in bands) sample = band.process(sample, channel)
                val limited = limit(sample * gain)
                val value = (dry + wet * (limited - dry)) * 32768.0
                output.putShort(value.roundToInt().coerceIn(-32768, 32767).toShort())
            }
        }
        // Media3 supplies whole frames. Keep a malformed tail byte-exact.
        if (input.hasRemaining()) output.put(input)
    }

    private fun limit(x: Double): Double {
        val over = abs(x) - .94
        if (over <= 0.0) return x
        val magnitude = .94 + .06 * over / (.06 + over)
        return if (x < 0.0) -magnitude else magnitude
    }

    /** Transposed direct form II with a separate two-sample history per
     * channel. Interpolate normalised coefficients from the current position
     * even when the user reverses direction in the middle of a ramp. */
    private class Peak(frequency: Int, rate: Int, channels: Int) {
        private val omega = 2.0 * PI * frequency / rate
        private val alpha = if (omega < PI) sin(omega) / (2.0 * .8) else 0.0
        private val cosTerm = if (omega < PI) -2.0 * cos(omega) else 0.0
        private val z1 = DoubleArray(channels)
        private val z2 = DoubleArray(channels)
        private var b0 = 1.0
        private var b1 = 0.0
        private var b2 = 0.0
        private var a2 = 0.0
        private var endB0 = b0
        private var endB1 = b1
        private var endB2 = b2
        private var endA2 = a2
        private var db0 = 0.0
        private var db1 = 0.0
        private var db2 = 0.0
        private var da2 = 0.0

        fun target(millibels: Int, frames: Int) {
            if (alpha == 0.0) return
            val amplitude = 10.0.pow(millibels / 4000.0)
            val norm = 1.0 / (1.0 + alpha / amplitude)
            endB0 = (1.0 + alpha * amplitude) * norm
            endB1 = cosTerm * norm
            endB2 = (1.0 - alpha * amplitude) * norm
            endA2 = (1.0 - alpha / amplitude) * norm
            if (frames == 0) {
                advance(true)
            } else {
                db0 = (endB0 - b0) / frames
                db1 = (endB1 - b1) / frames
                db2 = (endB2 - b2) / frames
                da2 = (endA2 - a2) / frames
            }
        }

        fun advance(done: Boolean) {
            b0 = if (done) endB0 else b0 + db0
            b1 = if (done) endB1 else b1 + db1
            b2 = if (done) endB2 else b2 + db2
            a2 = if (done) endA2 else a2 + da2
        }

        fun process(x: Double, channel: Int): Double {
            val y = b0 * x + z1[channel]
            z1[channel] = b1 * (x - y) + z2[channel]
            z2[channel] = b2 * x - a2 * y
            return y
        }

        fun clear() {
            z1.fill(0.0)
            z2.fill(0.0)
        }
    }
}
