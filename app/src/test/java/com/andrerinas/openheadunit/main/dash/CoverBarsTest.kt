package com.andrerinas.openheadunit.main.dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class CoverBarsTest {

    private val w = 512
    private val random = Random(1)

    /** Rows of a square cover; every pixel is off by a little, as in a JPEG. */
    private fun rows(gray: (Int, Int) -> Int) = List(CoverBars.ROWS) { i ->
        val y = (2 * i + 1) * w / (2 * CoverBars.ROWS)
        IntArray(w) { x -> (gray(x, y) + random.nextInt(-3, 4)).coerceIn(0, 255) * 0x010101 or (0xFF shl 24) }
    }

    /** Something that differs from pixel to pixel and from row to row. */
    private fun picture(x: Int, y: Int) = 130 + (x * 7 + y * 13) % 120

    private fun assertCut(bar: Int, found: Int) = assertTrue("$found for $bar", found in bar..bar + w / 25)

    @Test fun aTallPictureBetweenBarsIsFound() {
        // 9:16, 3:4 and 4:5 in a square.
        for (bar in listOf(112, 64, 51)) {
            assertCut(bar, CoverBars.width(rows { x, y -> if (x < bar || x >= w - bar) 60 else picture(x, y) }))
        }
    }

    @Test fun barsMayGetDarkerDownwards() =
        assertCut(112, CoverBars.width(rows { x, y -> if (x < 112 || x >= w - 112) 90 - y / 8 else picture(x, y) }))

    @Test fun aPartOfThePictureMayHaveTheColourOfTheBars() =
        assertCut(112, CoverBars.width(rows { x, y -> if (x < 112 || x >= w - 112 || y in 200..300) 60 else picture(x, y) }))

    @Test fun otherCoversStayAsTheyAre() {
        fun none(what: String, gray: (Int, Int) -> Int) = assertEquals(what, 0, CoverBars.width(rows(gray)))
        none("a full picture") { x, y -> picture(x, y) }
        none("one colour") { _, _ -> 60 }
        none("a round figure on one colour") { x, y -> if ((x - 256) * (x - 256) + (y - 256) * (y - 256) < 160 * 160) picture(x, y) else 60 }
        none("a photo with a frame on all four sides") { x, y -> if (x in 90..421 && y in 90..421) picture(x, y) else 60 }
        none("a bar on one side") { x, y -> if (x < 112) 60 else picture(x, y) }
        none("a thin line in the middle") { x, y -> if (x in 230..281) picture(x, y) else 60 }
        none("two halves") { x, _ -> if (x < 256) 60 else 200 }
    }

    @Test fun aTinyPictureIsLeftAlone() = assertEquals(0, CoverBars.width(List(CoverBars.ROWS) { IntArray(1) }))
}
