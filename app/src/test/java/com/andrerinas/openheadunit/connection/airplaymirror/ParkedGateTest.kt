package com.andrerinas.openheadunit.connection.airplaymirror

import com.andrerinas.openheadunit.connection.airplaymirror.ParkedGate.Verdict
import org.junit.Assert.assertEquals
import org.junit.Test

class ParkedGateTest {

    /** Feeds one fix a second and returns the time after the last one. */
    private fun ParkedGate.drive(kmh: Float, seconds: Int, from: Long): Long {
        for (s in 0..seconds) onFix(kmh, from + s * 1_000L)
        return from + seconds * 1_000L
    }

    @Test fun offShowsAlways() {
        val gate = ParkedGate(onlyWhenParked = false)
        assertEquals(Verdict.SHOW, gate.verdict(0))
        gate.onFix(90f, 0)
        assertEquals(Verdict.SHOW, gate.verdict(0))
    }

    @Test fun unknownSpeedHides() {
        val gate = ParkedGate(true)
        assertEquals(Verdict.CHECKING, gate.verdict(0))
        gate.onFix(null, 0)
        assertEquals(Verdict.CHECKING, gate.verdict(0))
    }

    @Test fun showsOnlyAfterStandingStillForAWhile() {
        val gate = ParkedGate(true)
        assertEquals(Verdict.CHECKING, gate.verdict(gate.drive(0f, 4, 0)))
        assertEquals(Verdict.SHOW, gate.verdict(gate.drive(0f, 1, 4_000)))
    }

    @Test fun hidesAtOnceWhenDrivingOff() {
        val gate = ParkedGate(true)
        val t = gate.drive(0f, 10, 0)
        gate.onFix(3f, t + 1_000)
        assertEquals("GPS noise keeps the picture", Verdict.SHOW, gate.verdict(t + 1_000))
        gate.onFix(5f, t + 2_000)
        assertEquals(Verdict.DRIVING, gate.verdict(t + 2_000))
    }

    @Test fun aCrawlIsNotAStop() {
        val gate = ParkedGate(true)
        gate.drive(20f, 1, 0)
        assertEquals(Verdict.DRIVING, gate.verdict(gate.drive(3f, 30, 2_000)))
        gate.onFix(1f, 33_000)
        gate.onFix(3f, 36_000)
        gate.onFix(1f, 38_000)
        assertEquals("the wait starts over", Verdict.CHECKING, gate.verdict(38_000))
    }

    @Test fun lostGpsHidesAndDoesNotCountAsStanding() {
        val gate = ParkedGate(true)
        val t = gate.drive(0f, 10, 0)
        assertEquals(Verdict.CHECKING, gate.verdict(t + ParkedGate.STALE_MS + 1))
        gate.onFix(0f, t + 60_000)
        assertEquals(Verdict.CHECKING, gate.verdict(t + 60_000))
    }
}
