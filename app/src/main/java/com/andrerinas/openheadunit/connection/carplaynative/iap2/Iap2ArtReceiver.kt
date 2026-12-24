package com.andrerinas.openheadunit.connection.carplaynative.iap2

import java.io.ByteArrayOutputStream

/**
 * Drivxfnx: the head unit's side of an iAP2 file transfer, for the album art only. Each datagram is `id | command | data`.
 * Follows xcertplay (https://github.com/shilapi/xcertplay) `iap2/session/Iap2FileTransferReceiver.kt`. Pure; one thread.
 */
class Iap2ArtReceiver {
    /** [reply] goes back to the iPhone, [art] is a whole picture, [log] is worth a line. */
    class Result(val reply: ByteArray? = null, val id: Int = 0, val art: ByteArray? = null, val log: String? = null)

    private class Transfer(val expected: Int) {
        val data = ByteArrayOutputStream()
        var receiving = false
    }

    private val transfers = LinkedHashMap<Int, Transfer>()

    fun feed(datagram: ByteArray): Result {
        if (datagram.size < 2) return Result()
        val id = datagram[0].toInt() and 0xFF
        val body = datagram.copyOfRange(2, datagram.size)
        return when (datagram[1].toInt() and 0xFF) {
            SETUP -> setup(id, body)
            FIRST -> data(id, body, first = true, last = false)
            MIDDLE -> data(id, body, first = false, last = false)
            LAST -> data(id, body, first = false, last = true)
            ONLY -> data(id, body, first = true, last = true)
            CANCEL -> { transfers.remove(id); Result() }
            else -> Result()
        }
    }

    /** `u64 size | u16 file type`. */
    private fun setup(id: Int, body: ByteArray): Result {
        transfers.remove(id)
        if (body.size < SETUP_BYTES) return failed(id, "setup of ${body.size} bytes")
        val size = body.take(8).fold(0L) { acc, b -> (acc shl 8) or (b.toLong() and 0xFF) }
        val type = ((body[8].toInt() and 0xFF) shl 8) or (body[9].toInt() and 0xFF)
        if (type != ART_TYPE || size !in 0..MAX_BYTES) return failed(id, "type $type, $size bytes")
        if (transfers.size >= MAX_TRANSFERS) transfers.remove(transfers.keys.first())
        transfers[id] = Transfer(size.toInt())
        return Result(reply(id, START))
    }

    private fun data(id: Int, body: ByteArray, first: Boolean, last: Boolean): Result {
        val transfer = transfers[id] ?: return Result()
        if (transfer.receiving == first) return failed(id, "data out of order")
        transfer.receiving = true
        val total = transfer.data.size() + body.size
        if (total > MAX_BYTES || transfer.expected in 1 until total) return failed(id, "more data than announced")
        transfer.data.write(body, 0, body.size)
        if (!last) return Result()
        if (transfer.expected > 0 && total != transfer.expected) return failed(id, "$total of ${transfer.expected} bytes")
        transfers.remove(id)
        return Result(reply(id, SUCCESS), id, transfer.data.toByteArray().takeIf { it.isNotEmpty() }, "received, $total bytes")
    }

    private fun failed(id: Int, why: String): Result {
        transfers.remove(id)
        return Result(reply(id, FAILURE), log = "refused: $why")
    }

    private fun reply(id: Int, command: Int) = byteArrayOf(id.toByte(), command.toByte())

    companion object {
        const val START = 0x01
        const val CANCEL = 0x02
        const val SETUP = 0x04
        const val SUCCESS = 0x05
        const val FAILURE = 0x06
        const val FIRST = 0x80
        const val MIDDLE = 0x00
        const val LAST = 0x40
        const val ONLY = 0xC0
        const val ART_TYPE = 2
        const val MAX_BYTES = 4 * 1024 * 1024
        private const val SETUP_BYTES = 10
        private const val MAX_TRANSFERS = 4
    }
}
