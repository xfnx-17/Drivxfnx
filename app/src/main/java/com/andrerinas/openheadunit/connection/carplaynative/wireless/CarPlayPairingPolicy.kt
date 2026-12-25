package com.andrerinas.openheadunit.connection.carplaynative.wireless

/**
 * Drivxfnx: when an iPhone the car does not know yet may pair over Wi-Fi. CarPlay's pairing code is public, so anyone on the
 * network could pair with it. A real iPhone always comes over Bluetooth first. A phone that paired before needs no permission.
 */
object CarPlayPairingPolicy {
    private const val AFTER_MEETING_MS = 5 * 60_000L

    /** [metAtMs] is when an iPhone last spoke to the car over Bluetooth about CarPlay, null for never. */
    fun allowsNewPhone(sessionLive: Boolean, hasBluetooth: Boolean, metAtMs: Long?, nowMs: Long): Boolean = when {
        sessionLive -> false
        !hasBluetooth -> true
        else -> metAtMs != null && nowMs - metAtMs <= AFTER_MEETING_MS
    }
}
