package com.andrerinas.openheadunit.main.dash

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import com.andrerinas.openheadunit.utils.AppLog

/**
 * Drivxfnx: the blurred pictures behind glass. Home's album colours, made once per song, and the
 * still copy of Home behind the quick settings sheet, taken once per opening from a quarter-size
 * image. The pixel work is pure, so it is unit tested.
 */
object SheetBackdrop {

    private const val SCALE = 4
    /** In copy pixels, three passes: about 24 px on screen per pass. */
    private const val RADIUS = 6
    private const val AMBIENT = 48
    /** The brightest gray let through: more, and text on the glass drops below 4.5:1 (GlassContrastTest). */
    const val MAX_LEVEL = 46

    /** A blurred copy of [home], for under the dark layer, or null when it can't be drawn (then the sheet has only its dark layer). */
    fun capture(home: View): Bitmap? {
        val w = home.width / SCALE
        val h = home.height / SCALE
        if (w <= 0 || h <= 0) return null
        return try {
            val copy = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(copy)
            canvas.scale(w / home.width.toFloat(), h / home.height.toFloat())
            home.draw(canvas)
            val px = IntArray(w * h)
            copy.getPixels(px, 0, w, 0, 0, w, h)
            soften(px, w, h)
            for (i in px.indices) px[i] = guard(px[i])
            copy.setPixels(px, 0, w, 0, 0, w, h)
            copy
        } catch (e: RuntimeException) {
            // For example a hardware bitmap, which a software canvas refuses.
            AppLog.w("Dashboard: no blurred copy for quick settings: ${e.message}")
            null
        } catch (e: OutOfMemoryError) {
            AppLog.w("Dashboard: no memory for the quick settings blur")
            null
        }
    }

    /** [cover]'s colours for the whole screen: the same few pixels as the song card's, smoothed and darkened. */
    fun ambient(cover: Bitmap): Bitmap {
        val few = Bitmap.createScaledBitmap(cover, 6, 6, true)
        val out = Bitmap.createScaledBitmap(few, AMBIENT, AMBIENT, true).copy(Bitmap.Config.ARGB_8888, true)
        val px = IntArray(AMBIENT * AMBIENT)
        out.getPixels(px, 0, AMBIENT, 0, 0, AMBIENT, AMBIENT)
        soften(px, AMBIENT, AMBIENT, radius = 3)
        for (i in px.indices) px[i] = guard(darken(px[i]))
        out.setPixels(px, 0, AMBIENT, 0, 0, AMBIENT, AMBIENT)
        return out
    }

    /** Blurs [px] in place (three box passes). */
    fun soften(px: IntArray, w: Int, h: Int, radius: Int = RADIUS) {
        val tmp = IntArray(px.size)
        repeat(3) {
            boxPass(px, tmp, w, h, radius)
            boxPass(tmp, px, h, w, radius)
        }
    }

    /** One horizontal pass, written transposed, so running it twice blurs both ways. */
    private fun boxPass(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int) {
        val n = 2 * radius + 1
        for (y in 0 until h) {
            val row = y * w
            var r = 0; var g = 0; var b = 0
            for (k in -radius..radius) {
                val c = src[row + k.coerceIn(0, w - 1)]
                r += c shr 16 and 0xFF; g += c shr 8 and 0xFF; b += c and 0xFF
            }
            for (x in 0 until w) {
                dst[x * h + y] = (0xFF shl 24) or (r / n shl 16) or (g / n shl 8) or (b / n)
                val add = src[row + (x + radius + 1).coerceAtMost(w - 1)]
                val sub = src[row + (x - radius).coerceAtLeast(0)]
                r += (add shr 16 and 0xFF) - (sub shr 16 and 0xFF)
                g += (add shr 8 and 0xFF) - (sub shr 8 and 0xFF)
                b += (add and 0xFF) - (sub and 0xFF)
            }
        }
    }

    /** The dark layer of the demo's Control Center, [DashTokens.SHEET_SCRIM], laid over [color]. */
    fun darken(color: Int): Int {
        val a = DashTokens.SHEET_SCRIM ushr 24
        fun mix(shift: Int) = ((color shr shift and 0xFF) * (255 - a) + (DashTokens.SHEET_SCRIM shr shift and 0xFF) * a) / 255
        return (0xFF shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
    }

    /**
     * [color] as it is, unless it looks brighter than a [MAX_LEVEL] gray: then darker in the same hue.
     * Brightness is counted as the eye sees it, so strong reds and blues keep more than whites do.
     */
    fun guard(color: Int): Int {
        val r = color shr 16 and 0xFF; val g = color shr 8 and 0xFF; val b = color and 0xFF
        val light = 0.2126 * LINEAR[r] + 0.7152 * LINEAR[g] + 0.0722 * LINEAR[b]
        if (light <= LINEAR[MAX_LEVEL] + 1e-9) return color
        // Light falls faster than this power of the level, so the result is never too bright.
        val k = Math.pow(LINEAR[MAX_LEVEL] / light, 1 / 1.8)
        return (color and (0xFF shl 24)) or ((r * k).toInt() shl 16) or ((g * k).toInt() shl 8) or (b * k).toInt()
    }

    /** sRGB level to light. */
    private val LINEAR = DoubleArray(256) { (it / 255.0).let { v -> if (v <= 0.03928) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4) } }
}
