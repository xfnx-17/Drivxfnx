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
    /** Brighter than this never comes out, so the sheet's text stays readable over a white album cover. */
    const val MAX_LEVEL = 45

    /** A blurred, dimmed copy of [home], or null when it can't be drawn (then the sheet has only its dark layer). */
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

    /** [cover]'s colours for the whole screen: the same few pixels as the song card's, smoothed and dimmed. */
    fun ambient(cover: Bitmap): Bitmap {
        val few = Bitmap.createScaledBitmap(cover, 6, 6, true)
        val out = Bitmap.createScaledBitmap(few, AMBIENT, AMBIENT, true).copy(Bitmap.Config.ARGB_8888, true)
        val px = IntArray(AMBIENT * AMBIENT)
        out.getPixels(px, 0, AMBIENT, 0, 0, AMBIENT, AMBIENT)
        soften(px, AMBIENT, AMBIENT, radius = 3)
        out.setPixels(px, 0, AMBIENT, 0, 0, AMBIENT, AMBIENT)
        return out
    }

    /** Blurs [px] in place (three box passes), then holds the brightness under [MAX_LEVEL]. */
    fun soften(px: IntArray, w: Int, h: Int, radius: Int = RADIUS) {
        val tmp = IntArray(px.size)
        repeat(3) {
            boxPass(px, tmp, w, h, radius)
            boxPass(tmp, px, h, w, radius)
        }
        for (i in px.indices) px[i] = dim(px[i])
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

    /** Dark colours barely change, bright ones flatten out below [MAX_LEVEL]; the hue stays. */
    fun dim(color: Int): Int {
        val r = color shr 16 and 0xFF; val g = color shr 8 and 0xFF; val b = color and 0xFF
        val top = maxOf(r, g, b)
        if (top == 0) return color
        // Reaches exactly MAX_LEVEL at 255.
        val knee = 255f * MAX_LEVEL / (255f - MAX_LEVEL)
        val k = knee / (top + knee)
        return (color and (0xFF shl 24)) or ((r * k).toInt() shl 16) or ((g * k).toInt() shl 8) or (b * k).toInt()
    }
}
