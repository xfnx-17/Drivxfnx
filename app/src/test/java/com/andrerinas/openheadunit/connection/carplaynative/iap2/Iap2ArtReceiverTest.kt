package com.andrerinas.openheadunit.connection.carplaynative.iap2

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test

class Iap2ArtReceiverTest {
    private val receiver = Iap2ArtReceiver()

    private fun send(id: Int, command: Int, vararg data: Int) =
        receiver.feed(byteArrayOf(id.toByte(), command.toByte()) + ByteArray(data.size) { data[it].toByte() })

    private fun setup(id: Int, size: Int, type: Int = 2) =
        send(id, 0x04, 0, 0, 0, 0, size ushr 24, size ushr 16, size ushr 8, size, 0, type)

    private fun assertReply(id: Int, command: Int, result: Iap2ArtReceiver.Result) =
        assertArrayEquals(byteArrayOf(id.toByte(), command.toByte()), result.reply)

    @Test fun partsMakeOnePicture() {
        assertReply(200, 0x01, setup(200, 5))
        assertNull(send(200, 0x80, 1, 2).reply)
        assertNull(send(200, 0x00, 3, 4).reply)
        val done = send(200, 0x40, 5)
        assertReply(200, 0x05, done)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5), done.art)
    }

    @Test fun oneDatagramCanHoldThePicture() {
        setup(3, 2)
        assertArrayEquals(byteArrayOf(8, 9), send(3, 0xC0, 8, 9).art)
    }

    @Test fun whatIsNoCoverOrTooBigIsRefused() {
        assertReply(1, 0x06, setup(1, 5, type = 7))
        assertReply(1, 0x06, setup(1, Iap2ArtReceiver.MAX_BYTES + 1))
        assertReply(1, 0x06, send(1, 0x04, 0))
        setup(1, 2)
        assertReply(1, 0x06, send(1, 0xC0, 1, 2, 3))
        setup(1, 4)
        assertReply(1, 0x06, send(1, 0xC0, 1))
        setup(1, 4)
        assertReply(1, 0x06, send(1, 0x00, 1))
    }

    @Test fun aCancelledOrUnknownTransferIsIgnored() {
        setup(1, 2)
        send(1, 0x02)
        for (result in listOf(send(1, 0xC0, 1, 2), send(9, 0x40, 1), receiver.feed(byteArrayOf(1)))) {
            assertNull(result.reply)
            assertNull(result.art)
        }
    }
}
