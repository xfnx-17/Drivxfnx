package com.andrerinas.openheadunit.connection.wifi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BasicWirelessPolicyTest {

    private fun w(mode: WifiLauncherMode, network: HeadunitServerNetwork = HeadunitServerNetwork.SHARED, hotspot: Boolean = false) =
        BasicWirelessPolicy.Wireless(mode, network, hotspot)

    @Test fun nativeAndHelperBecomeHeadunitServer() {
        assertEquals(WifiLauncherMode.AUTO, BasicWirelessPolicy.basic(w(WifiLauncherMode.NATIVE)).mode)
        assertEquals(WifiLauncherMode.AUTO, BasicWirelessPolicy.basic(w(WifiLauncherMode.HELPER)).mode)
    }

    @Test fun manualServerStaysManual() {
        assertEquals(WifiLauncherMode.MANUAL, BasicWirelessPolicy.basic(w(WifiLauncherMode.MANUAL)).mode)
    }

    @Test fun basicIsAlwaysPhoneHotspotWithoutOwnHotspot() {
        val b = BasicWirelessPolicy.basic(w(WifiLauncherMode.NATIVE, HeadunitServerNetwork.UNIT_HOTSPOT, hotspot = true))
        assertEquals(HeadunitServerNetwork.PHONE_HOTSPOT, b.network)
        assertFalse(b.autoEnableHotspot)
    }

    @Test fun basicOfBasicChangesNothing() {
        val b = BasicWirelessPolicy.basic(w(WifiLauncherMode.NATIVE, HeadunitServerNetwork.UNIT_HOTSPOT, true))
        assertEquals(b, BasicWirelessPolicy.basic(b))
    }

    @Test fun onlyNativeAndHelperAreHidden() {
        assertTrue(BasicWirelessPolicy.isHidden(WifiLauncherMode.NATIVE))
        assertTrue(BasicWirelessPolicy.isHidden(WifiLauncherMode.HELPER))
        assertFalse(BasicWirelessPolicy.isHidden(WifiLauncherMode.AUTO))
        assertFalse(BasicWirelessPolicy.isHidden(WifiLauncherMode.MANUAL))
    }
}
