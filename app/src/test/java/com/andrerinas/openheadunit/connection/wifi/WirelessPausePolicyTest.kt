package com.andrerinas.openheadunit.connection.wifi

import com.andrerinas.openheadunit.connection.wifi.WirelessPausePolicy.Mark
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WirelessPausePolicyTest {

    @Test fun sameBootStaysPaused() {
        assertTrue(WirelessPausePolicy.stillPaused(Mark(7, 10_000), Mark(7, 900_000)))
    }

    @Test fun aRebootEndsThePause() {
        assertFalse(WirelessPausePolicy.stillPaused(Mark(7, 900_000), Mark(8, 950_000)))
    }

    @Test fun withoutABootCounterTimeSinceBootGoingBackMeansReboot() {
        assertTrue(WirelessPausePolicy.stillPaused(Mark(null, 10_000), Mark(null, 20_000)))
        assertFalse(WirelessPausePolicy.stillPaused(Mark(null, 500_000), Mark(null, 30_000)))
    }

    @Test fun aBootCounterOnOnlyOneSideFallsBackToTimeSinceBoot() {
        assertFalse(WirelessPausePolicy.stillPaused(Mark(null, 500_000), Mark(3, 30_000)))
    }
}
