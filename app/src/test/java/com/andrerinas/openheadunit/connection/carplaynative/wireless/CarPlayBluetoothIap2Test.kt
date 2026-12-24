package com.andrerinas.openheadunit.connection.carplaynative.wireless

import org.junit.Assert.assertTrue
import org.junit.Test

class CarPlayBluetoothIap2Test {

    @Test
    fun `an iPhone is dialed before other phones, whatever it is called`() {
        val iPhone = listOf("0000110a-0000-1000-8000-00805f9b34fb", "00000000-DECA-FADE-DECA-DEAFDECACAFE")
        val other = listOf("0000110a-0000-1000-8000-00805f9b34fb")
        assertTrue(CarPlayBluetoothIap2.dialOrder(iPhone, isLast = false) > CarPlayBluetoothIap2.dialOrder(other, isLast = true))
        assertTrue(CarPlayBluetoothIap2.dialOrder(iPhone, isLast = true) > CarPlayBluetoothIap2.dialOrder(iPhone, isLast = false))
    }
}
