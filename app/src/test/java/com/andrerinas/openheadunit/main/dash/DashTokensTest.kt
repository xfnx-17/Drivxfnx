package com.andrerinas.openheadunit.main.dash

import com.andrerinas.openheadunit.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class DashTokensTest {

    @Test fun cssColoursConvertExactly() {
        assertEquals(0xFFFF9F0A.toInt(), DashTokens.Day.accent)
        assertEquals(0xD9FF9F0A.toInt(), DashTokens.Night.accent)          // rgba(255,159,10,0.85)
        assertEquals(0xC7EBEBF5.toInt(), DashTokens.Day.label2)            // rgba(235,235,245,0.78)
        assertEquals(0xFF0B0C0E.toInt(), DashTokens.Day.bg)
        assertEquals(0x00000000, DashTokens.rgba(0, 0, 0, 0.0))
        assertEquals(0xFFFFFFFF.toInt(), DashTokens.rgba(255, 255, 255, 1.0))
    }

    @Test fun glassTintIsAQuarterWhiteByDayAndAnEighthAtNight() {
        assertEquals(0x40FFFFFF, DashTokens.Day.glassFill)
        assertEquals(0x1FFFFFFF, DashTokens.Night.glassFill)
        assertEquals(0x33FFFFFF, DashTokens.Day.glassEdge)
        assertEquals(0x1FFFFFFF, DashTokens.Night.glassEdge)
    }

    @Test fun paletteAndMetricsSelection() {
        assertSame(DashTokens.Night, DashTokens.palette(night = true))
        assertSame(DashTokens.Day, DashTokens.palette(night = false))
        assertSame(DashTokens.Regular, DashTokens.metrics(1280, 720))
        assertSame(DashTokens.Compact, DashTokens.metrics(1024, 600))
        assertSame(DashTokens.Compact, DashTokens.metrics(1280, 600))
    }

    @Test fun designSizesMatchTheTwoArtboards() {
        assertEquals(54, DashTokens.Regular.clock); assertEquals(44, DashTokens.Compact.clock)
        assertEquals(34, DashTokens.Regular.lyric); assertEquals(26, DashTokens.Compact.lyric)
        assertEquals(72, DashTokens.Regular.railButton); assertEquals(64, DashTokens.Compact.railButton)
    }

    @Test fun fontFileByWeight() {
        assertEquals(R.font.inter_regular, DashStyle.fontFile(R.font.inter, 400))
        assertEquals(R.font.inter_medium, DashStyle.fontFile(R.font.inter, 500))
        assertEquals(R.font.inter_semibold, DashStyle.fontFile(R.font.inter, 600))
        assertEquals(R.font.inter_bold, DashStyle.fontFile(R.font.inter, 700))
        assertEquals(R.font.inter_display_semibold, DashStyle.fontFile(R.font.inter_display, 600))
        assertEquals(R.font.inter_display_bold, DashStyle.fontFile(R.font.inter_display, 700))
    }
}
