package com.andrerinas.openheadunit.main.dash

/**
 * Drivxfnx: how the top-right status pill draws each radio. Pure, so every case is a unit test.
 */
object DashStatusPolicy {

    enum class Look { OFF, ON, JOINED, CONNECTED, PAUSED }

    /** Wi-Fi: orange while wireless is paused, filled when joined (to the phone's hotspot), dim when off. */
    fun wifi(enabled: Boolean, joined: Boolean, paused: Boolean): Look = when {
        paused -> Look.PAUSED
        !enabled -> Look.OFF
        joined -> Look.JOINED
        else -> Look.ON
    }

    fun onOff(on: Boolean): Look = if (on) Look.ON else Look.OFF

    /** The Bluetooth icon, and which source decided it (for the log). */
    data class Bluetooth(val look: Look, val source: String)

    /**
     * Bluetooth: accent when a phone is connected to Android or to the car's own module, plain when
     * either is on without one, crossed out when neither is there. A module that gives no answer
     * is still on.
     */
    fun bluetooth(androidOn: Boolean, androidPhone: Boolean, module: ModuleBluetooth.State): Bluetooth = when {
        androidPhone -> Bluetooth(Look.CONNECTED, "Android: phone connected")
        module == ModuleBluetooth.State.PHONE -> Bluetooth(Look.CONNECTED, "vendor module: phone connected")
        module == ModuleBluetooth.State.NO_PHONE -> Bluetooth(Look.ON, "vendor module: no phone")
        androidOn -> Bluetooth(Look.ON, "Android: on, no phone")
        module == ModuleBluetooth.State.UNKNOWN -> Bluetooth(Look.ON, "vendor module: present, phone state unknown")
        else -> Bluetooth(Look.OFF, "Android: off, no vendor module")
    }

    /** Smallest touch target per icon: 64 px, and never under 48 dp. */
    fun touchTargetPx(density: Float): Int = maxOf(64, Math.round(48 * density))
}
