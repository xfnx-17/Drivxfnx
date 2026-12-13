package com.andrerinas.openheadunit.connection.carplaynative

import com.andrerinas.openheadunit.utils.AppLog
import java.io.File

/**
 * Drivxfnx: does this unit have an Apple MFi authentication chip Drivxfnx can use? Read-only: on
 * every /dev/i2c-N it reads 8 bytes from 0x10 and 0x11 (where Apple's coprocessor sits) with no
 * register write, retrying because a sleeping chip ignores the first access. A chip that answers
 * with Apple's device version and protocol bytes means native CarPlay could sign with it.
 */
object MfiDeepProbe {

    private val ADDRESSES = intArrayOf(0x10, 0x11)
    private const val TRIES = 6
    private const val RETRY_MS = 15L

    fun run(): MfiProbePolicy.Result {
        if (!MfiI2cNative.loaded) return MfiProbePolicy.Result(emptyList(), MfiProbePolicy.Verdict.NO_HELPER)
        val buses = File("/dev").list()?.filter { Regex("i2c-[0-9]+").matches(it) }?.sorted().orEmpty()
        val answers = mutableListOf<MfiProbePolicy.Answer>()
        for (bus in buses) {
            val path = "/dev/$bus"
            for (addr in ADDRESSES) {
                var bytes: ByteArray? = null
                var err = 0
                for (i in 0 until TRIES) {
                    bytes = MfiI2cNative.read(path, addr, 8)
                    if (bytes != null) break
                    err = MfiI2cNative.lastError()
                    if (err == ERR_ACCES || err == ERR_PERM || err == ERR_NOENT) break
                    Thread.sleep(RETRY_MS)
                }
                val a = MfiProbePolicy.Answer(path, addr, bytes, if (bytes == null) err else 0)
                AppLog.i("MfiProbe: ${MfiProbePolicy.describe(a)}")
                answers += a
            }
        }
        val verdict = MfiProbePolicy.verdict(buses.size, answers)
        AppLog.i("MfiProbe: ${buses.size} I2C bus(es) $buses, verdict $verdict")
        return MfiProbePolicy.Result(answers, verdict)
    }

    private const val ERR_PERM = 1
    private const val ERR_NOENT = 2
    private const val ERR_ACCES = 13
}

/** Pure reading of the probe's answers. */
object MfiProbePolicy {

    class Answer(val bus: String, val address: Int, val bytes: ByteArray?, val errno: Int)

    enum class Verdict {
        /** Apple's device version and protocol bytes: native CarPlay could use this chip. */
        APPLE_CHIP,
        /** Something answers at 0x10/0x11 but not with Apple's signature (or its register pointer isn't 0). */
        UNKNOWN_DEVICE,
        /** The buses can't be opened by an app (needs root or a system app). */
        NO_ACCESS,
        /** Nothing answers at 0x10/0x11 on any bus. */
        NO_CHIP,
        /** No /dev/i2c-* at all. */
        NO_BUSES,
        NO_HELPER,
    }

    class Result(val answers: List<Answer>, val verdict: Verdict)

    private const val EACCES = 13
    private const val EPERM = 1

    /** Apple's coprocessors report device version 0x05 (2.0C) or 0x07 (3.0) and protocol major 2 or 3. */
    fun looksApple(b: ByteArray): Boolean =
        b.size >= 3 && (b[0].toInt() and 0xff) in setOf(0x05, 0x07) && (b[2].toInt() and 0xff) in setOf(0x02, 0x03)

    fun verdict(buses: Int, answers: List<Answer>): Verdict = when {
        buses == 0 -> Verdict.NO_BUSES
        answers.any { it.bytes != null && looksApple(it.bytes) } -> Verdict.APPLE_CHIP
        answers.any { it.bytes != null } -> Verdict.UNKNOWN_DEVICE
        answers.isNotEmpty() && answers.all { it.errno == EACCES || it.errno == EPERM } -> Verdict.NO_ACCESS
        else -> Verdict.NO_CHIP
    }

    fun describe(a: Answer): String {
        val where = "${a.bus} @0x${a.address.toString(16)}"
        val b = a.bytes ?: return "$where: no answer (errno ${a.errno}${errnoName(a.errno)})"
        val hex = b.joinToString(" ") { "%02x".format(it.toInt() and 0xff) }
        return "$where: answered [$hex]${if (looksApple(b)) " - looks like an Apple MFi chip" else ""}"
    }

    private fun errnoName(e: Int) = when (e) {
        1 -> " EPERM"; 2 -> " ENOENT"; 6 -> " ENXIO, nothing acknowledged"; 13 -> " EACCES"
        110 -> " ETIMEDOUT"; 121 -> " EREMOTEIO, nothing acknowledged"; else -> ""
    }
}
