package com.andrerinas.openheadunit.main.dash

import com.andrerinas.openheadunit.main.dash.DashMapPolicy.Layout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DashMapPolicyTest {

    @Test fun splitsOnlyWithMapsAndABoundWidget() {
        assertEquals(Layout.SPLIT, DashMapPolicy.layout(sdk = 29, mapsAppInstalled = true, widgetBound = true))
        assertEquals(Layout.FULL, DashMapPolicy.layout(sdk = 29, mapsAppInstalled = true, widgetBound = false))
        assertEquals(Layout.FULL, DashMapPolicy.layout(sdk = 29, mapsAppInstalled = false, widgetBound = true))
        assertEquals(Layout.FULL, DashMapPolicy.layout(sdk = 19, mapsAppInstalled = true, widgetBound = true))
    }

    @Test fun offersAddWhenMapsHasWidgetsAndNoneIsBound() {
        assertTrue(DashMapPolicy.offerAdd(29, mapsAppInstalled = true, mapsWidgets = 2, widgetBound = false))
        assertFalse(DashMapPolicy.offerAdd(29, mapsAppInstalled = true, mapsWidgets = 2, widgetBound = true))
        assertFalse(DashMapPolicy.offerAdd(29, mapsAppInstalled = true, mapsWidgets = 0, widgetBound = false))
        assertFalse(DashMapPolicy.offerAdd(29, mapsAppInstalled = false, mapsWidgets = 2, widgetBound = false))
    }

    @Test fun trafficWidgetComesFirst() {
        val order = DashMapPolicy.preferMap(listOf(
            "com.google.android.apps.gmm.widget.SearchWidgetProvider",
            "com.google.android.apps.gmm.widget.traffic.TrafficWidgetProvider"))
        assertEquals("com.google.android.apps.gmm.widget.traffic.TrafficWidgetProvider", order.first())
    }
}
