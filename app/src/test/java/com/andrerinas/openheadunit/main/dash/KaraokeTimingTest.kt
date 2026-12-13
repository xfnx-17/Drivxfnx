package com.andrerinas.openheadunit.main.dash

import org.junit.Assert.assertEquals
import org.junit.Test

class KaraokeTimingTest {

    @Test fun fillsBetweenThisLineAndTheNext() {
        assertEquals(0f, KaraokeTiming.fraction(posMs = 1_000, startMs = 1_000, nextMs = 5_000), 0.001f)
        assertEquals(0.5f, KaraokeTiming.fraction(posMs = 3_000, startMs = 1_000, nextMs = 5_000), 0.001f)
        assertEquals(1f, KaraokeTiming.fraction(posMs = 9_000, startMs = 1_000, nextMs = 5_000), 0.001f)
    }

    @Test fun beforeTheLineNothingIsFilled() {
        assertEquals(0f, KaraokeTiming.fraction(posMs = 500, startMs = 1_000, nextMs = 5_000), 0.001f)
    }

    @Test fun lastLineFillsOverFourSeconds() {
        assertEquals(0.5f, KaraokeTiming.fraction(posMs = 3_000, startMs = 1_000, nextMs = null), 0.001f)
        assertEquals(0.5f, KaraokeTiming.fraction(posMs = 3_000, startMs = 1_000, nextMs = 1_000), 0.001f)
    }

    @Test fun sungCharacters() {
        assertEquals(0, KaraokeTiming.sungChars(10, 0f))
        assertEquals(5, KaraokeTiming.sungChars(10, 0.5f))
        assertEquals(10, KaraokeTiming.sungChars(10, 2f))
    }

    @Test fun leftToRightFillsFromTheLeft() {
        assertEquals(10f to 60f, KaraokeTiming.fillSpan(lineLeft = 10f, lineRight = 200f, sungX = 60f, rtl = false))
    }

    @Test fun rightToLeftFillsFromTheRight() {
        assertEquals(150f to 300f, KaraokeTiming.fillSpan(lineLeft = 40f, lineRight = 300f, sungX = 150f, rtl = true))
    }

    @Test fun aSungLineIsBrightEdgeToEdge() {
        assertEquals(40f to 300f, KaraokeTiming.fillSpan(40f, 300f, sungX = null, rtl = true))
        assertEquals(40f to 300f, KaraokeTiming.fillSpan(40f, 300f, sungX = null, rtl = false))
    }
}
