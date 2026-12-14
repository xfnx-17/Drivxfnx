package com.andrerinas.openheadunit.aap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioStallLogTest {

    @Test
    fun `a gap of 250 ms or more is logged, at most every 5 s`() {
        assertTrue(AudioStallLog.shouldLog(gapMs = 250, nowMs = 10_000, lastLoggedMs = 0))
        assertFalse(AudioStallLog.shouldLog(gapMs = 249, nowMs = 10_000, lastLoggedMs = 0))
        assertFalse(AudioStallLog.shouldLog(gapMs = 900, nowMs = 10_000, lastLoggedMs = 6_000))
        assertTrue(AudioStallLog.shouldLog(gapMs = 900, nowMs = 11_000, lastLoggedMs = 6_000))
        // A stream the phone paused is not a stall.
        assertFalse(AudioStallLog.shouldLog(gapMs = 30_000, nowMs = 60_000, lastLoggedMs = 0))
    }

    @Test
    fun `band from frequency`() {
        assertEquals("2.4 GHz", AudioStallLog.band(2437))
        assertEquals("5 GHz", AudioStallLog.band(5180))
        assertEquals("unknown band", AudioStallLog.band(-1))
    }
}
