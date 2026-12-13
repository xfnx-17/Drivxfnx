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
}
