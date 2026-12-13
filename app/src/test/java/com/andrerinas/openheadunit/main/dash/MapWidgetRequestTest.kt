package com.andrerinas.openheadunit.main.dash

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MapWidgetRequestTest {

    @Test fun honouredStraightAfterOnTheDashboard() {
        MapWidgetRequest.request(1_000)
        assertTrue(MapWidgetRequest.take(5_000, dashboardShown = true))
        // Used up.
        assertFalse(MapWidgetRequest.take(5_100, dashboardShown = true))
    }

    @Test fun aLeftoverRequestNeverPopsUpLater() {
        MapWidgetRequest.request(1_000)
        assertFalse(MapWidgetRequest.take(1_000 + MapWidgetRequest.VALID_MS + 1, dashboardShown = true))
    }

    @Test fun notOnTheClassicHome() {
        MapWidgetRequest.request(1_000)
        assertFalse(MapWidgetRequest.take(2_000, dashboardShown = false))
        assertFalse(MapWidgetRequest.take(2_100, dashboardShown = true))
    }
}
