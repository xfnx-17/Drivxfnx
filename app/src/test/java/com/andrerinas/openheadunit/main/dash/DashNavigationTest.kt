package com.andrerinas.openheadunit.main.dash

import com.andrerinas.openheadunit.aap.NightOverlayState.NavigationIcon
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DashNavigationTest {

    private fun nav(meters: Int?, maneuver: String = "Turn right", road: String? = "Jalan Ampang") =
        DashNavigation.Nav(maneuver, meters, road, NavigationIcon.TURN_RIGHT, 12_000, 600, "21:24", null)

    @After fun clear() = DashNavigation.publish(null)

    @Test
    fun progressGrowsAsTheTurnGetsCloser() {
        DashNavigation.publish(nav(400))
        DashNavigation.publish(nav(100))
        assertEquals(0.75f, DashNavigation.progress(DashNavigation.nav.value!!)!!, 0.001f)
    }

    @Test
    fun aNewManeuverRestartsTheBar() {
        DashNavigation.publish(nav(400))
        DashNavigation.publish(nav(900, maneuver = "Turn left", road = "Jalan Tun Razak"))
        assertEquals(0f, DashNavigation.progress(DashNavigation.nav.value!!)!!, 0.001f)
    }

    @Test
    fun unknownDistanceHasNoProgress() {
        DashNavigation.publish(nav(null))
        assertNull(DashNavigation.progress(DashNavigation.nav.value!!))
    }

    @Test
    fun nullClearsTheCard() {
        DashNavigation.publish(nav(400))
        DashNavigation.publish(null)
        assertNull(DashNavigation.nav.value)
    }
}
