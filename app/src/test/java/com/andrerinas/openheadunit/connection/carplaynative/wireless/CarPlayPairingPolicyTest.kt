package com.andrerinas.openheadunit.connection.carplaynative.wireless

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarPlayPairingPolicyTest {

    private val metAt = 1_000_000L
    private val minute = 60_000L

    private fun allows(sessionLive: Boolean = false, hasBluetooth: Boolean = true, metAtMs: Long? = metAt, afterMs: Long = minute) =
        CarPlayPairingPolicy.allowsNewPhone(sessionLive, hasBluetooth, metAtMs, nowMs = metAt + afterMs)

    @Test
    fun `an iPhone just met over Bluetooth may pair`() {
        assertTrue(allows(afterMs = 0))
        assertTrue(allows(afterMs = 4 * minute))
    }

    @Test
    fun `being on the same Wi-Fi alone is not enough`() {
        assertFalse(allows(metAtMs = null))
    }

    @Test
    fun `the permission ends some minutes after the meeting`() {
        assertFalse(allows(afterMs = 6 * minute))
    }

    @Test
    fun `nobody new pairs while CarPlay runs`() {
        assertFalse(allows(sessionLive = true))
        assertFalse(allows(sessionLive = true, hasBluetooth = false))
    }

    @Test
    fun `a unit without Bluetooth can meet no iPhone, so it takes a new one at any time`() {
        assertTrue(allows(hasBluetooth = false, metAtMs = null))
    }
}
