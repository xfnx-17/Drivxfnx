package com.andrerinas.openheadunit.connection.carplaynative

import android.system.OsConstants
import com.andrerinas.openheadunit.utils.AppLog
import java.io.File

/**
 * Drivxfnx: does this unit have an Apple MFi authentication chip Drivxfnx can use? On every
 * /dev/i2c-N it reads 8 bytes from 0x10 and 0x11 (where Apple's coprocessor sits) with no register
 * write, retrying because a sleeping chip ignores the first access. An address a kernel driver
 * already owns (/sys/bus/i2c/devices/N-00XX/driver) is skipped: a raw read there would go around
 * that driver and could clear a status register it relies on.
 */
object MfiDeepProbe {

    private val ADDRESSES = intArrayOf(0x10, 0x11)
    private const val TRIES = 6
    private const val RETRY_MS = 15L
    private val running = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Null when a probe is already running. */
    fun run(): MfiProbePolicy.Result? {
        if (!running.compareAndSet(false, true)) return null
        try {
            return probe()
        } finally {
            running.set(false)
        }
    }

    private fun probe(): MfiProbePolicy.Result {
        if (!MfiI2cNative.loaded) return MfiProbePolicy.Result(emptyList(), MfiProbePolicy.Verdict.NO_HELPER)
        val buses = File("/dev").list()?.filter { Regex("i2c-[0-9]+").matches(it) }?.sorted().orEmpty()
        val answers = mutableListOf<MfiProbePolicy.Answer>()
        for (bus in buses) {
            val path = "/dev/$bus"
            val busNumber = bus.removePrefix("i2c-")
            for (addr in ADDRESSES) {
                val owner = driverOf(busNumber, addr)
                val a = if (owner != null) {
                    MfiProbePolicy.Answer(path, addr, null, 0, owner)
                } else {
                    var bytes: ByteArray? = null
                    var err = 0
                    for (i in 0 until TRIES) {
                        bytes = MfiI2cNative.read(path, addr, 8)
                        if (bytes != null) break
                        err = MfiI2cNative.lastError()
                        if (MfiProbePolicy.isAccessError(err) || err == OsConstants.ENOENT) break
                        Thread.sleep(RETRY_MS)
                    }
                    MfiProbePolicy.Answer(path, addr, bytes, if (bytes == null) err else 0)
                }
                AppLog.i("MfiProbe: ${MfiProbePolicy.describe(a)}")
                answers += a
            }
        }
        val verdict = MfiProbePolicy.verdict(buses.size, answers)
        AppLog.i("MfiProbe: ${buses.size} I2C bus(es) $buses, verdict $verdict")
        return MfiProbePolicy.Result(answers, verdict)
    }

    /** The kernel driver bound to [addr] on bus [bus], or null when none is. */
    private fun driverOf(bus: String, addr: Int): String? {
        val dev = File("/sys/bus/i2c/devices/$bus-%04x".format(addr))
        if (!dev.exists()) return null
        val driver = File(dev, "driver")
        if (!driver.exists()) return null
        return try { driver.canonicalFile.name } catch (e: Exception) { "unknown driver" }
    }
}

/** Pure reading of the probe's answers. */
object MfiProbePolicy {

    /** [owner] is the kernel driver that owns the address; then it was not read. */
    class Answer(val bus: String, val address: Int, val bytes: ByteArray?, val errno: Int, val owner: String? = null)

    enum class Verdict {
        /** Apple's device version and protocol bytes: native CarPlay could use this chip. */
        APPLE_CHIP,
        /** Something answers at 0x10/0x11 but not with Apple's signature (or its register pointer isn't 0). */
        UNKNOWN_DEVICE,
        /** A kernel driver owns 0x10/0x11; it may be the chip, and an app can't check it. */
        OWNED_BY_DRIVER,
        /** At least one bus can't be opened by an app (needs root or a system app). */
        NO_ACCESS,
        /** Nothing answers at 0x10/0x11 on any bus, and every bus could be read. */
        NO_CHIP,
        /** No /dev/i2c-* at all. */
        NO_BUSES,
        NO_HELPER,
    }

    class Result(val answers: List<Answer>, val verdict: Verdict)

    fun isAccessError(errno: Int): Boolean = errno == OsConstants.EACCES || errno == OsConstants.EPERM

    /** Apple's coprocessors report device version 0x05 (2.0C) or 0x07 (3.0) and protocol major 2 or 3. */
    fun looksApple(b: ByteArray): Boolean =
        b.size >= 3 && (b[0].toInt() and 0xff) in setOf(0x05, 0x07) && (b[2].toInt() and 0xff) in setOf(0x02, 0x03)

    /** A positive answer wins; then an owned address; then any bus an app can't open means "no access". */
    fun verdict(buses: Int, answers: List<Answer>, accessError: (Int) -> Boolean = ::isAccessError): Verdict = when {
        buses == 0 -> Verdict.NO_BUSES
        answers.any { it.bytes != null && looksApple(it.bytes) } -> Verdict.APPLE_CHIP
        answers.any { it.bytes != null } -> Verdict.UNKNOWN_DEVICE
        answers.any { it.owner != null } -> Verdict.OWNED_BY_DRIVER
        answers.any { accessError(it.errno) } -> Verdict.NO_ACCESS
        else -> Verdict.NO_CHIP
    }

    fun describe(a: Answer): String {
        val where = "${a.bus} @0x${a.address.toString(16)}"
        a.owner?.let { return "$where: owned by kernel driver '$it', not read" }
        val b = a.bytes ?: return "$where: no answer (errno ${a.errno})"
        val hex = b.joinToString(" ") { "%02x".format(it.toInt() and 0xff) }
        return "$where: answered [$hex]${if (looksApple(b)) " - looks like an Apple MFi chip" else ""}"
    }
}
