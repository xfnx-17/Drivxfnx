package com.andrerinas.openheadunit.utils

import com.andrerinas.openheadunit.utils.BluetoothAppPolicy.App
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BluetoothAppPolicyTest {

    private val radio = App("com.tw.radio", "Radio")

    @Test fun foundByPackageName() {
        val bt = App("com.tw.bt", "Phone")
        assertEquals(bt, BluetoothAppPolicy.pick(listOf(radio, bt)))
        assertEquals("com.maker.BtPhone", BluetoothAppPolicy.pick(listOf(App("com.maker.BtPhone", "Dial")))?.packageName)
    }

    @Test fun foundByLabel() {
        val app = App("com.maker.handsfree", "Car Bluetooth")
        assertEquals(app, BluetoothAppPolicy.pick(listOf(radio, app)))
        assertEquals("com.maker.x", BluetoothAppPolicy.pick(listOf(App("com.maker.x", "BT")))?.packageName)
    }

    @Test fun packageNameBeatsLabel() {
        val music = App("com.maker.player", "Bluetooth music")
        val bt = App("com.maker.bluetooth", "Bluetooth")
        assertEquals(bt, BluetoothAppPolicy.pick(listOf(music, bt)))
    }

    @Test fun theScreenThatMatchedIsKept() {
        val suite = listOf(App("com.maker.suite", "Radio", "RadioActivity"), App("com.maker.suite", "Bluetooth", "PhoneActivity"))
        assertEquals("PhoneActivity", BluetoothAppPolicy.pick(suite)?.activity)
    }

    @Test fun androidsOwnScreensAndLookalikesDoNotCount() {
        assertNull(BluetoothAppPolicy.pick(listOf(radio, App("com.android.settings", "Bluetooth"), App("com.btv.player", "Subtitles"))))
        assertNull(BluetoothAppPolicy.pick(emptyList()))
    }
}
