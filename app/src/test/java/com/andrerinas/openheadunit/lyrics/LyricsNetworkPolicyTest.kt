package com.andrerinas.openheadunit.lyrics

import com.andrerinas.openheadunit.lyrics.LyricsNetworkPolicy.Candidate
import com.andrerinas.openheadunit.lyrics.LyricsNetworkPolicy.Transport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsNetworkPolicyTest {
    private fun net(t: Transport, internet: Boolean = true, validated: Boolean = true, default: Boolean = false) =
        Candidate(handle = t.name, transport = t, hasInternet = internet, validated = validated, isDefault = default)

    @Test fun carSetupPicksBluetoothOverTheInternetlessWifi() {
        // Native wireless: the unit's WiFi (default, no internet) plus the phone's Bluetooth tethering.
        val wifi = net(Transport.WIFI, internet = true, validated = false, default = true)
        val bt = net(Transport.BLUETOOTH)
        assertEquals(Transport.BLUETOOTH, LyricsNetworkPolicy.pick(listOf(wifi, bt))?.transport)
    }

    @Test fun validatedDefaultWins() {
        val wifi = net(Transport.WIFI, default = true)
        val bt = net(Transport.BLUETOOTH)
        assertEquals(Transport.WIFI, LyricsNetworkPolicy.pick(listOf(bt, wifi))?.transport)
    }

    @Test fun preferenceWhenDefaultIsUnusable() {
        val list = listOf(net(Transport.WIFI), net(Transport.CELLULAR), net(Transport.BLUETOOTH),
            net(Transport.ETHERNET, validated = false, default = true))
        assertEquals(Transport.BLUETOOTH, LyricsNetworkPolicy.pick(list)?.transport)
    }

    @Test fun noValidatedNetworkMeansNone() {
        assertNull(LyricsNetworkPolicy.pick(emptyList()))
        assertNull(LyricsNetworkPolicy.pick(listOf(net(Transport.WIFI, validated = false, default = true))))
        assertNull(LyricsNetworkPolicy.pick(listOf(net(Transport.BLUETOOTH, internet = false))))
    }

    @Test fun bluetoothUpWithoutInternetIsReported() {
        assertTrue(LyricsNetworkPolicy.bluetoothWithoutInternet(listOf(net(Transport.BLUETOOTH, validated = false))))
        assertFalse(LyricsNetworkPolicy.bluetoothWithoutInternet(listOf(net(Transport.BLUETOOTH))))
        assertFalse(LyricsNetworkPolicy.bluetoothWithoutInternet(listOf(net(Transport.WIFI, validated = false))))
    }
}
