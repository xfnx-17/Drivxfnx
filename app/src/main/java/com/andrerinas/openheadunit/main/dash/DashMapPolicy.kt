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

    /** Widgets need a user to allow them, which only exists from Android 5.0. */
    const val MIN_SDK = 21

    fun layout(sdk: Int, mapsAppInstalled: Boolean, widgetBound: Boolean): Layout =
        if (sdk >= MIN_SDK && mapsAppInstalled && widgetBound) Layout.SPLIT else Layout.FULL

    /** The "Add map" button: Google Maps offers a widget and none is bound yet. */
    fun offerAdd(sdk: Int, mapsAppInstalled: Boolean, mapsWidgets: Int, widgetBound: Boolean): Boolean =
        sdk >= MIN_SDK && mapsAppInstalled && mapsWidgets > 0 && !widgetBound

    /** Order Google Maps' widgets so the map-showing one (Traffic) comes first. */
    fun preferMap(providerClassNames: List<String>): List<String> =
        providerClassNames.sortedBy { if (it.contains("traffic", ignoreCase = true)) 0 else 1 }
}
