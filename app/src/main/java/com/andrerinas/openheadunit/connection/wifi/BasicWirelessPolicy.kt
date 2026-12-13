package com.andrerinas.openheadunit.connection.wifi

/**
 * Drivxfnx: what wireless looks like with Settings → Wireless → "Advanced / experimental" off.
 *
 * Headunit Server on the phone's hotspot is the one wireless path; Native, Wireless Helper and the
 * head unit's own hotspot are hidden (their code stays, for a later Companion app). The user's own
 * choices are kept aside while hidden and handed back when the toggle is turned on again.
 *
 * Pure, so the rules are unit tests rather than a head unit.
 */
object BasicWirelessPolicy {

    data class Wireless(
        val mode: WifiLauncherMode,
        val network: HeadunitServerNetwork,
        val autoEnableHotspot: Boolean,
    )

    /** The modes the toggle hides. Manual and Auto are both Headunit Server. */
    private fun isHidden(mode: WifiLauncherMode): Boolean =
        mode == WifiLauncherMode.NATIVE || mode == WifiLauncherMode.HELPER

    /** [current] reduced to the basic path: Headunit Server, phone's hotspot, never our own hotspot. */
    fun basic(current: Wireless): Wireless = Wireless(
        mode = if (isHidden(current.mode)) WifiLauncherMode.AUTO else current.mode,
        network = HeadunitServerNetwork.PHONE_HOTSPOT,
        autoEnableHotspot = false,
    )

    /** Rows of the Wireless section that only make sense with the toggle on. */
    val HIDDEN_ROWS: Set<String> = setOf("wifiConnectionMode", "headunitServerNetwork")
}
