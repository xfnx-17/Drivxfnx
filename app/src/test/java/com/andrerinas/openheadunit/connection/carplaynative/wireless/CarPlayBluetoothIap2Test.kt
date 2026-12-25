package com.andrerinas.openheadunit.connection.carplaynative.wireless

import com.andrerinas.openheadunit.connection.carplaynative.airplay.awaitTrue
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBluetoothDevice

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [28])
class CarPlayBluetoothIap2Test {

    @Test
    fun `a reader gets the last bytes and then the end when the iPhone hangs up`() {
        val socket = ShadowBluetoothDevice.newInstance("02:11:22:33:44:55")
            .createRfcommSocketToServiceRecord(CarPlayBluetoothIap2.UUID_IAP2_DEVICE)
        val iPhone = shadowOf(socket).inputStreamFeeder
        val stream = CarPlayBluetoothIap2.BluetoothDuplexStream(socket)
        assertNull("no byte yet is not the end", stream.recv(100, 20))
        iPhone.write(byteArrayOf(1, 2))
        iPhone.close()
        assertArrayEquals(byteArrayOf(1, 2), stream.recv(100, 5_000))
        assertTrue("the reader never saw the end", awaitTrue { stream.recv(100, 20)?.isEmpty() == true })
    }

    @Test
    fun `an iPhone is dialed before other phones, whatever it is called`() {
        val iPhone = listOf("0000110a-0000-1000-8000-00805f9b34fb", "00000000-DECA-FADE-DECA-DEAFDECACAFE")
        val other = listOf("0000110a-0000-1000-8000-00805f9b34fb")
        assertTrue(CarPlayBluetoothIap2.dialOrder(iPhone, isLast = false) > CarPlayBluetoothIap2.dialOrder(other, isLast = true))
        assertTrue(CarPlayBluetoothIap2.dialOrder(iPhone, isLast = true) > CarPlayBluetoothIap2.dialOrder(iPhone, isLast = false))
    }
}
