package com.andrerinas.openheadunit.main.dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SheetBackdropTest {

    private fun level(c: Int) = c and 0xFF

    @Test fun brightnessIsHeldDown() {
        assertTrue(level(SheetBackdrop.dim(-1)) in SheetBackdrop.MAX_LEVEL - 1..SheetBackdrop.MAX_LEVEL)
        assertEquals(0xFF000000.toInt(), SheetBackdrop.dim(0xFF000000.toInt()))
        // The page colour hardly moves.
        assertTrue(level(SheetBackdrop.dim(DashTokens.Day.bg)) >= 10)
        val levels = (0..255).map { level(SheetBackdrop.dim((0xFF shl 24) or (it * 0x010101))) }
        assertEquals(levels.sorted(), levels)
    }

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
