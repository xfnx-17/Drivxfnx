package com.andrerinas.openheadunit.main.dash

/**
 * Drivxfnx: which kind of glass this device can draw. Pure, so every case is a unit test.
 */
object GlassPolicy {

    enum class Tier {
        /** The library's real lens (refraction, dispersion): Android 13+. */
        FULL,
        /** The plain look, on Android 7 to 12: the library runs there, but only blurs, and what is behind the glass is already a blur. */
        BASIC,
        /** The plain look, where the library can't run. */
        FALLBACK,
    }

    /**
     * The processor doesn't matter: the lens is a shader. The library's ARM code is only for the
     * version below Android 13.
     */
    fun tier(sdk: Int): Tier = when {
        sdk >= 33 -> Tier.FULL
        sdk >= 24 -> Tier.BASIC
        else -> Tier.FALLBACK
    }
}
