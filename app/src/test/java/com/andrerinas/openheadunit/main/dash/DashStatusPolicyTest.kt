package com.andrerinas.openheadunit.main.dash

import com.andrerinas.openheadunit.main.dash.DashStatusPolicy.Look
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DashStatusPolicyTest {

    @Test fun wifiLooks() {
        assertEquals(Look.OFF, DashStatusPolicy.wifi(enabled = false, joined = false, paused = false))
        assertEquals(Look.ON, DashStatusPolicy.wifi(enabled = true, joined = false, paused = false))
        assertEquals(Look.JOINED, DashStatusPolicy.wifi(enabled = true, joined = true, paused = false))
    }

    @Test fun pausedIsOrangeWhateverTheRadio() {
        assertEquals(Look.PAUSED, DashStatusPolicy.wifi(enabled = true, joined = true, paused = true))
        assertEquals(Look.PAUSED, DashStatusPolicy.wifi(enabled = false, joined = false, paused = true))
    }

    private fun bt(androidOn: Boolean, androidPhone: Boolean, module: ModuleBluetooth.State) =
        DashStatusPolicy.bluetooth(androidOn, androidPhone, module)

    @Test fun bluetoothPhoneFromEitherSource() {
        for (module in ModuleBluetooth.State.values()) assertEquals(Look.CONNECTED, bt(true, true, module).look)
        // The car this was reported on: Android's Bluetooth is off and the module holds the phone.
        val car = bt(false, false, ModuleBluetooth.State.PHONE)
        assertEquals(Look.CONNECTED, car.look)
        assertTrue(car.source.contains("vendor module"))
        assertTrue(bt(true, true, ModuleBluetooth.State.NONE).source.contains("Android"))
    }

    @Test fun bluetoothOnWithoutAPhone() {
        assertEquals(Look.ON, bt(true, false, ModuleBluetooth.State.NONE).look)
        assertEquals(Look.ON, bt(false, false, ModuleBluetooth.State.NO_PHONE).look)
        assertEquals(Look.ON, bt(false, false, ModuleBluetooth.State.UNKNOWN).look)
    }

    @Test fun bluetoothCrossedOutOnlyWhenNothingIsOn() {
        assertEquals(Look.OFF, bt(false, false, ModuleBluetooth.State.NONE).look)
    }

    /** Quick settings keeps Android's switch unless the module answered and Android holds no phone. */
    @Test fun quickSettingsIsAboutTheCarsModuleOnlyWhenItAnswered() {
        for (androidOn in listOf(true, false)) {
            assertTrue(bt(androidOn, false, ModuleBluetooth.State.PHONE).car)
            assertTrue(bt(androidOn, false, ModuleBluetooth.State.NO_PHONE).car)
            assertFalse(bt(androidOn, false, ModuleBluetooth.State.UNKNOWN).car)
            assertFalse(bt(androidOn, false, ModuleBluetooth.State.NONE).car)
        }
        for (module in ModuleBluetooth.State.values()) assertFalse(bt(true, true, module).car)
    }

    @Test fun touchTargetIsAtLeast64PxAnd48Dp() {
        assertEquals(64, DashStatusPolicy.touchTargetPx(1f))
        assertEquals(96, DashStatusPolicy.touchTargetPx(2f))
        assertTrue(DashStatusPolicy.touchTargetPx(0.75f) >= 64)
    }
}
