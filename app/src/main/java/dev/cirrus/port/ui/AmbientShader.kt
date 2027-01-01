package dev.cirrus.port.ui

import kotlin.math.PI
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Oklab colours and the math behind Cirrus' four-colour "Isolation" ambient background.
 *
 * The moving field is a software port of the original Windows/Cirrus Isolation shader
 * (originally adapted from Storyteller-Studios/Isolation). It is rendered at a low internal
 * resolution and smoothly upscaled, so it works on every supported Android version without
 * requiring Android 13's AGSL runtime shader API.
 */
data class OklabColor(val l: Float, val a: Float, val b: Float)

internal val DefaultAmbientPalette: List<OklabColor> = listOf(
    oklabForArgb(0xFF16233A.toInt()),
    oklabForArgb(0xFF294E79.toInt()),
    oklabForArgb(0xFF5C2D71.toInt()),
    oklabForArgb(0xFF16545E.toInt()),
)

internal fun oklabForArgb(argb: Int): OklabColor = srgbToOklab(
    ((argb shr 16) and 0xFF) / 255f,
    ((argb shr 8) and 0xFF) / 255f,
    (argb and 0xFF) / 255f,
)

internal fun srgbToOklab(r: Float, g: Float, b: Float): OklabColor {
    fun linear(c: Float): Float = if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
    val lr = linear(r)
    val lg = linear(g)
    val lb = linear(b)
    val l = 0.4122214708f * lr + 0.5363325363f * lg + 0.0514459929f * lb
    val m = 0.2119034982f * lr + 0.6806995451f * lg + 0.1073969566f * lb
    val s = 0.0883024619f * lr + 0.2817188376f * lg + 0.6299787005f * lb
    val l_ = cbrt(l.coerceAtLeast(0f).toDouble()).toFloat()
    val m_ = cbrt(m.coerceAtLeast(0f).toDouble()).toFloat()
    val s_ = cbrt(s.coerceAtLeast(0f).toDouble()).toFloat()
    return OklabColor(
        l = 0.2104542553f * l_ + 0.7936177850f * m_ - 0.0040720468f * s_,
        a = 1.9779984951f * l_ - 2.4285922050f * m_ + 0.4505937099f * s_,
        b = 0.0259040371f * l_ + 0.7827717662f * m_ - 0.8086757660f * s_,
    )
}

private val Permutations4: Array<IntArray> = arrayOf(
    intArrayOf(0, 1, 2, 3), intArrayOf(0, 1, 3, 2), intArrayOf(0, 2, 1, 3), intArrayOf(0, 2, 3, 1),
    intArrayOf(0, 3, 1, 2), intArrayOf(0, 3, 2, 1), intArrayOf(1, 0, 2, 3), intArrayOf(1, 0, 3, 2),
    intArrayOf(1, 2, 0, 3), intArrayOf(1, 2, 3, 0), intArrayOf(1, 3, 0, 2), intArrayOf(1, 3, 2, 0),
    intArrayOf(2, 0, 1, 3), intArrayOf(2, 0, 3, 1), intArrayOf(2, 1, 0, 3), intArrayOf(2, 1, 3, 0),
    intArrayOf(2, 3, 0, 1), intArrayOf(2, 3, 1, 0), intArrayOf(3, 0, 1, 2), intArrayOf(3, 0, 2, 1),
    intArrayOf(3, 1, 0, 2), intArrayOf(3, 1, 2, 0), intArrayOf(3, 2, 0, 1), intArrayOf(3, 2, 1, 0),
)

/** Reorders a new palette so its colours travel to the nearest existing colour instead of jumping. */
internal fun bestAmbientOrder(candidates: List<OklabColor>, current: Array<FloatArray>): List<OklabColor> {
    if (candidates.size != 4) return candidates
    var best = candidates
    var bestDistance = Float.POSITIVE_INFINITY
    for (permutation in Permutations4) {
        var distance = 0f
        for (i in 0 until 4) {
            val c = current[i]
            val p = candidates[permutation[i]]
            val dl = c[0] - p.l
            val da = c[1] - p.a
            val db = c[2] - p.b
            distance += dl * dl + da * da + db * db
        }
        if (distance < bestDistance) {
            bestDistance = distance
            best = permutation.map { candidates[it] }
        }
    }
    return best
}

/** Deterministic k-means clustering in Oklab, equivalent to the macOS ArtworkPalette helper. */
internal fun extractPalette(samples: List<OklabColor>, count: Int = 4): List<OklabColor>? {
    if (samples.size < count || count <= 0) return null
    val meanL = samples.sumOf { it.l.toDouble() }.toFloat() / samples.size
    val meanA = samples.sumOf { it.a.toDouble() }.toFloat() / samples.size
    val meanB = samples.sumOf { it.b.toDouble() }.toFloat() / samples.size
    var first = samples[0]
    var firstDist = Float.POSITIVE_INFINITY
    for (s in samples) {
        val d = sqDist(s, meanL, meanA, meanB)
        if (d < firstDist) {
            firstDist = d
            first = s
        }
    }
    val centroids = ArrayList<OklabColor>(count)
    centroids.add(first)
    while (centroids.size < count) {
        var farthest = samples[0]
        var farthestDistance = -1f
        for (s in samples) {
            var nearest = Float.POSITIVE_INFINITY
            for (c in centroids) nearest = minOf(nearest, sqDist(s, c.l, c.a, c.b))
            if (nearest > farthestDistance) {
                farthestDistance = nearest
                farthest = s
            }
        }
        centroids.add(farthest)
    }
    val assignments = IntArray(samples.size)
    for (iteration in 0 until 10) {
        var changed = false
        val sumL = FloatArray(count)
        val sumA = FloatArray(count)
        val sumB = FloatArray(count)
        val weights = IntArray(count)
        for (i in samples.indices) {
            val s = samples[i]
            var nearestIndex = 0
            var nearestDistance = Float.POSITIVE_INFINITY
            for (c in 0 until count) {
                val centroid = centroids[c]
                val d = sqDist(s, centroid.l, centroid.a, centroid.b)
                if (d < nearestDistance) {
                    nearestDistance = d
                    nearestIndex = c
                }
            }
            if (assignments[i] != nearestIndex) {
                assignments[i] = nearestIndex
                changed = true
            }
            sumL[nearestIndex] += s.l
            sumA[nearestIndex] += s.a
            sumB[nearestIndex] += s.b
            weights[nearestIndex] += 1
        }
        for (c in 0 until count) {
            if (weights[c] > 0) {
                centroids[c] = OklabColor(sumL[c] / weights[c], sumA[c] / weights[c], sumB[c] / weights[c])
            }
        }
        if (!changed) break
    }
    return centroids
}

private fun sqDist(c: OklabColor, l: Float, a: Float, b: Float): Float {
    val dl = c.l - l
    val da = c.a - a
    val db = c.b - b
    return dl * dl + da * da + db * db
}

private const val DegToRad = (PI / 180.0).toFloat()

private fun frac(value: Float): Float = value - floor(value)

private fun hashComponent(x: Float, y: Float, p: Float, q: Float): Float =
    frac(sin(x * p + y * q) * 43758.5453f)

/** All pixels share the same time coordinate and tx * ty lies in [-.25, .25].
 * The two noise cells therefore need only six gradients for an entire frame. */
private class WaveNoise(x: Float) {
    private val ix = floor(x)
    private val fx = x - ix
    private val ux = fx * fx * (3f - 2f * fx)
    private val horizontal = FloatArray(6)
    private val vertical = FloatArray(6)

    init {
        for (i in 0..5) {
            val column = i % 2
            val row = (i / 2 - 1).toFloat()
            val hx = hashComponent(ix + column, row, 2127.1f, 81.17f)
            val hy = hashComponent(ix + column, row, 1269.5f, 283.37f)
            horizontal[i] = (-1f + 2f * hx) * (fx - column)
            vertical[i] = -1f + 2f * hy
        }
    }

    private fun row(index: Int, dy: Float): Float {
        val left = horizontal[index] + vertical[index] * dy
        val right = horizontal[index + 1] + vertical[index + 1] * dy
        return mix(left, right, ux)
    }

    fun sample(y: Float): Float {
        val first = if (y < 0f) 0 else 2
        val fy = if (y < 0f) y + 1f else y
        val uy = fy * fy * (3f - 2f * fy)
        return 0.5f + 0.5f * mix(row(first, fy), row(first + 2, fy - 1f), uy)
    }
}

private fun hermite(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private fun mix(a: Float, b: Float, t: Float): Float = a + (b - a) * t

private fun linearToSrgb(value: Float): Float =
    if (value <= 0.0031308f) 12.92f * value
    else 1.055f * max(value, 0f).pow(1f / 2.4f) - 0.055f

/** `Resources/Isolation.cs` ScreenSpaceDither + RemapTri (enableDithering = true). */
internal fun screenSpaceDither(x: Float, y: Float, time: Float, output: FloatArray = FloatArray(3)): FloatArray {
    val dotValue = 131f * (x + time) + 312f * (y + time)
    fun remapTri(v: Float): Float {
        val orig = v * 2f - 1f
        val s = if (orig > 0f) 1f else if (orig < 0f) -1f else 0f
        return s * kotlin.math.sqrt(kotlin.math.abs(orig)) - s
    }
    output[0] = remapTri(frac(dotValue / 103f)) / 255f
    output[1] = remapTri(frac(dotValue / 71f)) / 255f
    output[2] = remapTri(frac(dotValue / 97f)) / 255f
    return output
}

internal fun oklabToArgb(l: Float, a: Float, b: Float, dither: FloatArray? = null): Int {
    val l_ = l + 0.3963377774f * a + 0.2158037573f * b
    val m_ = l - 0.1055613458f * a - 0.0638541728f * b
    val s_ = l - 0.0894841775f * a - 1.2914855480f * b
    val ll = l_ * l_ * l_
    val mm = m_ * m_ * m_
    val ss = s_ * s_ * s_
    val r = +4.0767416621f * ll - 3.3077115913f * mm + 0.2309699292f * ss
    val g = -1.2684380046f * ll + 2.6097574011f * mm - 0.3413193965f * ss
    val bb = -0.0041960863f * ll - 0.7034186147f * mm + 1.7076147010f * ss
    val red = ((linearToSrgb(r) + (dither?.get(0) ?: 0f)).coerceIn(0f, 1f) * 255f).roundToInt()
    val green = ((linearToSrgb(g) + (dither?.get(1) ?: 0f)).coerceIn(0f, 1f) * 255f).roundToInt()
    val blue = ((linearToSrgb(bb) + (dither?.get(2) ?: 0f)).coerceIn(0f, 1f) * 255f).roundToInt()
    return (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
}

/**
 * Evaluates the flowing four-colour field for one frame. Each colour is an Oklab triplet.
 * This is deliberately side-effect free so it can be unit-tested on the JVM.
 */
internal fun renderIsolationFrame(
    colors: Array<FloatArray>,
    time: Float,
    width: Int,
    height: Int,
    pixels: IntArray = IntArray(width * height),
): IntArray {
    val dither = FloatArray(3)
    val cosMinus5 = cos(-5f * DegToRad)
    val sinMinus5 = sin(-5f * DegToRad)
    val c0 = colors[0]
    val c1 = colors[1]
    val c2 = colors[2]
    val c3 = colors[3]
    val speed = time * 0.75f
    val noise = WaveNoise(time * 0.1f)
    for (y in 0 until height) {
        val v = (y + 0.5f) / height
        for (x in 0 until width) {
            val u = (x + 0.5f) / width
            var tx = u - 0.5f
            var ty = v - 0.5f
            val degree = noise.sample(tx * ty)
            val angle = ((degree - 0.5f) * 720f + 180f) * DegToRad
            val ca = cos(angle)
            val sa = sin(angle)
            val rx = tx * ca - ty * sa
            val ry = tx * sa + ty * ca
            tx = rx + sin(ry * 5f + speed) / 25f
            ty = ry + sin(tx * 5f * 1.5f + speed) / 12.5f

            val rotatedX = tx * cosMinus5 - ty * sinMinus5
            val w1 = hermite(-0.3f, 0.2f, rotatedX)
            val w2 = hermite(0.5f, -0.3f, ty)

            val l1 = mix(c0[0], c1[0], w1)
            val a1 = mix(c0[1], c1[1], w1)
            val b1 = mix(c0[2], c1[2], w1)
            val l2 = mix(c2[0], c3[0], w1)
            val a2 = mix(c2[1], c3[1], w1)
            val b2 = mix(c2[2], c3[2], w1)
            val l = mix(l1, l2, w2)
            val a = mix(a1, a2, w2)
            val b = mix(b1, b2, w2)
            pixels[y * width + x] = oklabToArgb(l, a, b, screenSpaceDither(x + 0.5f, y + 0.5f, time, dither))
        }
    }
    return pixels
}

/** Smoothly interpolates between Oklab colours using the same exponential ease as the original. */
internal fun stepAmbientColor(from: FloatArray, to: FloatArray, factor: Float, out: FloatArray) {
    out[0] = mix(from[0], to[0], factor)
    out[1] = mix(from[1], to[1], factor)
    out[2] = mix(from[2], to[2], factor)
}

internal fun ambientTransitionFactor(elapsedSeconds: Float): Float = 1f - exp(-4.5f * elapsedSeconds)
