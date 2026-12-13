package com.andrerinas.openheadunit.main.dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StackedFitTest {

    private fun plan(inner: Int) = NowPlayingCard.StackedFit.plan(
        innerPx = inner, artMaxPx = 64, namesPx = 56, fixedPx = 100, timesPx = 20, oneLinePx = 24, nextLinePx = 30)

    @Test fun tallCardKeepsEverything() = assertEquals(NowPlayingCard.StackedFit.Plan(64, true), plan(400))

    @Test fun shorterCardShrinksArtToTheTitleBlockFirst() {
        // 64 art: 220-64-100-20 = 36 < 54 (line + next); art 56: 220-56-100-20 = 44 >= 24.
        assertEquals(NowPlayingCard.StackedFit.Plan(56, true), plan(220))
    }

    @Test fun veryShortCardDropsTheTimeRowButKeepsALyricLineAndControls() {
        val p = plan(190)
        assertEquals(false, p.showTimes)
        // 190 - 56 - 100 = 34 left for the current line (24).
        assertTrue(190 - p.artPx - 100 >= 24)
    }
}
