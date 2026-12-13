package com.andrerinas.openheadunit.main.dash

import com.andrerinas.openheadunit.connection.ConnectionStage

/**
 * Drivxfnx: what the dashboard's Android Auto bar says. On Headunit Server over the phone's hotspot
 * it walks the driver through the setup: "Waiting for phone hotspot" → "Start head unit server on
 * your phone" → "Connecting…" → "Connected". Pure, so every case is a unit test.
 */
object DashAaStatusPolicy {

    enum class State { WAITING, WAIT_HOTSPOT, START_SERVER, CONNECTING, CONNECTED, PAUSED }

    fun state(
        connected: Boolean,
        paused: Boolean,
        /** Headunit Server (Auto) on the phone's hotspot. */
        phoneHotspotServer: Boolean,
        wifiJoined: Boolean,
        stage: ConnectionStage?,
    ): State = when {
        connected -> State.CONNECTED
        paused -> State.PAUSED
        // Searching is where Headunit Server sits until the phone's server answers: not "connecting".
        phoneHotspotServer && stage != null && stage.rank > ConnectionStage.SEARCHING.rank -> State.CONNECTING
        phoneHotspotServer && !wifiJoined -> State.WAIT_HOTSPOT
        phoneHotspotServer -> State.START_SERVER
        stage != null -> State.CONNECTING
        else -> State.WAITING
    }
}
