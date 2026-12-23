package com.andrerinas.openheadunit.main.dash

import com.andrerinas.openheadunit.connection.ConnectionStage
import com.andrerinas.openheadunit.main.dash.DashAaStatusPolicy.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

    @Test fun pausedWinsOverWaitingButNotOverAConnection() {
        assertEquals(State.PAUSED, hotspot(wifi = true, stage = ConnectionStage.SEARCHING, paused = true))
        assertEquals(State.PAUSED, hotspot(wifi = false, paused = true))
        assertEquals(State.CONNECTED, hotspot(wifi = true, connected = true, paused = true))
    }

    @Test fun mirroringShowsUntilAndroidAutoConnects() {
        fun mirroring(connected: Boolean = false, stage: ConnectionStage? = null, paused: Boolean = false) =
            DashAaStatusPolicy.state(connected, paused, phoneHotspotServer = true, wifiJoined = true, stage = stage, mirroring = true)
        assertEquals(State.MIRRORING, mirroring(stage = ConnectionStage.SEARCHING))
        assertEquals(State.MIRRORING, mirroring(paused = true))
        assertEquals(State.MIRRORING, mirroring(stage = ConnectionStage.CONNECTING))
        assertEquals(State.CONNECTED, mirroring(connected = true))
    }

    @Test fun usbConnectingWhilePausedShowsConnecting() {
        val s = DashAaStatusPolicy.state(connected = false, paused = true, phoneHotspotServer = false,
            wifiJoined = false, stage = ConnectionStage.USB_SWITCHING)
        assertEquals(State.CONNECTING, s)
    }

    @Test fun phoneHotspotStepsOnlyWhenWifiIsChosen() {
        val auto = com.andrerinas.openheadunit.connection.wifi.WifiLauncherMode.AUTO
        val phone = com.andrerinas.openheadunit.connection.wifi.HeadunitServerNetwork.PHONE_HOTSPOT
        assertEquals(false, DashAaStatusPolicy.phoneHotspotServer(showsWifi = false, mode = auto, network = phone))
        assertEquals(true, DashAaStatusPolicy.phoneHotspotServer(showsWifi = true, mode = auto, network = phone))
        assertEquals(false, DashAaStatusPolicy.phoneHotspotServer(true,
            com.andrerinas.openheadunit.connection.wifi.WifiLauncherMode.MANUAL, phone))
        // USB-only: the plain bar with the USB chip, not "Waiting for phone hotspot".
        assertEquals(State.WAITING, DashAaStatusPolicy.state(false, false,
            DashAaStatusPolicy.phoneHotspotServer(false, auto, phone), wifiJoined = false, stage = null))
    }

    @Test fun otherModesKeepTheOldWording() {
        fun other(stage: ConnectionStage?) = DashAaStatusPolicy.state(false, false, false, wifiJoined = false, stage = stage)
        assertEquals(State.WAITING, other(null))
        assertEquals(State.CONNECTING, other(ConnectionStage.SEARCHING))
    }

    @Test fun phoneNameComesFromTheHotspot() {
        assertEquals("Z Flip6", DashAaStatusPolicy.phoneName("\"Afeef'sZFlip6\"", null))
        assertEquals("Galaxy Z Fold5", DashAaStatusPolicy.phoneName("Ali\u2019s Galaxy Z Fold5", null))
        assertEquals("Pixel 9", DashAaStatusPolicy.phoneName("Pixel 9", null))
        assertEquals("nothing after the owner", "Ali's", DashAaStatusPolicy.phoneName("Ali's", null))
        for (none in listOf(null, "", "\"\"", "<unknown ssid>", "0x")) assertNull(DashAaStatusPolicy.phoneName(none, null))
        assertEquals("over USB", "samsung SM-F741B", DashAaStatusPolicy.phoneName(null, "samsung SM-F741B"))
        assertEquals("the owner's name first", "Pixel 9", DashAaStatusPolicy.phoneName("Pixel 9", "google Pixel"))
        assertNull(DashAaStatusPolicy.phoneName("<unknown ssid>", "Android"))
    }
}
