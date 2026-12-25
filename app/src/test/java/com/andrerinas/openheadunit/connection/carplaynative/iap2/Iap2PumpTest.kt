package com.andrerinas.openheadunit.connection.carplaynative.iap2

import com.andrerinas.openheadunit.connection.carplaynative.CarPlaySigner
import com.andrerinas.openheadunit.connection.carplaynative.usb.BlockingDuplexByteStream
import com.andrerinas.openheadunit.connection.carplaynative.usb.IphoneUsbException
import org.junit.Assert.assertEquals
import org.junit.Test

class Iap2PumpTest {
    private val signer = object : CarPlaySigner {
        override fun protocolMajor() = 3
        override fun certificate() = ByteArray(0)
        override fun sign(challenge: ByteArray) = ByteArray(0)
    }
    private val control = Iap2Control(
        signer,
        Iap2Identification.Config("Open Headunit", "OHU-1", "Open Headunit", "0000001", "1.0.0", "1.0", 3),
        Iap2Messages.StartSession("fe80::2", 7000, "02:00:00:00:00:02", "ab".repeat(32), "950.7.1"),
    )

    @Test fun `a cable stream that breaks says why`() {
        val stream = object : BlockingDuplexByteStream {
            override fun send(data: ByteArray) = Unit
            override fun recv(maxBytes: Int, timeoutMillis: Long): ByteArray? =
                throw IphoneUsbException.Protocol("TLS stream ended without close_notify")
            override fun close() = Unit
        }
        val reasons = ArrayList<String>()
        val pump = Iap2Pump(stream, Iap2Link(), control, { 0L }, object : Iap2Pump.Events {
            override fun onIdentified() = Unit
            override fun onAuthenticated() = Unit
            override fun onStartSent(count: Int) = Unit
            override fun onFailed(reason: String) { reasons += reason }
            override fun onNowPlaying(song: CarPlaySong?) = Unit
        })
        pump.start()
        pump.join(5_000)
        assertEquals(listOf("iAP2 stream failed (Protocol: TLS stream ended without close_notify)"), reasons)
    }
}
