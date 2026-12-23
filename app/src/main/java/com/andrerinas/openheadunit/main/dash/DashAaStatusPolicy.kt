package com.andrerinas.openheadunit.main.dash

import com.andrerinas.openheadunit.connection.ConnectionStage
import com.andrerinas.openheadunit.connection.wifi.HeadunitServerNetwork
import com.andrerinas.openheadunit.connection.wifi.WifiLauncherMode
import com.andrerinas.openheadunit.main.HomeWifiStatusPolicy

/**
 * Drivxfnx: what the dashboard's Android Auto bar says. On Headunit Server over the phone's hotspot
 * it walks the driver through the setup: "Waiting for phone hotspot" → "Start head unit server on
 * your phone" → "Connecting…" → "Connected". Pure, so every case is a unit test.
 */
object DashAaStatusPolicy {

    enum class State { WAITING, WAIT_HOTSPOT, START_SERVER, CONNECTING, CONNECTED, PAUSED, MIRRORING }

    /**
     * Whether the phone-hotspot steps apply: Headunit Server (Auto) on the phone's hotspot, and only
     * when WiFi is one of the chosen connections. A USB-only unit keeps the plain bar with its USB chip.
     */
    fun phoneHotspotServer(showsWifi: Boolean, mode: WifiLauncherMode, network: HeadunitServerNetwork): Boolean =
        showsWifi && mode == WifiLauncherMode.AUTO && network == HeadunitServerNetwork.PHONE_HOTSPOT

    private val OWNER = Regex("^.+?['\u2019]s\\s*(?=\\S)")
    private val GALAXY_Z = Regex("\\bZ(?=(Flip|Fold))")

    /**
     * The connected phone's name: the name of its [hotspot] ("Afeef'sZFlip6" is "Z Flip6"), which the
     * owner chose, else the [model] it reports over any connection. Null when neither says anything.
     */
    fun phoneName(hotspot: String?, model: String?): String? {
        HomeWifiStatusPolicy.cleanSsid(hotspot)?.let { return it.replace(OWNER, "").replace(GALAXY_Z, "Z ") }
        return model?.trim()?.takeIf { it.isNotEmpty() && !it.equals("Android", ignoreCase = true) }
    }

    fun state(
        connected: Boolean,
        /** "Pause wireless"; only counted when WiFi is a chosen connection. */
        paused: Boolean,
        /** See [phoneHotspotServer]. */
        phoneHotspotServer: Boolean,
        wifiJoined: Boolean,
        stage: ConnectionStage?,
        /** An iPhone is mirroring over AirPlay; Android Auto ends that as soon as it connects. */
        mirroring: Boolean = false,
    ): State = when {
        connected -> State.CONNECTED
        // Above the stage: the search for a phone goes on beside mirroring and must not hide the way back.
        mirroring -> State.MIRRORING
        // A connection under way (USB included) outranks the pause: its bar must not offer to
        // restart wireless in the middle of the handshake. Searching is where Headunit Server
        // sits until the phone's server answers, so it is not "connecting".
        stage != null && stage.rank > ConnectionStage.SEARCHING.rank -> State.CONNECTING
        paused -> State.PAUSED
        phoneHotspotServer && !wifiJoined -> State.WAIT_HOTSPOT
        phoneHotspotServer -> State.START_SERVER
        stage != null -> State.CONNECTING
        else -> State.WAITING
    }
}
