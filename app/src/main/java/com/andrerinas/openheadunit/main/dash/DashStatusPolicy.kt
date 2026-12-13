package com.andrerinas.openheadunit.main.dash

/**
 * Drivxfnx: how the top-right status pill draws each radio. Pure, so every case is a unit test.
 */
object DashStatusPolicy {

    enum class Look { OFF, ON, JOINED, PAUSED }

    /** Wi-Fi: orange while wireless is paused, filled when joined (to the phone's hotspot), dim when off. */
    fun wifi(enabled: Boolean, joined: Boolean, paused: Boolean): Look = when {
        paused -> Look.PAUSED
        !enabled -> Look.OFF
        joined -> Look.JOINED
        else -> Look.ON
    }

    fun onOff(on: Boolean): Look = if (on) Look.ON else Look.OFF

    /** Smallest touch target per icon: 64 px, and never under 48 dp. */
    fun touchTargetPx(density: Float): Int = maxOf(64, Math.round(48 * density))
}
