package com.andrerinas.openheadunit.main.dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ForecastFitTest {

    @Test fun theWidestTextDecidesTheColumn() {
        // "20:00" at 14 sp needs just over 38 px, the fixed width that used to wrap it.
        assertEquals(40, ForecastFit.columnWidth(18, listOf(35.2f, 38.4f, 27f)))
    }

    @Test fun neverNarrowerThanTheIcon() {
        assertEquals(22, ForecastFit.columnWidth(22, listOf(10f)))
        assertEquals(22, ForecastFit.columnWidth(22, emptyList()))
    }

    @Test fun textKeepsItsSizeWhileItFits() {
        assertEquals(1f, ForecastFit.textScale(textPx = 36, roomPx = 38), 0f)
        assertEquals(1f, ForecastFit.textScale(textPx = 38, roomPx = 38), 0f)
    }

    @Test fun tallTextShrinksToTheRoomLeft() {
        val scale = ForecastFit.textScale(textPx = 48, roomPx = 38)
        assertTrue(scale < 1f)
        assertEquals(38f, 48 * scale, 0.01f)
    }
}
