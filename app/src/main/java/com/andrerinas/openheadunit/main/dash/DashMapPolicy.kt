package com.andrerinas.openheadunit.main.dash

/**
 * Drivxfnx: whether the home's middle row splits into now playing + a Google Maps widget, or the
 * song card takes the full width, and whether to offer adding the widget. Pure, so every case is
 * a unit test.
 */
object DashMapPolicy {

    enum class Layout {
        /** Now playing on the left half, the Google Maps widget on the right half. */
        SPLIT,
        /** Now playing across the whole row. */
        FULL,
    }

    /**
     * @param widgetsSupported HomeWidgets.supported(): Android 5.0+, where a user can allow widgets.
     * @param widgetWorking a Google Maps widget is bound and has not failed to draw.
     */
    fun layout(widgetsSupported: Boolean, mapsAppInstalled: Boolean, widgetWorking: Boolean): Layout =
        if (widgetsSupported && mapsAppInstalled && widgetWorking) Layout.SPLIT else Layout.FULL

    /**
     * The "Add map" button: Google Maps offers a widget and none is working, either none is bound
     * or the bound one failed to draw. Picking again replaces it, so the user is never stuck.
     */
    fun offerAdd(widgetsSupported: Boolean, mapsAppInstalled: Boolean, mapsWidgets: Int, widgetWorking: Boolean): Boolean =
        widgetsSupported && mapsAppInstalled && mapsWidgets > 0 && !widgetWorking

    /** A stored widget id whose provider is gone (Google Maps uninstalled): release it and forget it. */
    fun isStale(storedId: Int, alive: Boolean): Boolean = storedId >= 0 && !alive

    /** Order Google Maps' widgets so the map-showing one (Traffic) comes first. */
    fun preferMap(providerClassNames: List<String>): List<String> =
        providerClassNames.sortedBy { if (it.contains("traffic", ignoreCase = true)) 0 else 1 }
}
