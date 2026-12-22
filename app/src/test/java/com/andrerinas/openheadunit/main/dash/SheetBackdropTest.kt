package com.andrerinas.openheadunit.main.dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SheetBackdropTest {

    private fun level(c: Int) = c and 0xFF

    private fun gray(v: Int) = (0xFF shl 24) or (v * 0x010101)

    @Test fun onlyWhatIsTooBrightIsHeldDown() {
        for (v in 0..SheetBackdrop.MAX_LEVEL) assertEquals(gray(v), SheetBackdrop.guard(gray(v)))
        for (v in SheetBackdrop.MAX_LEVEL..255) assertTrue(level(SheetBackdrop.guard(gray(v))) <= SheetBackdrop.MAX_LEVEL)
    }

    @Test fun strongColoursKeepMoreThanWhite() {
        val red = SheetBackdrop.guard(0xFFFF0000.toInt()) shr 16 and 0xFF
        assertTrue("red is $red", red > SheetBackdrop.MAX_LEVEL * 3 / 2)
    }

    @Test fun darkenedLikeTheDemo() {
        // 45% of it is left, over #0A0A0A.
        assertEquals(120, level(SheetBackdrop.darken(-1)), 1)
        assertEquals(5, level(SheetBackdrop.darken(gray(0))), 1)
    }

    private fun assertEquals(want: Int, got: Int, within: Int) = assertTrue("$got, not $want", got in want - within..want + within)

    @Test fun aFlatImageStaysFlatOnANonSquareCopy() {
        val px = IntArray(40 * 17) { 0xFF101010.toInt() }
        SheetBackdrop.soften(px, 40, 17)
        assertEquals(1, px.toSet().size)
    }

    @Test fun aSharpEdgeIsSpreadBothWays() {
        val w = 40; val h = 30
        fun blurred(white: (Int, Int) -> Boolean) = IntArray(w * h) { if (white(it % w, it / w)) -1 else 0xFF000000.toInt() }
            .also { SheetBackdrop.soften(it, w, h) }
        val across = blurred { x, _ -> x >= w / 2 }
        assertTrue(level(across[w / 2 - 3]) > 0)
        assertTrue(level(across[0]) < level(across[w / 2]) && level(across[w / 2]) < level(across[w - 1]))
        val down = blurred { _, y -> y >= h / 2 }
        assertTrue(level(down[0]) < level(down[(h / 2) * w]) && level(down[(h / 2) * w]) < level(down[(h - 1) * w]))
    }
}
