package com.andrerinas.openheadunit.main.dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackdropPixelsTest {

    private val w = 64
    private val h = 40
    private fun red(c: Int) = c shr 16 and 0xFF
    private fun blue(c: Int) = c and 0xFF
    private fun light(c: Int) = BackdropPixels.light(red(c).toFloat(), (c shr 8 and 0xFF).toFloat(), blue(c).toFloat())
    private fun cover(at: (Int, Int) -> Int) = BackdropPixels.fromCover(IntArray(w * h) { at(it % w, it / w) }, w, h)

    @Test fun neverBrighterThanTextAllows() {
        for (night in listOf(false, true)) for (c in listOf(-1, 0xFFFFFF00.toInt(), 0xFF00FFFF.toInt(), 0xFFFF0000.toInt())) {
            // One level more for the noise.
            val top = BackdropPixels.maxLevel(night) + 2f
            val px = BackdropPixels.finish(cover { x, _ -> if (x < w / 2) c else 0xFF000000.toInt() }, night, 160, 100)
            assertTrue("%08X".format(c), px.all { light(it) <= BackdropPixels.light(top, top, top) })
        }
    }

    @Test fun aDarkCoverGetsOnlyTheStartingLayer() {
        val p = BackdropPixels.Planes(1, 1).apply { for (k in 0..2) c[k][0] = 60f }
        BackdropPixels.darken(p, night = false)
        assertEquals(60 * 0.6f + 10 * 0.4f, p.c[0][0], 0.01f)
    }

    @Test fun nightIsDarker() {
        fun sum(night: Boolean) = BackdropPixels.finish(BackdropPixels.spots(w, h), night, 160, 100).sumOf { red(it) + blue(it) }
        assertTrue(sum(true) < sum(false))
    }

    @Test fun coloursStayButPicturesDoNot() {
        val halves = BackdropPixels.finish(cover { x, _ -> if (x < w / 2) 0xFFC02020.toInt() else 0xFF2020C0.toInt() }, false, 160, 100)
        val left = halves[50 * 160 + 5]; val right = halves[50 * 160 + 154]
        assertTrue(red(left) > 2 * blue(left) && blue(right) > 2 * red(right))
        // Fine stripes are gone.
        val stripes = BackdropPixels.finish(cover { x, _ -> if (x % 4 < 2) -1 else 0xFF000000.toInt() }, false, 160, 100)
        val middle = (50 until 110).map { x -> red(stripes[50 * 160 + x]) }
        assertTrue("${middle.min()}..${middle.max()}", middle.max() - middle.min() <= 6)
    }

    @Test fun spotsShowTealBlueAndOrange() {
        val px = BackdropPixels.finish(BackdropPixels.spots(w, h), false, 160, 100)
        val teal = px[10 * 160 + 15]; val blue = px[95 * 160 + 98]; val orange = px[6 * 160 + 155]
        assertTrue((teal shr 8 and 0xFF) > red(teal))
        assertTrue(blue(blue) > red(blue))
        assertTrue(red(orange) > blue(orange))
    }
}
