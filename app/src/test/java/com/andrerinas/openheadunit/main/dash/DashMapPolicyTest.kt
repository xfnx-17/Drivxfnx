package com.andrerinas.openheadunit.main.dash

import com.andrerinas.openheadunit.main.dash.DashMapPolicy.Layout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DashMapPolicyTest {

    @Test fun splitsOnlyWithMapsAndAWorkingWidget() {
        assertEquals(Layout.SPLIT, DashMapPolicy.layout(widgetsSupported = true, mapsAppInstalled = true, widgetWorking = true))
        assertEquals(Layout.FULL, DashMapPolicy.layout(widgetsSupported = true, mapsAppInstalled = true, widgetWorking = false))
        assertEquals(Layout.FULL, DashMapPolicy.layout(widgetsSupported = true, mapsAppInstalled = false, widgetWorking = true))
        assertEquals(Layout.FULL, DashMapPolicy.layout(widgetsSupported = false, mapsAppInstalled = true, widgetWorking = true))
    }

    @Test fun offersAddWhenNoWidgetWorks() {
        assertTrue(DashMapPolicy.offerAdd(true, mapsAppInstalled = true, mapsWidgets = 2, widgetWorking = false))
        assertFalse(DashMapPolicy.offerAdd(true, mapsAppInstalled = true, mapsWidgets = 2, widgetWorking = true))
        assertFalse(DashMapPolicy.offerAdd(true, mapsAppInstalled = true, mapsWidgets = 0, widgetWorking = false))
        assertFalse(DashMapPolicy.offerAdd(true, mapsAppInstalled = false, mapsWidgets = 2, widgetWorking = false))
    }

    @Test fun aWidgetThatFailedToDrawGivesTheFullRowAndOffersAddAgain() {
        // Bound but broken counts as not working: full-width song card, "Add map" to re-pick.
        assertEquals(Layout.FULL, DashMapPolicy.layout(true, true, widgetWorking = false))
        assertTrue(DashMapPolicy.offerAdd(true, true, mapsWidgets = 2, widgetWorking = false))
    }

    @Test fun trafficWidgetComesFirst() {
        val order = DashMapPolicy.preferMap(listOf(
            "com.google.android.apps.gmm.widget.SearchWidgetProvider",
            "com.google.android.apps.gmm.widget.traffic.TrafficWidgetProvider"))
        assertEquals("com.google.android.apps.gmm.widget.traffic.TrafficWidgetProvider", order.first())
    }

    @Test fun aWidgetWhoseProviderIsGoneIsReleased() {
        assertTrue(DashMapPolicy.isStale(storedId = 7, alive = false))
        assertFalse(DashMapPolicy.isStale(storedId = 7, alive = true))
        assertFalse(DashMapPolicy.isStale(storedId = -1, alive = false))
    }

    @Test fun firstBlockerIsReportedInTheOrderAUserFixesThem() {
        fun u(sup: Boolean = true, maps: Boolean = true, gms: Boolean = true, widgets: Int = 2, refused: Boolean = false) =
            DashMapPolicy.unavailable(sup, maps, gms, widgets, refused)
        assertEquals(null, u())
        assertEquals(DashMapPolicy.Unavailable.OLD_ANDROID, u(sup = false, maps = false))
        assertEquals(DashMapPolicy.Unavailable.NO_MAPS, u(maps = false, gms = false))
        assertEquals(DashMapPolicy.Unavailable.NO_PLAY_SERVICES, u(gms = false, widgets = 0))
        assertEquals(DashMapPolicy.Unavailable.NO_WIDGETS, u(widgets = 0, refused = true))
        assertEquals(DashMapPolicy.Unavailable.BIND_REFUSED, u(refused = true))
    }
}
