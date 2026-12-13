package com.andrerinas.openheadunit.main.dash

import com.andrerinas.openheadunit.connection.ConnectionStage
import com.andrerinas.openheadunit.main.dash.DashAaStatusPolicy.State
import org.junit.Assert.assertEquals
import org.junit.Test

class DashAaStatusPolicyTest {

    private fun hotspot(wifi: Boolean, stage: ConnectionStage? = null, connected: Boolean = false, paused: Boolean = false) =
        DashAaStatusPolicy.state(connected, paused, phoneHotspotServer = true, wifiJoined = wifi, stage = stage)

    @Test fun walksThroughTheHeadunitServerSetup() {
        assertEquals(State.WAIT_HOTSPOT, hotspot(wifi = false, stage = ConnectionStage.SEARCHING))
        assertEquals(State.START_SERVER, hotspot(wifi = true, stage = ConnectionStage.SEARCHING))
        assertEquals(State.START_SERVER, hotspot(wifi = true))
        assertEquals(State.CONNECTING, hotspot(wifi = true, stage = ConnectionStage.CONNECTING))
        assertEquals(State.CONNECTED, hotspot(wifi = true, connected = true))
    }

    @Test fun pausedWinsOverEverythingButAConnection() {
        assertEquals(State.PAUSED, hotspot(wifi = true, stage = ConnectionStage.CONNECTING, paused = true))
        assertEquals(State.CONNECTED, hotspot(wifi = true, connected = true, paused = true))
    }

    @Test fun otherModesKeepTheOldWording() {
        fun other(stage: ConnectionStage?) = DashAaStatusPolicy.state(false, false, false, wifiJoined = false, stage = stage)
        assertEquals(State.WAITING, other(null))
        assertEquals(State.CONNECTING, other(ConnectionStage.SEARCHING))
    }
}
