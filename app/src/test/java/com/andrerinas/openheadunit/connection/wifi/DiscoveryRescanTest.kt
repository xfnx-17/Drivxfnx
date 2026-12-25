package com.andrerinas.openheadunit.connection.wifi

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DiscoveryRescanTest {

    private var carPlay = false
    private var scans = 0

    @Test fun `the next round comes after its delay`() = runTest {
        DiscoveryRescan(backgroundScope) { carPlay }.schedule(10_000) { scans++ }
        advanceTimeBy(9_999)
        assertEquals(0, scans)
        advanceTimeBy(2)
        assertEquals(1, scans)
    }

    @Test fun `while CarPlay runs no round starts, also one that was due at once, and the search goes on after it`() = runTest {
        carPlay = true
        DiscoveryRescan(backgroundScope) { carPlay }.schedule(0) { scans++ }
        advanceTimeBy(3_600_000)
        assertEquals(0, scans)
        carPlay = false
        advanceTimeBy(10_001)
        assertEquals(1, scans)
        advanceTimeBy(60_000)
        assertEquals(1, scans)
    }

    @Test fun `a newer round replaces the one that waits`() = runTest {
        val rescan = DiscoveryRescan(backgroundScope) { carPlay }
        carPlay = true
        rescan.schedule(10_000) { scans++ }
        advanceTimeBy(60_000)
        rescan.schedule(10_000) { scans += 100 }
        carPlay = false
        advanceTimeBy(60_000)
        assertEquals(100, scans)
    }

    @Test fun `a stopped search does not come back`() = runTest {
        val rescan = DiscoveryRescan(backgroundScope) { carPlay }
        rescan.schedule(10_000) { scans++ }
        runCurrent()
        rescan.cancel()
        advanceTimeBy(60_000)
        assertEquals(0, scans)
    }

    @Test fun `a round may stop the timer it came from`() = runTest {
        val rescan = DiscoveryRescan(backgroundScope) { carPlay }
        rescan.schedule(1_000) { rescan.cancel(); scans++; rescan.schedule(1_000) { scans++ } }
        advanceTimeBy(5_000)
        assertEquals(2, scans)
    }
}
