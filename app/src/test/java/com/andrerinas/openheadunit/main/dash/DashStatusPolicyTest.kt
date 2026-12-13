package com.andrerinas.openheadunit.main.dash

import com.andrerinas.openheadunit.main.dash.DashStatusPolicy.Look
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DashStatusPolicyTest {

    @Test fun wifiLooks() {
        assertEquals(Look.OFF, DashStatusPolicy.wifi(enabled = false, joined = false, paused = false))
        assertEquals(Look.ON, DashStatusPolicy.wifi(enabled = true, joined = false, paused = false))
        assertEquals(Look.JOINED, DashStatusPolicy.wifi(enabled = true, joined = true, paused = false))
    }

    @Test fun pausedIsOrangeWhateverTheRadio() {
        assertEquals(Look.PAUSED, DashStatusPolicy.wifi(enabled = true, joined = true, paused = true))
        assertEquals(Look.PAUSED, DashStatusPolicy.wifi(enabled = false, joined = false, paused = true))
    }

    @Test fun touchTargetIsAtLeast64PxAnd48Dp() {
        assertEquals(64, DashStatusPolicy.touchTargetPx(1f))
        assertEquals(96, DashStatusPolicy.touchTargetPx(2f))
        assertTrue(DashStatusPolicy.touchTargetPx(0.75f) >= 64)
    }
}
