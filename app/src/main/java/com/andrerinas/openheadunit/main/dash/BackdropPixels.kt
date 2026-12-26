package com.andrerinas.openheadunit.main.dash

import com.andrerinas.openheadunit.utils.RustCore
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * Drivxfnx: the pixel work of [Backdrop]. Pure, so it is unit tested.
 *
 * Everything stays in floats until the last step, where a little noise is added before rounding:
 * dark, slow gradients rounded to 8 bits earlier would show as bands.
 */
object BackdropPixels {

    /** Longest side of the small picture the heavy blur works on. */
    const val GRID = 64
    private const val SATURATION = 1.4f
    /** The dark layer starts here and goes only as far as the text on the glass needs. */
    private const val DARK_DAY = 0.40f
    private const val DARK_NIGHT = 0.65f
    /** #0A0A0A */
    private const val BLACK = 10f

    /** The brightest gray let through: more, and text on the glass drops below 4.5:1 (GlassContrastTest). */
    fun maxLevel(night: Boolean) = if (night) 42 else 57

    /** Red, green and blue planes, 0..255. */
    class Planes(val w: Int, val h: Int) {
        val c = Array(3) { FloatArray(w * h) }
    }

    /** [px] is a [w] x [h] picture of the cover. */
    fun fromCover(px: IntArray, w: Int, h: Int): Planes {
        val out = Planes(w, h)
        for (i in 0 until w * h) for (k in 0..2) out.c[k][i] = (px[i] shr (16 - 8 * k) and 0xFF).toFloat()
        // Two fifths of the short side, spread three times: colours stay, shapes don't.
        blur(out, max(2, min(w, h) / 6), 3)
        return out
    }

    /** No cover: soft spots of teal, blue and the logo's orange on a dark base. */
    fun spots(w: Int, h: Int): Planes {
        val out = Planes(w, h)
        val spots = listOf(
            Spot(0.12f, 0.15f, 0.42f, 0x14A098), Spot(0.62f, 0.95f, 0.50f, 0x2456D6), Spot(0.98f, 0.08f, 0.40f, 0xFF6B2C),
        )
        val side = max(w, h).toFloat()
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            for (k in 0..2) {
                var v = 14f
                for (s in spots) {
                    val dx = (x + 0.5f - s.x * w) / side; val dy = (y + 0.5f - s.y * h) / side
                    val a = exp(-(dx * dx + dy * dy) / (s.r * s.r * 0.5f))
                    v += ((s.rgb shr (16 - 8 * k) and 0xFF) - v) * a
                }
                out.c[k][i] = v
            }
        }
        return out
    }

    private class Spot(val x: Float, val y: Float, val r: Float, val rgb: Int)

    /** The finished picture, [outW] x [outH] opaque pixels. */
    fun finish(p: Planes, night: Boolean, outW: Int, outH: Int): IntArray {
        saturate(p)
        darken(p, night)
        // The scaling leaves faint creases where the small pixels met: a blur this wide takes them away.
        val radius = max(1, max(outW, outH) / GRID / 2)
        return RustCore.enlarge(p.c, p.w, p.h, outW, outH, radius) ?: enlarge(p, outW, outH, radius)
    }

    /** What picture.rs does too, with the same result (RustParityTest): change both. */
    internal fun enlarge(p: Planes, outW: Int, outH: Int, radius: Int): IntArray {
        val big = scale(p, outW, outH)
        blur(big, radius, 2)
        return dither(big)
    }

    private fun saturate(p: Planes) {
        val (r, g, b) = p.c
        for (i in r.indices) {
            val l = 0.2126f * r[i] + 0.7152f * g[i] + 0.0722f * b[i]
            for (c in p.c) c[i] = (l + (c[i] - l) * SATURATION).coerceIn(0f, 255f)
        }
    }

    /** One even dark layer for the whole picture, as strong as its brightest spot needs. */
    fun darken(p: Planes, night: Boolean) {
        val (r, g, b) = p.c
        var top = 0
        for (i in r.indices) if (light(r[i], g[i], b[i]) > light(r[top], g[top], b[top])) top = i
        val limit = light(maxLevel(night).toFloat())
        var a = if (night) DARK_NIGHT else DARK_DAY
        fun under(v: Float) = v + (BLACK - v) * a
        while (a < 1f && light(under(r[top]), under(g[top]), under(b[top])) > limit) a += 0.01f
        a = min(a, 1f)
        for (c in p.c) for (i in c.indices) c[i] = under(c[i])
    }

    private fun light(v: Float): Double = (v / 255.0).let { if (it <= 0.03928) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) }

    /** Relative luminance, as the contrast formula counts it. */
    fun light(r: Float, g: Float, b: Float): Double = 0.2126 * light(r) + 0.7152 * light(g) + 0.0722 * light(b)

    private fun scale(p: Planes, w: Int, h: Int): Planes {
        val out = Planes(w, h)
        for (y in 0 until h) {
            val sy = ((y + 0.5f) * p.h / h - 0.5f).coerceIn(0f, p.h - 1f)
            val y0 = sy.toInt(); val y1 = min(y0 + 1, p.h - 1); val fy = sy - y0
            for (x in 0 until w) {
                val sx = ((x + 0.5f) * p.w / w - 0.5f).coerceIn(0f, p.w - 1f)
                val x0 = sx.toInt(); val x1 = min(x0 + 1, p.w - 1); val fx = sx - x0
                for (k in 0..2) {
                    val c = p.c[k]
                    val a = c[y0 * p.w + x0] + (c[y0 * p.w + x1] - c[y0 * p.w + x0]) * fx
                    val b = c[y1 * p.w + x0] + (c[y1 * p.w + x1] - c[y1 * p.w + x0]) * fx
                    out.c[k][y * w + x] = a + (b - a) * fy
                }
            }
        }
        return out
    }

    fun blur(p: Planes, radius: Int, passes: Int) {
        val tmp = FloatArray(p.w * p.h)
        for (c in p.c) repeat(passes) {
            boxPass(c, tmp, p.w, p.h, radius)
            boxPass(tmp, c, p.h, p.w, radius)
        }
    }

    /** One horizontal box pass, written transposed, so running it twice blurs both ways. */
    private fun boxPass(src: FloatArray, dst: FloatArray, w: Int, h: Int, radius: Int) {
        val n = 2 * radius + 1
        for (y in 0 until h) {
            val row = y * w
            var sum = 0.0
            for (k in -radius..radius) sum += src[row + k.coerceIn(0, w - 1)]
            for (x in 0 until w) {
                dst[x * h + y] = (sum / n).toFloat()
                sum += src[row + (x + radius + 1).coerceAtMost(w - 1)] - src[row + (x - radius).coerceAtLeast(0)]
            }
        }
    }

    /** Rounds to 8 bits with up to one level of noise, the same every time. */
    private fun dither(p: Planes): IntArray {
        val out = IntArray(p.w * p.h)
        var seed = 0x2545F491
        fun noise(): Float {
            seed = seed xor (seed shl 13); seed = seed xor (seed ushr 17); seed = seed xor (seed shl 5)
            return (seed and 0xFFFF) / 65536f + (seed ushr 16) / 65536f - 1f
        }
        for (i in out.indices) {
            var v = 0xFF
            for (k in 0..2) v = (v shl 8) or (p.c[k][i] + 0.5f + noise()).toInt().coerceIn(0, 255)
            out[i] = v
        }
        return out
    }
}
