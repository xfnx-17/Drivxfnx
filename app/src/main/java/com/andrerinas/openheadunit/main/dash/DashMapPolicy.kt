package com.andrerinas.openheadunit.main.dash

/**
 * Drivxfnx: whether the home's middle row splits into now playing + map, or the song card takes
 * the full width. Pure, so every case is a unit test.
 */
object DashMapPolicy {

    enum class Layout {
        /** Now playing on the left half, the map on the right half. */
        SPLIT,
        /** Now playing across the whole row. */
        FULL,
        /** Now playing across the whole row, with a small "Map needs internet" note. */
        FULL_NEEDS_INTERNET,
    }

    /** Maps SDK 19 needs Android 5. */
    const val MIN_SDK = 21

    fun layout(
        sdk: Int,
        mapsAppInstalled: Boolean,
        playServicesOk: Boolean,
        hasKey: Boolean,
        online: Boolean,
        /** The map has drawn before, so its tiles may be cached. */
        loadedBefore: Boolean,
    ): Layout = when {
        sdk < MIN_SDK || !mapsAppInstalled || !playServicesOk || !hasKey -> Layout.FULL
        online || loadedBefore -> Layout.SPLIT
        else -> Layout.FULL_NEEDS_INTERNET
    }
}
